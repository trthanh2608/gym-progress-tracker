import test from 'node:test'
import { chrome, runBrowserScenario } from './support/browser.mjs'

async function navigationScenario(mode) {
  if (mode === 'deep-link') {
    window.history.replaceState(null, '', '#/nutrition')
  } else if (mode === 'invalid-hash') {
    window.history.replaceState(null, '', '#/nonexistent-route')
  } else if (mode === 'guest-hash') {
    window.history.replaceState(null, '', '#/workouts')
  } else if (mode === 'expiry-preserves-hash') {
    window.history.replaceState(null, '', '#/body-weight')
  }

  let account = ['flow', 'guest-hash', 'explicit-logout-hash'].includes(mode)
    ? null
    : { id: 7, username: 'alice' }
  let exercisesMode = mode === 'retry-recovery' ? 'fail-typeerror' : 'ok'
  let historyMode = mode === 'retry-recovery' ? 'fail-503' : 'ok'
  let expireNextWeightDelete = false
  let deferredExercises
  let deferredHistory
  let workoutsList = [{ id: 10, exercise: { id: 1, name: 'Barbell Back Squat' }, workoutDate: '2026-11-20' }]
  let historyRecords = mode === 'retry-recovery'
    ? [{ id: 10, exerciseId: 1, exerciseName: 'Barbell Back Squat', workoutDate: '2026-11-20', sets: [] }]
    : [{ id: 10, exerciseId: 1, exerciseName: 'Barbell Back Squat', workoutDate: '2026-11-20',
      sets: [{ id: 100, setNumber: 1, weight: 80, reps: 5 }] }]
  const reads = {}
  const check = (condition, message) => { if (!condition) throw new Error(message) }
  const find = (selector) => document.querySelector(selector)
  const all = (selector) => [...document.querySelectorAll(selector)]
  const text = (selector) => find(selector)?.textContent ?? ''
  const navLink = (id) => find(`.app-nav a[data-section="${id}"]`)
  const activeNavId = () => find('.app-nav a[aria-current="page"]')?.getAttribute('data-section') ?? null
  const json = (data, status = 200) => new Response(JSON.stringify(data), {
    status, headers: { 'Content-Type': 'application/json' },
  })
  const waitFor = async (predicate, description) => {
    for (let attempt = 0; attempt < 150; attempt++) {
      if (predicate()) return
      await new Promise((resolve) => setTimeout(resolve, 20))
    }
    throw new Error('Timed out waiting for ' + description)
  }

  window.fetch = async (url, options = {}) => {
    const path = new URL(url, window.location.href).pathname
    const method = options.method ?? 'GET'
    reads[path] = (reads[path] ?? 0) + 1

    if (path === '/api/auth/me') {
      return account ? json(account) : json({}, 401)
    }
    if (path === '/api/auth/csrf') return json({ headerName: 'X-CSRF-TOKEN', token: 'nav-token' })
    if (path === '/api/auth/login' && method === 'POST') {
      const body = JSON.parse(options.body)
      account = body.username === 'bob' ? { id: 8, username: 'bob' } : { id: 7, username: 'alice' }
      return json(account)
    }
    if (path === '/api/auth/logout' && method === 'POST') {
      account = null
      return new Response(null, { status: 204 })
    }
    if (!account) return json({}, 401)
    if (path === '/api/exercises') {
      if (exercisesMode === 'fail-typeerror') {
        throw new TypeError('Failed to fetch')
      }
      if (exercisesMode === 'defer') {
        return new Promise((resolve) => {
          deferredExercises = () => resolve(json([{ id: 1, name: 'Barbell Back Squat', muscleGroup: 'Legs' }]))
        })
      }
      return json([{ id: 1, name: 'Barbell Back Squat', muscleGroup: 'Legs' }])
    }
    if (path === '/api/workout-logs' && method === 'GET') {
      return json(workoutsList)
    }
    if (path.startsWith('/api/workout-logs/') && method === 'DELETE') {
      workoutsList = []
      historyRecords = []
      return new Response(null, { status: 204 })
    }
    if (path === '/api/workout-logs/history') {
      if (historyMode === 'fail-503') {
        return json({}, 503)
      }
      if (historyMode === 'fail-typeerror') {
        throw new TypeError('Load failed')
      }
      if (historyMode === 'defer') {
        return new Promise((resolve) => {
          deferredHistory = () => resolve(json(historyRecords))
        })
      }
      return json(historyRecords)
    }
    if (path === '/api/body-weight-logs' && method === 'GET') {
      return json([{ id: 20, logDate: '2026-11-20', weight: 74.2 }])
    }
    if (path.startsWith('/api/body-weight-logs/') && method === 'DELETE') {
      if (expireNextWeightDelete) {
        account = null
        return json({}, 401)
      }
      return new Response(null, { status: 204 })
    }
    if (path === '/api/nutrition-logs') {
      return json([{ id: 30, logDate: '2026-11-20', calories: 2200, protein: 150, carbs: 220, fat: 70 }])
    }
    if (path === '/api/exercises/1/progress') {
      return json([{ date: '2026-11-20', weight: 80, reps: 5 }])
    }
    throw new Error(`Unexpected request: ${method} ${path}`)
  }

  const change = (selector, value) => {
    const input = find(selector)
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(input, value)
    input.dispatchEvent(new Event('input', { bubbles: true }))
    input.dispatchEvent(new Event('change', { bubbles: true }))
  }

  const assertExclusiveSection = (expectedId) => {
    check(activeNavId() === expectedId, `Expected active nav "${expectedId}", got "${activeNavId()}"`)
    check(Boolean(find('.dashboard-section')) === (expectedId === 'overview'), 'Overview visibility mismatch')
    check(Boolean(find('.workout-form-card')) === (expectedId === 'workouts'), 'WorkoutForm visibility mismatch')
    check(Boolean(find('.workout-history-section')) === (expectedId === 'workouts'), 'WorkoutHistory visibility mismatch')
    check(Boolean(find('.nutrition-form-card')) === (expectedId === 'nutrition'), 'NutritionForm visibility mismatch')
    check(Boolean(find('.nutrition-history-section')) === (expectedId === 'nutrition'), 'NutritionHistory visibility mismatch')
    check(Boolean(find('.body-weight-form-card')) === (expectedId === 'body-weight'), 'BodyWeightForm visibility mismatch')
    check(Boolean(find('.body-weight-history-section')) === (expectedId === 'body-weight'), 'BodyWeightHistory visibility mismatch')
    check(Boolean(find('.exercises-section')) === (expectedId === 'progress'), 'Progress exercises visibility mismatch')
  }

  if (mode === 'deep-link') {
    await waitFor(() => activeNavId() === 'nutrition' && find('.nutrition-history-section'), 'deep-linked nutrition section')
    assertExclusiveSection('nutrition')
    check(window.location.hash === '#/nutrition', 'Deep-linked hash should be preserved')
    return
  }

  if (mode === 'invalid-hash') {
    await waitFor(() => activeNavId() === 'overview' && find('.dashboard-section'), 'overview fallback on invalid hash')
    assertExclusiveSection('overview')
    return
  }

  if (mode === 'guest-hash') {
    await waitFor(() => find('#login-title'), 'login screen on guest deep link')
    check(!find('.app-nav') && !find('.dashboard-section'), 'Auth bypass leaked tracker before login')
    check(window.location.hash === '#/workouts', 'Signed-out page altered location.hash')
    check(!reads['/api/workout-logs'] && !reads['/api/exercises'], 'Private requests ran while signed out')
    change('#login-username', 'alice')
    change('#login-password', 'Synthetic-password!')
    find('.auth-card form').requestSubmit()
    await waitFor(() => activeNavId() === 'workouts' && find('.workout-form-card'), 'post-login target section')
    assertExclusiveSection('workouts')
    return
  }

  if (mode === 'explicit-logout-hash') {
    await waitFor(() => find('#login-title'), 'initial guest login')
    const baseHref = window.location.pathname + window.location.search
    change('#login-username', 'alice')
    change('#login-password', 'Synthetic-password!')
    find('.auth-card form').requestSubmit()

    await waitFor(() => activeNavId() === 'overview', 'alice logged in at overview')
    navLink('body-weight').click()
    await waitFor(() => activeNavId() === 'body-weight' && find('.body-weight-history-section'), 'alice at body-weight')
    check(window.location.hash === '#/body-weight', 'Hash did not update to body-weight')

    find('.logout-button').click()
    await waitFor(() => find('#login-title') && document.body.textContent.includes('You have been logged out.'),
      'login after explicit logout')
    check(window.location.hash === '', 'Explicit logout did not clear window.location.hash')
    check(window.location.pathname + window.location.search === baseHref, 'Explicit logout altered pathname or search')

    change('#login-username', 'bob')
    change('#login-password', 'Synthetic-password!')
    find('.auth-card form').requestSubmit()
    await waitFor(() => activeNavId() === 'overview' && find('.dashboard-section'), 'bob starts at overview')
    assertExclusiveSection('overview')
    return
  }

  if (mode === 'expiry-preserves-hash') {
    await waitFor(() => activeNavId() === 'body-weight' && find('.body-weight-history-item'), 'alice at body-weight before expiry')
    expireNextWeightDelete = true
    all('.body-weight-history-item button').find((btn) => btn.textContent.trim() === 'Delete').click()
    await waitFor(() => find('.body-weight-entry-dialog .log-action--danger'), 'delete dialog for expiry')
    find('.body-weight-entry-dialog .log-action--danger').click()
    await waitFor(() => find('#login-title') && document.body.textContent.includes('Your session has expired'),
      'login after session expiry')
    check(window.location.hash === '#/body-weight', 'Session expiration cleared section hash unexpectedly')
    return
  }

  if (mode === 'retry-recovery') {
    await waitFor(() => activeNavId() === 'overview' && find('.dashboard-section'), 'initial overview')
    navLink('workouts').click()
    await waitFor(() => find('.workout-form-card .retry-button') && find('.workout-history-section .retry-button'),
      'retry buttons for failed exercises and workout history')
    check(text('.workout-form-card .error-message').includes('Cannot reach the server. Check your connection and try again.'),
      'TypeError on exercises was not normalized cleanly')

    // WorkoutHistory retry: transient TypeError -> then deferred recovery without duplicate reads -> success.
    historyMode = 'fail-typeerror'
    find('.workout-history-section .retry-button').click()
    await waitFor(() => text('.workout-history-section .error-message').includes('Cannot reach the server'),
      'normalized TypeError after workout history retry')
    historyMode = 'defer'
    const historyReadsBefore = reads['/api/workout-logs/history']
    find('.workout-history-section .retry-button').click()
    await waitFor(() => text('.workout-history-section').includes('Loading workout history') && deferredHistory,
      'loading state while retrying workout history')
    check(reads['/api/workout-logs/history'] === historyReadsBefore + 1, 'Duplicate history retry request sent')
    deferredHistory()
    await waitFor(() => find('.workout-history-item'), 'recovered empty workout in history')

    // Exercises retry from WorkoutForm: deferred -> form disabled while loading -> recovers both WorkoutForm & Progress.
    exercisesMode = 'defer'
    const exerciseReadsBefore = reads['/api/exercises']
    find('.workout-form-card .retry-button').click()
    await waitFor(() => find('#exercise').disabled && deferredExercises, 'disabled form while retrying exercises')
    check(reads['/api/exercises'] === exerciseReadsBefore + 1, 'Duplicate exercises retry request sent')
    deferredExercises()
    await waitFor(() => find('#exercise option[value="1"]') && !find('.workout-form-card .retry-button'),
      'restored exercise select options after retry')

    navLink('progress').click()
    await waitFor(() => find('.exercise-item .progress-button') && !find('.exercises-section .retry-button'),
      'restored exercise list on Progress section after shared retry')

    // Failed refresh after successful workout deletion still surfaces error + Retry alongside delete notice.
    navLink('workouts').click()
    await waitFor(() => find('.workout-history-item'), 'workouts section before post-delete refresh failure')
    historyMode = 'fail-typeerror'
    const delBtn = all('.workout-item-header button').find((btn) => btn.textContent.trim() === 'Delete Workout')
    delBtn.click()
    await waitFor(() => find('.workout-delete-dialog .log-action--danger'), 'delete workout dialog')
    find('.workout-delete-dialog .log-action--danger').click()
    await waitFor(() =>
      text('.workout-history-section').includes('Workout deleted.') &&
      text('.workout-history-section .error-message').includes('Cannot reach the server') &&
      find('.workout-history-section .retry-button'),
    'delete notice shown alongside failed refresh error and Retry button')
    historyMode = 'ok'
    find('.workout-history-section .retry-button').click()
    await waitFor(() => text('.workout-history-section').includes('No workouts logged yet.') &&
      !find('.workout-history-section .retry-button'), 'recovered empty workout history after retry')
    return
  }

  // Full navigation flow: start signed out -> sign in -> switch sections -> back/forward -> responsive mobile -> logout.
  await waitFor(() => find('#login-title'), 'guest login screen')
  check(window.location.hash === '', 'Guest boot should not alter empty hash')
  change('#login-username', 'alice')
  change('#login-password', 'Synthetic-password!')
  find('.auth-card form').requestSubmit()

  await waitFor(() => activeNavId() === 'overview' && find('.dashboard-section'), 'initial overview after sign in')
  await waitFor(() => find('.dashboard-card .dashboard-value')?.textContent === '1', 'loaded overview card count')
  assertExclusiveSection('overview')

  const links = all('nav[aria-label="Primary"] a')
  check(links.length === 5, `Expected 5 primary navigation links, got ${links.length}`)
  check(links.every((link) => link.getAttribute('href')?.startsWith('#/') && link.tabIndex >= 0),
    'Primary nav links must be keyboard-focusable anchor elements')
  check(reads['/api/exercises'] === 1, `Expected 1 exercise catalog fetch on sign in, got ${reads['/api/exercises']}`)

  // Desktop sidebar layout check (>760px viewport)
  const sidebarRect = find('.app-shell-sidebar').getBoundingClientRect()
  const workspaceRect = find('.app-shell-workspace').getBoundingClientRect()
  check(sidebarRect.right <= workspaceRect.left + 1, 'Desktop sidebar should sit beside workspace')

  const initialReads = { ...reads }

  // Switch through every section cleanly via primary nav
  for (const [id, readySelector] of [
    ['workouts', '#exercise option[value="1"]'],
    ['nutrition', '.nutrition-history-item'],
    ['body-weight', '.body-weight-history-item'],
    ['progress', '.exercise-item .progress-button'],
  ]) {
    navLink(id).click()
    await waitFor(() => activeNavId() === id && find(readySelector), `section ${id}`)
    check(window.location.hash === `#/${id}`, `Hash mismatch for ${id}: ${window.location.hash}`)
    assertExclusiveSection(id)
  }

  // Switching sections must reuse shared Tracker collections without refetching them.
  for (const sharedPath of ['/api/exercises', '/api/workout-logs', '/api/workout-logs/history', '/api/body-weight-logs', '/api/nutrition-logs']) {
    check(reads[sharedPath] === initialReads[sharedPath], `Section switching refetched ${sharedPath}`)
  }

  // Open Progress chart once on Progress section.
  find('.exercise-item .progress-button').click()
  await waitFor(() => find('.exercise-progress__point'), 'progress chart point')

  // Browser back / forward updates active section.
  window.history.back()
  await waitFor(() => activeNavId() === 'body-weight' && find('.body-weight-history-section'), 'history.back to body-weight')
  assertExclusiveSection('body-weight')

  window.history.forward()
  await waitFor(() => activeNavId() === 'progress' && find('.exercises-section'), 'history.forward to progress')
  assertExclusiveSection('progress')

  // Invalid runtime hashChange resolves to overview.
  window.location.hash = '#/broken-section'
  await waitFor(() => activeNavId() === 'overview' && find('.dashboard-section'), 'fallback to overview on invalid runtime hash')
  assertExclusiveSection('overview')

  // Responsive mobile check (<=760px container & stacking geometry + zero overflow + visible logout).
  const root = find('#root')
  for (const mobileWidth of [375, 320]) {
    root.style.width = `${mobileWidth}px`
    for (const id of ['overview', 'workouts', 'nutrition', 'body-weight', 'progress']) {
      navLink(id).click()
      await waitFor(() => activeNavId() === id, `mobile switch to ${id} at ${mobileWidth}px`)
      await new Promise((resolve) => setTimeout(resolve, 20))
      const rootRect = root.getBoundingClientRect()
      const mobileSidebar = find('.app-shell-sidebar').getBoundingClientRect()
      const mobileWorkspace = find('.app-shell-workspace').getBoundingClientRect()
      check(mobileSidebar.bottom <= mobileWorkspace.top + 1,
        `Sidebar should stack above workspace on ${id} at ${mobileWidth}px`)
      check(root.scrollWidth <= root.clientWidth, `Section ${id} overflows #root at ${mobileWidth}px`)
      const logoutRect = find('.logout-button').getBoundingClientRect()
      const accountRect = find('.header-account').getBoundingClientRect()
      check(logoutRect.width > 0 && logoutRect.height > 0 && logoutRect.right <= rootRect.right + 1,
        `Logout button clipped or invisible on ${id} at ${mobileWidth}px`)
      check(accountRect.width > 0 && accountRect.height > 0, `Account status invisible on ${id} at ${mobileWidth}px`)
    }
  }
  root.style.width = ''

  // Logout unmounts AppShell & clears session cleanly.
  find('.logout-button').click()
  await waitFor(() => find('#login-title'), 'login after logout')
  check(!find('.app-nav') && !find('.dashboard-section'), 'Navigation shell survived logout')
}

test('browser section navigation routes cleanly, preserves shared collections, supports history back/forward, and stays overflow-free on mobile',
  { skip: !chrome }, () => runBrowserScenario(navigationScenario, 'flow'))

test('browser section navigation preserves a deep-linked hash on initial authenticated load',
  { skip: !chrome }, () => runBrowserScenario(navigationScenario, 'deep-link'))

test('browser section navigation falls back to Overview for unknown hashes',
  { skip: !chrome }, () => runBrowserScenario(navigationScenario, 'invalid-hash'))

test('browser section navigation preserves auth guard and deep-link target across guest login',
  { skip: !chrome }, () => runBrowserScenario(navigationScenario, 'guest-hash'))

test('browser section navigation supports Retry recovery across exercises, workout history, TypeError offline errors, and post-delete refresh failure',
  { skip: !chrome }, () => runBrowserScenario(navigationScenario, 'retry-recovery'))

test('browser explicit logout clears section hash so next account opens Overview',
  { skip: !chrome }, () => runBrowserScenario(navigationScenario, 'explicit-logout-hash'))

test('browser automatic session expiration preserves current section hash across re-login',
  { skip: !chrome }, () => runBrowserScenario(navigationScenario, 'expiry-preserves-hash'))
