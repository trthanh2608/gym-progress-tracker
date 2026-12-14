import assert from 'node:assert/strict'
import { execFile } from 'node:child_process'
import { mkdtemp, rm } from 'node:fs/promises'
import { createServer } from 'node:http'
import { tmpdir } from 'node:os'
import { dirname, extname, join, resolve } from 'node:path'
import test from 'node:test'
import { fileURLToPath } from 'node:url'
import { promisify } from 'node:util'
import { build } from 'vite'
import config from '../vite.config.js'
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

  let account = mode === 'guest' || mode === 'rate-limit' || mode === 'auth-timeout' ? null : accounts.alice
  let finishInitialCheck
  let meRequests = 0
  let trackerRequests = 0
  let logoutRequests = 0
  let loginRequests = 0
  let registerRequests = 0
  let fault
  const authSignals = []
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
      authSignals.push({ path, signal: options.signal })
      if (fault === 'login-timeout') {
        const err = new Error(
          'Sign-in timed out before the server responded. Refresh and check your session before trying again.',
        )
        err.name = 'TimeoutError'
        throw err
      }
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
      authSignals.push({ path, signal: options.signal })
      if (fault === 'register-timeout') {
        const err = new Error(
          'Account creation timed out before the server responded. Your account may still have been created — try signing in or checking before submitting again.',
        )
        err.name = 'TimeoutError'
        throw err
      }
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

  if (mode === 'auth-timeout') {
    await waitFor(loginScreen, 'sign-in after initial 401')
    fault = 'login-timeout'
    signIn('alice', 'Browser-test-password')
    await waitFor(
      () => text('.auth-card [role="alert"]').includes('Sign-in timed out before the server responded'),
      'login TimeoutError alert',
    )
    check(find('#login-password').value === '', 'Login password was not cleared after TimeoutError')
    check(find('.auth-primary').disabled === false, 'Login button stayed disabled after TimeoutError')
    check(loginRequests === 1, 'Login TimeoutError triggered automatic retries')
    check(authSignals.at(-1)?.path === '/api/auth/login' && authSignals.at(-1)?.signal instanceof AbortSignal,
      'Login did not forward an AbortSignal')

    find('.auth-switch button').click()
    await waitFor(() => find('#register-title'), 'registration form')
    fault = 'register-timeout'
    change('#register-username', 'new-account')
    change('#register-email', 'student@example.test')
    change('#register-password', 'Synthetic-password')
    change('#register-confirm-password', 'Synthetic-password')
    find('.auth-card form').requestSubmit()
    await waitFor(
      () => text('.auth-card [role="alert"]').includes('Account creation timed out before the server responded'),
      'register TimeoutError alert',
    )
    check(find('#register-password').value === '' && find('#register-confirm-password').value === '',
      'Registration passwords were not cleared after TimeoutError')
    check(find('.auth-primary').disabled === false, 'Register button stayed disabled after TimeoutError')
    check(registerRequests === 1, 'Register TimeoutError triggered automatic retries')
    check(authSignals.at(-1)?.path === '/api/auth/register' && authSignals.at(-1)?.signal instanceof AbortSignal,
      'Register did not forward an AbortSignal')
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
    await waitFor(() => text('.exercise-progress [role="alert"]').includes('Cannot reach the server') &&
      find('.exercise-progress .retry-button'), 'chart network error with retry')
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
  await waitFor(() => ['history', 'workouts'].every(kind => held.some(request => request.kind === kind)),
    'old account workout refresh requests held in flight')
  await nav('progress', '.exercise-item')
  openChart(1)
  await waitFor(() => held.some(request => request.kind === 'progress'),
    'old account progress request held in flight')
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
  ['auth-timeout', 'Login and Register forward AbortSignal and preserve TimeoutError recovery without auto-retry'],
  ['network', 'session-check network failure offers a retry and restores a valid account'],
  ['expiry', 'valid session restores and only private 401 responses clear the tracker'],
  ['logout-race', 'expiry during logout clears the tracker before allowing another sign-in'],
  ['switch', 'logout and account switching discard late successes and 401 responses'],
]) {
  test('browser ' + description, { skip: !chrome }, () => runBrowserScenario(sessionScenario, mode))
}

const runBrowser = promisify(execFile)

async function runStrictModeAuthUnmountScenario() {
  const frontendRoot = fileURLToPath(new URL('../', import.meta.url))
  const entryId = 'virtual:strict-auth-unmount-entry.js'
  const resolvedEntryId = '\0' + entryId
  const entrySource = `
    import { StrictMode, createElement } from 'react'
    import { createRoot } from 'react-dom/client'
    import Login from ${JSON.stringify(join(frontendRoot, 'src/components/Login.jsx').replace(/\\/g, '/'))}
    import Register from ${JSON.stringify(join(frontendRoot, 'src/components/Register.jsx').replace(/\\/g, '/'))}

    window.__STRICT_AUTH_HARNESS__ = { StrictMode, createElement, createRoot, Login, Register }
  `

  const baseConfig = config({ command: 'build' })
  const output = await build({
    ...baseConfig,
    mode: 'development',
    configFile: false,
    logLevel: 'silent',
    root: frontendRoot,
    plugins: [
      {
        name: 'strict-auth-unmount-entry',
        resolveId(id) {
          if (id === entryId) return resolvedEntryId
        },
        load(id) {
          if (id === resolvedEntryId) return entrySource
        },
      },
      ...(baseConfig.plugins ?? []),
    ],
    build: {
      write: false,
      emptyOutDir: false,
      copyPublicDir: false,
      minify: false,
      rollupOptions: { input: entryId },
    },
  })

  const bundleAsset = output.output.find((item) => item.type === 'chunk' && item.isEntry)
  assert.ok(bundleAsset, 'Expected bundled StrictMode auth entry chunk')

  async function browserStrictRunner() {
    const check = (condition, message) => { if (!condition) throw new Error(message) }
    const waitFor = async (predicate, description) => {
      for (let attempt = 0; attempt < 150; attempt++) {
        if (predicate()) return
        await new Promise((resolve) => setTimeout(resolve, 15))
      }
      throw new Error('Timed out waiting for ' + description)
    }
    const setField = (selector, value) => {
      const input = document.querySelector(selector)
      check(input, 'Missing ' + selector)
      Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(input, value)
      input.dispatchEvent(new Event('input', { bubbles: true }))
      input.dispatchEvent(new Event('change', { bubbles: true }))
    }

    const runtimeErrors = []
    const origError = console.error
    console.error = (...args) => {
      runtimeErrors.push(args.map(String).join(' '))
      origError.apply(console, args)
    }
    window.addEventListener('error', (event) => runtimeErrors.push(event.message || 'window-error'))
    window.addEventListener('unhandledrejection', (event) => runtimeErrors.push(String(event.reason)))

    const json = (data, status = 200) => new Response(JSON.stringify(data), {
      status,
      headers: { 'Content-Type': 'application/json' },
    })

    const { StrictMode, createElement, createRoot, Login, Register } = window.__STRICT_AUTH_HARNESS__
    const host = document.createElement('div')
    document.body.append(host)

    let pendingLogin = null
    let pendingMe = null
    let pendingRegister = null
    let meCalls = 0

    window.fetch = async (url, options = {}) => {
      const path = new URL(url, window.location.href).pathname
      if (path === '/api/auth/csrf') return json({ headerName: 'X-CSRF-TOKEN', token: 'tok' })
      if (path === '/api/auth/login') {
        return new Promise((resolve) => {
          pendingLogin = {
            signal: options.signal,
            resolve: () => resolve(json({ id: 1, username: 'alice' })),
          }
        })
      }
      if (path === '/api/auth/me') {
        meCalls++
        return new Promise((resolve) => {
          pendingMe = {
            signal: options.signal,
            resolve: () => resolve(json({ id: 1, username: 'alice' })),
          }
        })
      }
      if (path === '/api/auth/register') {
        return new Promise((resolve) => {
          pendingRegister = {
            signal: options.signal,
            resolve: () => resolve(json({ id: 2, username: 'bob' }, 201)),
          }
        })
      }
      throw new Error('Unexpected fetch: ' + path)
    }

    // 1. StrictMode Login: unmount while POST /api/auth/login is pending.
    let authenticatedCalls = 0
    let root = createRoot(host)
    root.render(
      createElement(
        StrictMode,
        null,
        createElement(Login, {
          onAuthenticated: () => { authenticatedCalls++ },
          onShowRegister: () => {},
        }),
      ),
    )
    await waitFor(() => document.querySelector('#login-username'), 'StrictMode Login mount')
    setField('#login-username', 'alice')
    setField('#login-password', 'Browser-test-password')
    document.querySelector('.auth-card form').requestSubmit()
    await waitFor(() => pendingLogin, 'pending POST /api/auth/login')
    check(pendingLogin.signal instanceof AbortSignal, 'Login missing AbortSignal')
    root.unmount()
    check(pendingLogin.signal.aborted, 'Login unmount did not abort in-flight POST /api/auth/login')
    pendingLogin.resolve()
    await new Promise((resolve) => setTimeout(resolve, 25))
    check(meCalls === 0, 'Aborted Login still called getCurrentUser')
    check(authenticatedCalls === 0, 'Aborted Login still invoked onAuthenticated')

    // 2. StrictMode Login: unmount while follow-up GET /api/auth/me is pending.
    pendingLogin = null
    pendingMe = null
    meCalls = 0
    authenticatedCalls = 0
    root = createRoot(host)
    root.render(
      createElement(
        StrictMode,
        null,
        createElement(Login, {
          onAuthenticated: () => { authenticatedCalls++ },
          onShowRegister: () => {},
        }),
      ),
    )
    await waitFor(() => document.querySelector('#login-username'), 'second StrictMode Login mount')
    setField('#login-username', 'alice')
    setField('#login-password', 'Browser-test-password')
    document.querySelector('.auth-card form').requestSubmit()
    await waitFor(() => pendingLogin, 'pending POST /api/auth/login (step 2)')
    pendingLogin.resolve()
    await waitFor(() => pendingMe, 'pending GET /api/auth/me')
    check(pendingMe.signal instanceof AbortSignal, 'getCurrentUser after Login missing AbortSignal')
    root.unmount()
    check(pendingMe.signal.aborted, 'Login unmount did not abort follow-up GET /api/auth/me')
    pendingMe.resolve()
    await new Promise((resolve) => setTimeout(resolve, 25))
    check(authenticatedCalls === 0, 'Aborted follow-up getCurrentUser still invoked onAuthenticated')

    // 3. StrictMode Register: unmount while POST /api/auth/register is pending.
    let registeredCalls = 0
    root = createRoot(host)
    root.render(
      createElement(
        StrictMode,
        null,
        createElement(Register, {
          onRegistered: () => { registeredCalls++ },
          onShowLogin: () => {},
        }),
      ),
    )
    await waitFor(() => document.querySelector('#register-username'), 'StrictMode Register mount')
    setField('#register-username', 'new-user')
    setField('#register-email', 'new-user@example.test')
    setField('#register-password', 'Synthetic-password')
    setField('#register-confirm-password', 'Synthetic-password')
    document.querySelector('.auth-card form').requestSubmit()
    await waitFor(() => pendingRegister, 'pending POST /api/auth/register')
    check(pendingRegister.signal instanceof AbortSignal, 'Register missing AbortSignal')
    root.unmount()
    check(pendingRegister.signal.aborted, 'Register unmount did not abort in-flight POST /api/auth/register')
    pendingRegister.resolve()
    await new Promise((resolve) => setTimeout(resolve, 25))
    check(registeredCalls === 0, 'Aborted Register still invoked onRegistered')

    check(runtimeErrors.length === 0, `Unexpected runtime/console errors: ${runtimeErrors.join('; ')}`)
  }

  const assets = new Map(output.output.map((item) => [item.fileName, item.code ?? item.source]))
  const runnerScript = `
    window.__RUN_STRICT_AUTH__ = async () => {
      try {
        await (${browserStrictRunner.toString()})();
        document.documentElement.dataset.browserTest = 'pass';
      } catch (error) {
        document.documentElement.dataset.browserTest = 'fail';
        const pre = document.createElement('pre');
        pre.id = 'browser-test-error';
        pre.textContent = error?.stack || String(error);
        document.body.append(pre);
      }
    };
  `
  const html = `<!doctype html><html><head><meta charset="utf-8"><script type="module" src="/${bundleAsset.fileName}"></script><script>${runnerScript}</script></head><body><script type="module">window.__RUN_STRICT_AUTH__();</script></body></html>`
  const mimeTypes = { '.js': 'text/javascript', '.css': 'text/css' }
  const server = createServer((request, response) => {
    const filename = request.url === '/' ? null : request.url.slice(1)
    if (!filename) {
      response.writeHead(200, { 'Content-Type': 'text/html' }).end(html)
      return
    }
    const resource = assets.get(filename)
    if (!resource) return response.writeHead(404).end()
    response.writeHead(200, { 'Content-Type': mimeTypes[extname(filename)] ?? 'application/octet-stream' }).end(resource)
  })

  const temp = resolve(tmpdir())
  const profile = await mkdtemp(join(temp, 'gym-progress-strict-auth-'))
  assert.equal(dirname(resolve(profile)), temp)
  try {
    await new Promise((resolveServer, rejectServer) => {
      server.once('error', rejectServer)
      server.listen(0, '127.0.0.1', resolveServer)
    })
    const args = [
      '--headless', '--disable-background-networking', '--no-first-run', '--disable-gpu',
      '--user-data-dir=' + profile, '--window-size=1100,1000',
      '--virtual-time-budget=15000', '--dump-dom',
      'http://127.0.0.1:' + server.address().port + '/',
    ]
    if (process.env.GYM_PROGRESS_CHROME_NO_SANDBOX === '1' ||
        (process.platform === 'linux' && process.getuid?.() === 0)) args.unshift('--no-sandbox')
    const { stdout, stderr } = await runBrowser(chrome, args, { timeout: 40_000, maxBuffer: 2_000_000 })
    const failure = stdout.match(/<pre id="browser-test-error">([\s\S]*?)<\/pre>/)?.[1]
    assert.ok(stdout.includes('data-browser-test="pass"'), failure ?? stderr)
  } finally {
    server.close()
    await rm(profile, { recursive: true, force: true, maxRetries: 4 })
  }
}

test('browser StrictMode Login and Register abort on unmount without stale callbacks', { skip: !chrome }, async () => {
  await runStrictModeAuthUnmountScenario()
})
