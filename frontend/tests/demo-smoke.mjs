import assert from 'node:assert/strict'
import { spawn } from 'node:child_process'
import { once } from 'node:events'
import { mkdtemp, readFile, rm } from 'node:fs/promises'
import { tmpdir } from 'node:os'
import { join } from 'node:path'
import { setTimeout as delay } from 'node:timers/promises'
import { build, createServer, preview } from 'vite'
import { chrome } from './support/browser.mjs'

// This scenario runs in Chrome with the real fetch, cookie jar and Vite proxy.
async function scenario() {
  function check(condition, message) {
    if (!condition) throw new Error(message)
  }
  async function waitFor(description, predicate) {
    for (let attempt = 0; attempt < 120; attempt++) {
      if (predicate()) return
      await new Promise(resolve => setTimeout(resolve, 75))
    }
    const feedback = document.querySelector('.auth-card [role="alert"], .workout-form-card .error-message')
    throw new Error('Timed out waiting for ' + description + (feedback ? ': ' + feedback.textContent : ''))
  }
  async function api(path, expected = 200, options) {
    const response = await fetch('/api' + path, options)
    check(response.status === expected, path + ' returned ' + response.status + ', expected ' + expected)
    return expected === 200 ? response.json() : undefined
  }
  function click(label) {
    const button = [...document.querySelectorAll('button')].find(element => element.textContent.trim() === label)
    check(button && !button.disabled, 'Button unavailable: ' + label)
    button.click()
  }
  function fill(id, value) {
    const field = document.getElementById(id)
    check(field, 'Missing form field: ' + id)
    const prototype = field instanceof HTMLSelectElement ? HTMLSelectElement.prototype : HTMLInputElement.prototype
    Object.getOwnPropertyDescriptor(prototype, 'value').set.call(field, value)
    field.dispatchEvent(new Event(field instanceof HTMLSelectElement ? 'change' : 'input', { bubbles: true }))
  }
  const password = 'Only-Synthetic-Demo!35'
  async function csrfHeader() {
    const token = await api('/auth/csrf')
    return { [token.headerName]: token.token }
  }
  async function register(username) {
    click('Create an account')
    await waitFor('registration form', () => document.getElementById('register-username'))
    fill('register-username', username)
    fill('register-email', username + '@example.test')
    fill('register-password', password)
    fill('register-confirm-password', password)
    click('Create account')
    await waitFor('registration confirmation', () =>
      document.getElementById('login-title') &&
      document.querySelector('.auth-success')?.textContent.includes('Account created successfully'))
  }
  async function signIn(username) {
    fill('login-username', username)
    fill('login-password', password)
    click('Sign in')
    await waitFor('signed-in tracker', () => document.querySelector('.header-account strong')?.textContent === username)
    const current = await api('/auth/me')
    check(current.username === username, 'Unexpected current user')
  }
  async function signOut() {
    click('Log out')
    await waitFor('login on logout', () => document.getElementById('login-title'))
    await api('/auth/me', 401)
  }
  function totalWorkouts() {
    const card = [...document.querySelectorAll('.dashboard-card')].find(item => item.querySelector('h3')?.textContent === 'Total Workouts')
    return card?.querySelector('.dashboard-value')?.textContent
  }
  async function nav(sectionId, selector) {
    const link = document.querySelector(`.app-nav a[data-section="${sectionId}"]`)
    check(link, 'Missing nav link: ' + sectionId)
    link.click()
    await waitFor(sectionId + ' section', () => document.querySelector(selector))
  }
  async function expectTotalWorkouts(expected, returnToWorkouts = true) {
    await nav('overview', '.dashboard-card')
    await waitFor('overview total workouts ' + expected, () => totalWorkouts() === expected)
    if (returnToWorkouts) {
      await nav('workouts', '.workout-form')
    }
  }

  await waitFor('guest React login', () => document.getElementById('login-title'))
  const catalog = await api('/exercises')
  const squat = catalog.find(exercise => exercise.name === 'Barbell Back Squat')
  check(catalog.length === 9 && squat, 'Unexpected public demo catalog')
  await api('/workout-logs', 401)
  await api('/auth/login', 403, { method: 'POST' })
  await register('DemoFixtureA')
  await signIn('DemoFixtureA')
  const csrf = await api('/auth/csrf')
  check(typeof csrf.headerName === 'string' && csrf.token.length > 0, 'Missing CSRF information')
  check(document.querySelectorAll('.app-nav a').length === 5, 'Expected 5 primary navigation sections')
  await expectTotalWorkouts('0')
  await waitFor('seeded exercise options', () => document.querySelector('#exercise')?.options.length === 10)

  // Reject fractional reps in both UI and direct API without truncating to 2.
  fill('exercise', String(squat.id))
  fill('workoutDate', '2026-01-15')
  fill('weight', '23.5')
  fill('reps', '2.5')
  click('Submit Workout')
  await waitFor('fractional reps validation on WorkoutForm', () =>
    document.getElementById('reps-error')?.textContent.includes('whole number'))
  check((await api('/workout-logs')).length === 0, 'Fractional reps should not submit a workout')
  const badCreate = await fetch('/api/workout-logs', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', ...(await csrfHeader()) },
    body: JSON.stringify({ exerciseId: squat.id, workoutDate: '2026-01-15', weight: 23.5, reps: 2.5 }),
  })
  check(badCreate.status === 400, 'Direct fractional reps workout POST must return 400')

  // Create WorkoutLog with valid decimal weight + integer reps.
  fill('reps', '8')
  click('Submit Workout')
  await waitFor('workout history updated', () =>
    document.querySelector('.workout-history-item')?.textContent.includes('Barbell Back Squat') &&
    document.querySelector('.workout-history-item')?.textContent.includes('23.5'))
  await expectTotalWorkouts('1')

  let workouts = await api('/workout-logs')
  let sets = await api('/exercise-sets')
  check(workouts.length === 1 && sets.length === 1, 'Expected one workout and one initial set')
  check(sets[0].weight === 23.5 && sets[0].reps === 8 && sets[0].setNumber === 1, 'Initial set values changed')
  check(![...document.querySelectorAll('.workout-item-header button')].some(b => b.textContent.trim() === 'Delete Workout'),
    'Delete Workout must be hidden while sets exist')

  // Add a 2nd set to the existing workout via the UI dialog.
  document.querySelector('.workout-item-header button').click()
  await waitFor('add set dialog', () => document.querySelector('.workout-set-dialog input[name="weight"]'))
  fill(document.querySelector('.workout-set-dialog input[name="weight"]').id, '25.5')
  fill(document.querySelector('.workout-set-dialog input[name="reps"]').id, '6')
  document.querySelector('.workout-set-dialog .log-action--save').click()
  await waitFor('2nd set visible in history', () =>
    document.querySelectorAll('.workout-set-row').length === 2 &&
    document.querySelector('.workout-history-section')?.textContent.includes('25.5'))

  // Reject fractional reps during edit, then save valid edit.
  document.querySelectorAll('.workout-set-row')[1].querySelector('button').click()
  await waitFor('edit set dialog', () => document.querySelector('.workout-set-dialog input[name="reps"]'))
  fill(document.querySelector('.workout-set-dialog input[name="reps"]').id, '2.5')
  document.querySelector('.workout-set-dialog .log-action--save').click()
  await waitFor('fractional reps validation in edit dialog', () =>
    document.querySelector('.workout-set-dialog .log-field-error')?.textContent.includes('whole number'))
  fill(document.querySelector('.workout-set-dialog input[name="weight"]').id, '27.5')
  fill(document.querySelector('.workout-set-dialog input[name="reps"]').id, '5')
  document.querySelector('.workout-set-dialog .log-action--save').click()
  await waitFor('edited set weight in history', () =>
    document.querySelector('.workout-history-section')?.textContent.includes('27.5'))

  // Direct API fractional reps on /api/exercise-sets must also return 400.
  const badSetAdd = await fetch('/api/exercise-sets', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', ...(await csrfHeader()) },
    body: JSON.stringify({ workoutLogId: workouts[0].id, weight: 20.5, reps: 2.5 }),
  })
  check(badSetAdd.status === 400, 'Direct fractional reps POST /api/exercise-sets must return 400')

  // Delete sets until workout is empty -> Workout History keeps showing it & Dashboard stays at 1.
  for (let remaining = 2; remaining >= 1; remaining--) {
    document.querySelectorAll('.workout-set-row')[0].querySelectorAll('button')[1].click()
    await waitFor('delete confirmation dialog', () => document.querySelector('.workout-set-dialog .log-action--danger'))
    document.querySelector('.workout-set-dialog .log-action--danger').click()
    await waitFor('set removed', () => document.querySelectorAll('.workout-set-row').length === remaining - 1)
  }
  await waitFor('empty workout state', () =>
    document.querySelectorAll('.workout-history-item').length === 1 &&
    document.querySelector('.workout-history-section')?.textContent.includes('No sets recorded yet.'))
  await expectTotalWorkouts('1')

  // Verify Delete Workout appears on empty workout, Cancel preserves it, then test re-adding a set and deleting the empty workout.
  const findDeleteWorkoutButton = () => [...document.querySelectorAll('.workout-item-header button')]
    .find(b => b.textContent.trim() === 'Delete Workout')
  check(findDeleteWorkoutButton(), 'Delete Workout button did not appear on empty workout')
  findDeleteWorkoutButton().click()
  await waitFor('delete workout confirmation dialog', () => document.querySelector('.workout-delete-dialog'))
  document.querySelector('.workout-delete-dialog .log-action').click()
  await waitFor('delete workout dialog cancelled', () => !document.querySelector('.workout-delete-dialog'))
  check(document.querySelectorAll('.workout-history-item').length === 1, 'Cancelling Delete Workout removed the workout')
  await expectTotalWorkouts('1')
  check((await api('/workout-logs')).length === 1, 'Workout was deleted after Cancel')

  // Add a new set to the empty workout.
  document.querySelector('.workout-item-header button').click()
  await waitFor('add set to empty workout', () => document.querySelector('.workout-set-dialog input[name="weight"]'))
  fill(document.querySelector('.workout-set-dialog input[name="weight"]').id, '30.5')
  fill(document.querySelector('.workout-set-dialog input[name="reps"]').id, '10')
  document.querySelector('.workout-set-dialog .log-action--save').click()
  await waitFor('new set on empty workout', () =>
    document.querySelectorAll('.workout-set-row').length === 1 &&
    document.querySelector('.workout-history-section')?.textContent.includes('30.5'))

  // Delete that set again, then Confirm Delete Workout and verify History & Dashboard update to 0.
  document.querySelectorAll('.workout-set-row')[0].querySelectorAll('button')[1].click()
  await waitFor('delete set dialog before empty workout delete', () => document.querySelector('.workout-set-dialog .log-action--danger'))
  document.querySelector('.workout-set-dialog .log-action--danger').click()
  await waitFor('empty workout ready for deletion', () => findDeleteWorkoutButton())
  findDeleteWorkoutButton().click()
  await waitFor('delete workout confirm dialog', () => document.querySelector('.workout-delete-dialog .log-action--danger'))
  document.querySelector('.workout-delete-dialog .log-action--danger').click()
  await waitFor('deleted empty workout removed from history', () =>
    document.querySelectorAll('.workout-history-item').length === 0 &&
    document.querySelector('.workout-history-section')?.textContent.includes('No workouts logged yet'))
  await expectTotalWorkouts('0')
  check((await api('/workout-logs')).length === 0, 'Workout still exists in /api/workout-logs after deletion')
  check((await api('/workout-logs/history')).length === 0, 'Workout still exists in /api/workout-logs/history after deletion')

  // Re-create a workout for Account A so Account B ownership checks verify real persisted records.
  fill('exercise', String(squat.id))
  fill('workoutDate', '2026-01-15')
  fill('weight', '30.5')
  fill('reps', '10')
  click('Submit Workout')
  await waitFor('re-created workout for ownership checks', () =>
    document.querySelectorAll('.workout-set-row').length === 1)
  await expectTotalWorkouts('1', false)
  await nav('progress', '.exercise-item .progress-button')
  const squatCard = [...document.querySelectorAll('.exercise-item')]
    .find(item => item.querySelector('.exercise-name')?.textContent === 'Barbell Back Squat')
  squatCard.querySelector('.progress-button').click()
  await waitFor('progress chart point on progress section', () => document.querySelector('.exercise-progress__point'))

  workouts = await api('/workout-logs')
  sets = await api('/exercise-sets')
  check(workouts.length === 1 && sets.length === 1 && sets[0].weight === 30.5 && sets[0].reps === 10 && sets[0].setNumber === 1,
    'Unexpected workout/set before Account B ownership checks')
  check((await api('/exercises/' + squat.id + '/progress')).length === 1, 'Owner did not see progress')
  await signOut()

  await register('DemoFixtureB')
  await signIn('DemoFixtureB')
  await expectTotalWorkouts('0')
  await waitFor('empty history on B', () =>
    document.querySelector('.workout-history-section')?.textContent.includes('No workouts logged yet'))
  for (const path of ['/workout-logs', '/workout-logs/history', '/exercise-sets', '/exercises/' + squat.id + '/progress']) {
    check((await api(path)).length === 0, 'Other account received private records from ' + path)
  }
  await api('/workout-logs/' + workouts[0].id, 404)
  await api('/exercise-sets/' + sets[0].id, 404)
  const foreignDeleteWorkout = await fetch('/api/workout-logs/' + workouts[0].id, {
    method: 'DELETE',
    headers: { ...(await csrfHeader()) },
  })
  check(foreignDeleteWorkout.status === 404, 'Account B must get 404 when deleting Account A workout')
  const foreignAdd = await fetch('/api/exercise-sets', {
    method: 'POST',
    headers: { 'Content-Type': 'application/json', ...(await csrfHeader()) },
    body: JSON.stringify({ workoutLogId: workouts[0].id, weight: 99.5, reps: 5 }),
  })
  check(foreignAdd.status === 404, 'Account B must get 404 when adding set to Account A workout')
}

assert.ok(chrome, 'Install Chrome or set CHROME_BIN for the fullstack smoke test')
assert.match(process.env.GYM_API_PORT ?? '', /^\d{4,5}$/, 'Use backend/demo/run_demo.py to start an isolated backend')
assert.notEqual(process.env.GYM_API_PORT, '8080', 'The smoke test requires a dedicated backend port')
const listen = { host: '127.0.0.1', port: 0, strictPort: true }
const dev = await createServer({ server: listen, logLevel: 'error' })
try {
  await dev.listen()
  const catalog = await fetch('http://127.0.0.1:' + dev.httpServer.address().port + '/api/exercises',
    { signal: AbortSignal.timeout(5000) })
  assert.equal(catalog.status, 200)
  assert.equal((await catalog.json()).length, 9)
  console.log('PASS Vite development /api proxy receives the real seeded catalog.')
} finally {
  await dev.close()
}

await build({ logLevel: 'error' })
const vite = await preview({ preview: listen, logLevel: 'error' })
const profile = await mkdtemp(join(tmpdir(), 'gym-demo-chrome-'))
let browser
let socket
try {
  const url = 'http://127.0.0.1:' + vite.httpServer.address().port + '/'
  browser = spawn(chrome, ['--headless', '--disable-gpu', '--no-first-run', '--disable-background-networking',
    '--remote-debugging-port=0', '--user-data-dir=' + profile, 'about:blank'], { stdio: 'ignore', windowsHide: true })

  let debuggerPort
  for (let attempt = 0; attempt < 100 && !debuggerPort; attempt++) {
    assert.equal(browser.exitCode, null, 'Chrome exited before opening its loopback debugging port')
    debuggerPort = await readFile(join(profile, 'DevToolsActivePort'), 'utf8').then(info => info.split(/\s/)[0], () => null)
    if (!debuggerPort) await delay(100)
  }
  assert.match(debuggerPort ?? '', /^\d+$/, 'Chrome debugging port was not ready')
  let page
  for (let attempt = 0; attempt < 40 && !page; attempt++) {
    const pages = await fetch('http://127.0.0.1:' + debuggerPort + '/json/list', { signal: AbortSignal.timeout(5000) })
      .then(response => response.json())
    page = pages.find(item => item.type === 'page' && item.url === 'about:blank')
    if (!page) await delay(100)
  }
  assert.ok(page, 'Chrome did not create its initial tab')
  socket = new WebSocket(page.webSocketDebuggerUrl)
  await once(socket, 'open', { signal: AbortSignal.timeout(5000) })

  let id = 0
  async function call(method, params = {}) {
    const request = ++id
    const timeout = AbortSignal.timeout(65_000)
    const response = new Promise((resolve, reject) => {
      timeout.addEventListener('abort', () => reject(timeout.reason), { once: true })
      socket.addEventListener('message', function receive(event) {
        const data = JSON.parse(event.data)
        if (data.id !== request) return
        socket.removeEventListener('message', receive)
        if (data.error) reject(new Error(method + ': ' + data.error.message))
        else resolve(data.result)
      })
    })
    socket.send(JSON.stringify({ id: request, method, params }))
    return response
  }
  await call('Page.enable')
  const navigation = await call('Page.navigate', { url })
  assert.ok(!navigation.errorText, navigation.errorText)
  let ready
  for (let attempt = 0; attempt < 80 && !ready; attempt++) {
    const result = await call('Runtime.evaluate', {
      expression: 'location.href === ' + JSON.stringify(url) + ' && !!document.getElementById("login-title")',
    }).catch(error => {
      if (!/context was destroyed|Cannot find default execution context/.test(error.message)) throw error
    })
    ready = result?.result?.value
    if (!ready) await delay(100)
  }
  assert.ok(ready, 'The React login did not load at the Vite origin')
  const outcome = await call('Runtime.evaluate', { expression: '(' + scenario.toString() + ')()', awaitPromise: true })
  assert.ok(!outcome.exceptionDetails, outcome.exceptionDetails?.exception?.description)

  // Verify genuine keyboard Enter activation on focused primary navigation links in Chrome.
  const focused = await call('Runtime.evaluate', {
    expression: '(() => { const el = document.querySelector(\'.app-nav a[data-section="nutrition"]\'); el?.focus(); return document.activeElement === el; })()',
  })
  assert.equal(focused?.result?.value, true, 'Primary nav link could not receive keyboard focus')
  await call('Input.dispatchKeyEvent', {
    type: 'rawKeyDown', key: 'Enter', code: 'Enter', windowsVirtualKeyCode: 13, nativeVirtualKeyCode: 13,
  })
  await call('Input.dispatchKeyEvent', {
    type: 'keyUp', key: 'Enter', code: 'Enter', windowsVirtualKeyCode: 13, nativeVirtualKeyCode: 13,
  })
  let keyboardNavigated
  for (let attempt = 0; attempt < 40 && !keyboardNavigated; attempt++) {
    const checkNav = await call('Runtime.evaluate', {
      expression: 'window.location.hash === "#/nutrition" && !!document.querySelector(".nutrition-form-card")',
    })
    keyboardNavigated = checkNav?.result?.value
    if (!keyboardNavigated) await delay(50)
  }
  assert.equal(keyboardNavigated, true, 'Pressing Enter on focused primary nav link did not navigate to Nutrition')

  const { cookies } = await call('Network.getCookies', { urls: [url] })
  const session = cookies.find(cookie => cookie.name === 'JSESSIONID')
  assert.ok(session?.secure && session.httpOnly && session.sameSite === 'Lax', 'Expected Secure, HttpOnly, SameSite=Lax')
  console.log('PASS real React → same-origin Vite /api → Spring → disposable MySQL; catalog, CSRF, workout, history, dashboard, logout and A/B ownership.')
} finally {
  socket?.close()
  if (browser?.pid && browser.exitCode === null) {
    const closed = once(browser, 'close')
    browser.kill()
    await closed
  }
  await vite.close()
  await rm(profile, { recursive: true, force: true, maxRetries: 8, retryDelay: 150 })
}
