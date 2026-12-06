import test from 'node:test'
import { chrome, runBrowserScenario } from './support/browser.mjs'

async function sessionScenario(mode) {
  const accounts = {
    alice: { user: { id: 11, username: 'alice' }, lift: 23.5, weight: 71.6, calories: 2134 },
    bob: { user: { id: 22, username: 'bob' }, lift: 48.5, weight: 86.2, calories: 2687 },
  }
  const exercises = [{ id: 1, name: 'Bench Press' }, { id: 2, name: 'Squat' }]
  const date = '2026-11-16'
  const expiryMessage = 'Your session has expired. Please sign in again.'
  const check = (condition, message) => { if (!condition) throw new Error(message) }
  const find = selector => document.querySelector(selector)
  const all = selector => [...document.querySelectorAll(selector)]
  const text = selector => find(selector)?.textContent ?? ''
  const loginScreen = () => find('#login-title')
  const isSignedIn = name => text('.header-account').includes('Signed in as ' + name)
  const json = (data, status = 200) => new Response(JSON.stringify(data), {
    status, headers: { 'Content-Type': 'application/json' },
  })
  const waitFor = async (predicate, description) => {
    for (let attempt = 0; attempt < 150; attempt++) {
      if (predicate()) return
      await new Promise(resolve => setTimeout(resolve, 20))
    }
    throw new Error('Timed out waiting for ' + description)
  }

  let account = mode === 'guest' || mode === 'rate-limit' ? null : accounts.alice
  let finishInitialCheck
  let meRequests = 0
  let trackerRequests = 0
  let logoutRequests = 0
  let loginRequests = 0
  let registerRequests = 0
  let fault
  const held = []
  const hold = (kind, data, signal) => new Promise(complete => {
    held.push({
      kind, signal,
      finish: (status = 200) => complete(status === 204 ? new Response(null, { status }) : json(data, status)),
    })
  })

  window.fetch = async (url, options) => {
    check(options.credentials === 'include', 'Requests should include browser cookies')
    const path = new URL(url, window.location.href).pathname
    const method = options.method ?? 'GET'
    if (path === '/api/auth/me') {
      if (++meRequests === 1) {
        await new Promise(resolve => { finishInitialCheck = resolve })
        if (mode === 'network') throw new TypeError('Offline during session check')
      }
      return account ? json(account.user) : json({}, 401)
    }
    if (path === '/api/auth/csrf') return json({ headerName: 'X-CSRF-TOKEN', token: 'fixture-token' })
    if (method !== 'GET') check(options.headers.get('X-CSRF-TOKEN') === 'fixture-token', 'Missing CSRF token')
    if (path === '/api/auth/login') {
      loginRequests++
      if (mode === 'rate-limit') {
        return new Response(JSON.stringify({ status: 429, message: 'Too many requests. Please try again later.' }), {
          status: 429,
          headers: { 'Content-Type': 'application/json', 'Retry-After': '45' },
        })
      }
      const body = JSON.parse(options.body)
      if (body.password !== 'Browser-test-password' || !accounts[body.username]) return json({}, 401)
      account = accounts[body.username]
      return json(account.user)
    }
    if (path === '/api/auth/register') {
      registerRequests++
      if (mode === 'rate-limit') {
        return new Response(JSON.stringify({ status: 429, message: 'Too many requests. Please try again later.' }), {
          status: 429,
          headers: { 'Content-Type': 'application/json', 'Retry-After': '900' },
        })
      }
      return json({ message: 'Email is already in use' }, 409)
    }
    if (path === '/api/auth/logout') {
      logoutRequests++
      if (fault === 'logout-csrf') return json({}, 403)
      if (fault === 'logout-race') return hold('logout', null)
      account = null
      return new Response(null, { status: 204 })
    }

    trackerRequests++
    if (path === '/api/exercises') return json(exercises)
    if (!account) return json({}, 401)
    if (path === '/api/workout-logs' && method === 'GET') {
      const workout = { id: account.user.id, exercise: exercises[0], workoutDate: date }
      const workouts = account === accounts.alice ? [workout, { ...workout, id: 101 }] : [workout]
      if (fault === 'hold-old' && account === accounts.alice) return hold('workouts', workouts, options.signal)
      return json(workouts)
    }
    if (path === '/api/workout-logs/history') {
      const history = [{
        id: account.user.id, exerciseSetId: account.user.id, exercise: exercises[0],
        exerciseName: account.user.username + ' workout', workoutDate: date, weight: account.lift, reps: 8,
      }]
      if (fault === 'hold-old' && account === accounts.alice) return hold('history', history, options.signal)
      return json(history)
    }
    if (path === '/api/body-weight-logs') return json([{ id: 1, logDate: date, weight: account.weight }])
    if (path === '/api/nutrition-logs') {
      return json([{ id: 1, logDate: date, calories: account.calories, protein: 100, carbs: 200, fat: 60 }])
    }
    if (path.endsWith('/progress')) {
      const progress = [{ date, weight: account.lift, reps: 8 }]
      if (fault === 'network-progress') throw new TypeError('Offline fetching progress')
      if (path === '/api/exercises/2/progress' && ['expiry', 'hold-old', 'logout-race'].includes(fault)) {
        return hold('progress', progress, options.signal)
      }
      return json(progress)
    }
    if (path === '/api/workout-logs' && method === 'POST') {
      if (fault === 'expiry') return hold('create-workout', {}, options.signal)
      return json({}, 201)
    }
    if (path === '/api/exercise-sets' && method === 'POST') {
      if (fault === 'expiry') return hold('create-set', {}, options.signal)
      return json({}, 201)
    }
    throw new Error('Unexpected mocked API call: ' + method + ' ' + path)
  }

  const change = (selector, value) => {
    const input = find(selector)
    check(input, 'Missing field ' + selector)
    const prototype = input instanceof HTMLSelectElement ? HTMLSelectElement.prototype : HTMLInputElement.prototype
    Object.getOwnPropertyDescriptor(prototype, 'value').set.call(input, value)
    input.dispatchEvent(new Event('input', { bubbles: true }))
    input.dispatchEvent(new Event('change', { bubbles: true }))
  }
  const signIn = (name, password = 'Browser-test-password') => {
    change('#login-username', name)
    change('#login-password', password)
    find('.auth-card form').requestSubmit()
  }
  const submitWorkout = () => {
    change('#exercise', '1')
    change('#workoutDate', date)
    change('#weight', '55')
    change('#reps', '7')
    find('.workout-form').requestSubmit()
  }
  const nav = async (sectionId, readySelector) => {
    await waitFor(() => find(`.app-nav a[data-section="${sectionId}"]`), `${sectionId} nav link`)
    find(`.app-nav a[data-section="${sectionId}"]`).click()
    await waitFor(() => find(readySelector), `${sectionId} section`)
  }
  const openChart = index => all('.exercise-item .progress-button')[index].click()
  const assertNoTracker = () => {
    for (const selector of ['.app-nav', '.header-account', '.workout-form', '.dashboard-section',
      '.workout-history-section', '.body-weight-history-section', '.nutrition-history-section',
      '.exercise-progress']) {
      check(!find(selector), selector + ' remains visible after leaving the tracker')
    }
  }
  async function seeAccount(records) {
    await waitFor(() => isSignedIn(records.user.username), records.user.username + ' signed in')
    await nav('overview', '.dashboard-section')
    await waitFor(() => text('.dashboard-section').includes(records.calories + ' kcal'), records.user.username + ' overview dashboard')
    await nav('workouts', '#exercise option[value="1"]')
    await waitFor(() => text('.workout-history-section').includes(records.user.username + ' workout'),
      records.user.username + ' workout history')
    await nav('body-weight', '.body-weight-history-section')
    await waitFor(() => text('.body-weight-history-section').includes(records.weight + ' kg'),
      records.user.username + ' body weight history')
    await nav('nutrition', '.nutrition-history-section')
    await waitFor(() => text('.nutrition-history-section').includes(records.calories + ' kcal'),
      records.user.username + ' nutrition history')
    await nav('progress', '.exercise-item')
    await waitFor(() => all('.exercise-item').length === 2, 'exercise selectors')
  }
  const showChart = async records => {
    openChart(0)
    await waitFor(() => find('.exercise-progress__point')?.ariaLabel.includes(records.lift + ' kg'), 'personal chart')
  }

  await waitFor(() => finishInitialCheck, 'initial session request')
  await waitFor(() => text('.auth-card').includes('Checking your session'), 'initial checking screen')
  assertNoTracker()
  check(trackerRequests === 0, 'Tracker requests started before the session check finished')
  finishInitialCheck()

  if (mode === 'guest') {
    await waitFor(loginScreen, 'sign-in after initial 401')
    assertNoTracker()
    check(trackerRequests === 0, 'Signed-out app loaded private data')
    check(!document.body.textContent.includes(expiryMessage), 'Initial 401 was treated as tracker expiry')
    signIn('alice', 'incorrect-password')
    await waitFor(() => text('.auth-card [role="alert"]').includes('Invalid username or password'), 'login error')
    check(meRequests === 1 && !document.body.textContent.includes(expiryMessage), 'Incorrect password triggered expiry')

    find('.auth-switch button').click()
    await waitFor(() => find('#register-title'), 'registration form')
    change('#register-username', 'new-account')
    change('#register-email', 'student@example.test')
    change('#register-password', 'Synthetic-password')
    change('#register-confirm-password', 'Synthetic-password')
    find('.auth-card form').requestSubmit()
    await waitFor(() => text('.auth-card [role="alert"]').includes('Email is already in use'), 'registration error')
    assertNoTracker()
    return
  }

  if (mode === 'rate-limit') {
    await waitFor(loginScreen, 'sign-in after initial 401')
    signIn('alice', 'Browser-test-password')
    await waitFor(
      () => text('.auth-card [role="alert"]') === 'Too many sign-in attempts. Please wait 45 seconds and try again.',
      'login 429 alert',
    )
    check(find('#login-password').value === '', 'Login password was not cleared after 429')
    check(loginRequests === 1, 'Login 429 triggered automatic retries')

    find('.auth-switch button').click()
    await waitFor(() => find('#register-title'), 'registration form')
    change('#register-username', 'new-account')
    change('#register-email', 'student@example.test')
    change('#register-password', 'Synthetic-password')
    change('#register-confirm-password', 'Synthetic-password')
    find('.auth-card form').requestSubmit()
    await waitFor(
      () => text('.auth-card [role="alert"]') === 'Too many registration attempts. Please wait about 15 minutes and try again.',
      'registration 429 alert',
    )
    check(find('#register-password').value === '' && find('#register-confirm-password').value === '',
      'Registration passwords were not cleared after 429')
    check(registerRequests === 1, 'Registration 429 triggered automatic retries')
    assertNoTracker()
    return
  }

  if (mode === 'network') {
    await waitFor(() => text('.auth-card').includes('Connection unavailable'), 'session-check connection error')
    check(!loginScreen() && trackerRequests === 0, 'Network failure was treated as a confirmed signed-out session')
    find('.auth-card button').click()
    await seeAccount(accounts.alice)
    return
  }

  await seeAccount(accounts.alice)
  await showChart(accounts.alice)

  if (mode === 'expiry') {
    fault = 'logout-csrf'
    find('.logout-button').click()
    await waitFor(() => text('.header-error').includes('Your session could not be verified'), 'logout CSRF error')
    check(isSignedIn('alice') && find('.exercise-progress__point'), 'CSRF failure dismissed the tracker')

    fault = 'network-progress'
    openChart(1)
    await waitFor(() => text('.exercise-progress [role="alert"]').includes('Offline fetching progress'), 'chart network error')
    check(isSignedIn('alice') && find('.exercises-section'), 'Temporary network failure dismissed the tracker')
    fault = null
    await showChart(accounts.alice)

    await nav('workouts', '.workout-item-header button')
    fault = 'expiry'
    submitWorkout()
    find('.workout-item-header button').click()
    await waitFor(() => find('.workout-set-dialog input[name="weight"]'), 'add set dialog for concurrent expiry')
    change('.workout-set-dialog input[name="weight"]', '60')
    change('.workout-set-dialog input[name="reps"]', '6')
    find('.workout-set-dialog .log-action--save').click()
    await waitFor(() => held.length === 2, 'two concurrent private API requests')
    account = null
    held.forEach(request => request.finish(401))
    await waitFor(loginScreen, 'sign-in after session expiry')
    assertNoTracker()
    check(held.every(request => request.signal.aborted), 'Expired tracker did not cancel its requests')
    check(all('[role="status"]').filter(item => item.textContent === expiryMessage).length === 1, 'Expected one expiry notice')
    check(logoutRequests === 1, 'Expiry should not issue another logout request')
    return
  }

  if (mode === 'logout-race') {
    fault = 'logout-race'
    openChart(1)
    find('.logout-button').click()
    await waitFor(() => held.length === 2, 'logout and progress requests in progress')
    account = null
    held.find(request => request.kind === 'progress').finish(401)
    await waitFor(() => text('.auth-card').includes('Finishing sign-out'), 'private data removed while logout finishes')
    assertNoTracker()
    check(!loginScreen(), 'Sign-in could overlap a pending logout response')

    held.find(request => request.kind === 'logout').finish(204)
    await waitFor(loginScreen, 'sign-in available once logout has settled')
    check(document.body.textContent.includes(expiryMessage), 'Late logout response replaced the expiry notice')
    signIn('bob')
    await seeAccount(accounts.bob)
    return
  }

  await nav('workouts', '#exercise option[value="1"]')
  fault = 'hold-old'
  submitWorkout()
  await nav('progress', '.exercise-item')
  openChart(1)
  await waitFor(() => ['history', 'workouts', 'progress'].every(kind => held.some(request => request.kind === kind)),
    'old account requests held in flight')
  find('.logout-button').click()
  await waitFor(loginScreen, 'sign-in after successful logout')
  check(document.body.textContent.includes('You have been logged out.'), 'Successful logout notice is missing')
  check(held.every(request => request.signal.aborted), 'Logout did not cancel every previous request')
  assertNoTracker()

  check(window.location.hash === '', 'Explicit logout did not clear section hash')
  held.find(request => request.kind === 'progress').finish()
  await new Promise(resolve => setTimeout(resolve, 30))
  assertNoTracker()
  signIn('bob')
  await waitFor(() => isSignedIn('bob') && find('.dashboard-section'), 'bob starts at overview after explicit logout')
  check(window.location.hash === '' || window.location.hash === '#/overview',
    'New account did not start on Overview after explicit logout')
  check(!find('.exercise-progress'), 'New account inherited the old chart selection')
  held.find(request => request.kind === 'workouts').finish()
  held.find(request => request.kind === 'history').finish(401)
  await new Promise(resolve => setTimeout(resolve, 30))

  check(isSignedIn('bob') && !document.body.textContent.includes(expiryMessage), 'Old 401 expired the new account')
  check(text('.dashboard-card .dashboard-value') === '1', 'Old workout count replaced the new account count')
  await nav('workouts', '.workout-history-section')
  check(text('.workout-history-section').includes('bob workout') && !document.body.textContent.includes('alice workout'),
    'Old response overwrote the new history')
  await nav('progress', '.exercise-item')
  await showChart(accounts.bob)
  check(find('.exercise-progress__point').ariaLabel.includes('48.5 kg'), 'New account chart was replaced')
}

for (const [mode, description] of [
  ['guest', 'initial 401 shows sign-in and preserves login and registration errors'],
  ['rate-limit', 'HTTP 429 on login and registration displays understandable retry alerts without retrying'],
  ['network', 'session-check network failure offers a retry and restores a valid account'],
  ['expiry', 'valid session restores and only private 401 responses clear the tracker'],
  ['logout-race', 'expiry during logout clears the tracker before allowing another sign-in'],
  ['switch', 'logout and account switching discard late successes and 401 responses'],
]) {
  test('browser ' + description, { skip: !chrome }, () => runBrowserScenario(sessionScenario, mode))
}
