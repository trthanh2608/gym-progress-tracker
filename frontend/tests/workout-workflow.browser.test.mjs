import test from 'node:test'
import { chrome, runBrowserScenario } from './support/browser.mjs'

async function workoutWorkflowScenario(mode) {
  const exercises = [
    { id: 1, name: 'Barbell Back Squat', muscleGroup: 'Legs' },
    { id: 2, name: 'Bench Press', muscleGroup: 'Chest' },
  ]
  const workouts = []
  const sets = []
  let nextWorkoutId = 10
  let nextSetId = 100
  let networkFailNext = false
  let ownershipFailNext = false
  let forbiddenNext = false
  let conflictNext = false
  let expireNext = false
  let deferredWorkoutDelete = null
  let deleteWorkoutCalls = 0
  const postPayloads = []

  const json = (data, status = 200) => new Response(JSON.stringify(data), {
    status, headers: { 'Content-Type': 'application/json' },
  })
  const check = (condition, message) => { if (!condition) throw new Error(message) }
  const find = selector => document.querySelector(selector)
  const all = selector => [...document.querySelectorAll(selector)]
  const text = selector => find(selector)?.textContent ?? ''
  const waitFor = async (predicate, description) => {
    for (let attempt = 0; attempt < 150; attempt++) {
      if (predicate()) return
      await new Promise(resolve => setTimeout(resolve, 20))
    }
    throw new Error('Timed out waiting for ' + description)
  }
  const change = (selector, value) => {
    const input = find(selector)
    check(input, 'Missing input ' + selector)
    const proto = input instanceof HTMLSelectElement ? HTMLSelectElement.prototype : HTMLInputElement.prototype
    Object.getOwnPropertyDescriptor(proto, 'value').set.call(input, value)
    input.dispatchEvent(new Event('input', { bubbles: true }))
    input.dispatchEvent(new Event('change', { bubbles: true }))
  }

  window.fetch = async (url, options = {}) => {
    const path = new URL(url, window.location.href).pathname
    const method = options.method ?? 'GET'
    if (path === '/api/auth/me') return json({ id: 7, username: 'synthetic' })
    if (path === '/api/auth/csrf') return json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-tok' })
    if (path === '/api/exercises') return json(exercises)
    if (path === '/api/body-weight-logs' || path === '/api/nutrition-logs') return json([])
    if (path === '/api/workout-logs' && method === 'GET') return json(workouts)
    if (path === '/api/workout-logs/history') {
      return json(workouts.map(w => ({
        ...w,
        sets: sets.filter(s => s.workoutLogId === w.id).sort((a, b) => a.setNumber - b.setNumber),
      })))
    }
    if (/^\/api\/exercises\/\d+\/progress$/.test(path)) {
      const exId = Number(path.split('/')[3])
      return json(sets
        .filter(s => workouts.find(w => w.id === s.workoutLogId)?.exercise.id === exId)
        .map(s => ({
          date: workouts.find(w => w.id === s.workoutLogId).workoutDate,
          weight: s.weight,
          reps: s.reps,
        })))
    }

    if (networkFailNext) {
      networkFailNext = false
      throw new TypeError('Simulated network outage')
    }
    if (ownershipFailNext) {
      ownershipFailNext = false
      return json({ status: 404, message: 'Workout log not found' }, 404)
    }
    if (forbiddenNext) {
      forbiddenNext = false
      return json({ status: 403, message: 'Access denied or invalid CSRF token' }, 403)
    }
    if (conflictNext) {
      conflictNext = false
      return json({ status: 409, message: 'Workout cannot be deleted while dependent records exist' }, 409)
    }
    if (expireNext) {
      expireNext = false
      return json({ status: 401, message: 'Authentication required' }, 401)
    }

    if (path === '/api/workout-logs' && method === 'POST') {
      const body = JSON.parse(options.body)
      postPayloads.push(body)
      const workout = {
        id: nextWorkoutId++,
        exercise: exercises.find(e => e.id === body.exerciseId),
        workoutDate: body.workoutDate,
      }
      workouts.push(workout)
      const set = { id: nextSetId++, workoutLogId: workout.id, setNumber: 1, weight: body.weight, reps: body.reps }
      sets.push(set)
      return json({ ...workout, sets: [set], exerciseSetId: set.id, weight: set.weight, reps: set.reps, setNumber: 1 }, 201)
    }

    if (path === '/api/exercise-sets' && method === 'POST') {
      const body = JSON.parse(options.body)
      postPayloads.push(body)
      const existing = sets.filter(s => s.workoutLogId === body.workoutLogId)
      const setNumber = existing.length ? Math.max(...existing.map(s => s.setNumber)) + 1 : 1
      const created = { id: nextSetId++, workoutLogId: body.workoutLogId, setNumber, weight: body.weight, reps: body.reps }
      sets.push(created)
      return json(created)
    }

    const setId = Number(path.split('/').at(-1))
    if (path.startsWith('/api/exercise-sets/') && method === 'PUT') {
      const body = JSON.parse(options.body)
      postPayloads.push(body)
      const target = sets.find(s => s.id === setId)
      if (!target) return json({}, 404)
      target.weight = body.weight
      target.reps = body.reps
      target.setNumber = body.setNumber
      return json(target)
    }

    if (path.startsWith('/api/exercise-sets/') && method === 'DELETE') {
      const idx = sets.findIndex(s => s.id === setId)
      if (idx === -1) return json({}, 404)
      sets.splice(idx, 1)
      return new Response(null, { status: 204 })
    }

    if (path.startsWith('/api/workout-logs/') && method === 'DELETE') {
      deleteWorkoutCalls++
      const workoutId = Number(path.split('/').at(-1))
      const finishDelete = () => {
        if (sets.some(s => s.workoutLogId === workoutId)) return json({}, 409)
        const idx = workouts.findIndex(w => w.id === workoutId)
        if (idx === -1) return json({}, 404)
        workouts.splice(idx, 1)
        return new Response(null, { status: 204 })
      }
      if (deferredWorkoutDelete) {
        const resolve = deferredWorkoutDelete
        deferredWorkoutDelete = null
        return new Promise(done => { resolve.finish = () => done(finishDelete()) })
      }
      return finishDelete()
    }

    throw new Error('Unexpected API call: ' + method + ' ' + path)
  }

  const navWorkouts = async () => {
    find('.app-nav a[data-section="workouts"]').click()
    await waitFor(() => find('.workout-history-section'), 'workouts section')
  }
  const checkDashboardCount = async (expected) => {
    find('.app-nav a[data-section="overview"]').click()
    await waitFor(() => find('.dashboard-card .dashboard-value'), 'overview count')
    check(text('.dashboard-card .dashboard-value') === expected, 'Dashboard count mismatch')
    await navWorkouts()
  }

  await waitFor(() => find('.app-nav a[data-section="workouts"]'), 'loaded navigation')
  await navWorkouts()
  await waitFor(() => find('#exercise option[value="1"]'), 'loaded workouts catalog')

  if (mode === 'errors-and-expiry') {
    // Seed one workout first
    change('#exercise', '1')
    change('#workoutDate', '2026-11-16')
    change('#weight', '60.5')
    change('#reps', '8')
    find('.workout-form').requestSubmit()
    await waitFor(() => all('.workout-set-row').length === 1, 'initial set')

    // Network failure on Add Set preserves entered draft values
    find('.workout-item-header button').click()
    await waitFor(() => find('.workout-set-dialog'), 'add set dialog')
    change('.workout-set-dialog input[name="weight"]', '62.5')
    change('.workout-set-dialog input[name="reps"]', '6')
    networkFailNext = true
    find('.workout-set-dialog .log-action--save').click()
    await waitFor(() => text('.workout-set-dialog [role="alert"]').includes('Could not reach the server'),
      'network error in dialog')
    check(find('.workout-set-dialog input[name="weight"]').value === '62.5', 'Weight cleared on error')
    check(find('.workout-set-dialog input[name="reps"]').value === '6', 'Reps cleared on error')

    // 404 ownership error shows safe unavailable message
    ownershipFailNext = true
    find('.workout-set-dialog .log-action--save').click()
    await waitFor(() => text('.workout-set-dialog [role="alert"]').includes('no longer available'),
      '404 ownership error in dialog')

    // 401 session expiration exits tracker cleanly
    expireNext = true
    find('.workout-set-dialog .log-action--save').click()
    await waitFor(() => find('#login-title') && text('.auth-card').includes('session has expired'),
      'session expiry from set dialog')
    return
  }

  if (mode === 'delete-workout-errors') {
    change('#exercise', '1')
    change('#workoutDate', '2026-11-16')
    change('#weight', '60.5')
    change('#reps', '8')
    find('.workout-form').requestSubmit()
    await waitFor(() => all('.workout-set-row').length === 1, 'initial workout')

    // Delete the set so Delete Workout appears
    all('.workout-set-row')[0].querySelectorAll('button')[1].click()
    await waitFor(() => find('.workout-set-dialog .log-action--danger'), 'delete set dialog')
    find('.workout-set-dialog .log-action--danger').click()
    await waitFor(() => text('.workout-history-section').includes('No sets recorded yet.'), 'empty workout')

    const deleteWorkoutBtn = [...all('.workout-item-header button')].find(b => b.textContent.trim() === 'Delete Workout')
    check(deleteWorkoutBtn, 'Delete Workout button missing on empty workout')
    deleteWorkoutBtn.click()
    await waitFor(() => find('.workout-delete-dialog'), 'delete workout dialog')

    // 403, 404, 409, and network failures keep the workout card visible and allow retry
    for (const [trigger, expected] of [
      [() => { forbiddenNext = true }, 'Could not verify this request'],
      [() => { ownershipFailNext = true }, 'no longer available'],
      [() => { conflictNext = true }, 'still contains sets'],
      [() => { networkFailNext = true }, 'Could not reach the server'],
    ]) {
      trigger()
      find('.workout-delete-dialog .log-action--danger').click()
      await waitFor(() => text('.workout-delete-dialog [role="alert"]').includes(expected),
        'error feedback: ' + expected)
      check(all('.workout-history-item').length === 1, 'Failed delete removed workout card')
    }

    // 401 session expiration exits cleanly
    expireNext = true
    find('.workout-delete-dialog .log-action--danger').click()
    await waitFor(() => find('#login-title') && text('.auth-card').includes('session has expired'),
      'session expiry from delete workout dialog')
    return
  }

  // 1. Fractional reps (2.5), 0, and -3 on WorkoutForm show inline validation, preserve inputs, and never submit.
  change('#exercise', '1')
  change('#workoutDate', '2026-11-16')
  change('#weight', '23.5')
  for (const invalidReps of ['2.5', '0', '-3']) {
    change('#reps', invalidReps)
    find('.workout-form').requestSubmit()
    await waitFor(() => find('#reps-error'), 'reps validation error for ' + invalidReps)
    check(find('#reps').value === invalidReps, 'Reps input was altered for ' + invalidReps)
    check(find('#weight').value === '23.5', 'Weight input was lost')
    check(postPayloads.length === 0, 'Invalid form submitted API request')
  }

  // 2. Valid integer reps and decimal weight submit exact values; Delete Workout is hidden while sets exist.
  change('#reps', '12')
  find('.workout-form').requestSubmit()
  await waitFor(() => all('.workout-history-item').length === 1 && all('.workout-set-row').length === 1,
    'created workout in history')
  check(postPayloads[0].weight === 23.5 && postPayloads[0].reps === 12, 'Exact weight/reps were not sent')
  check(!all('.workout-item-header button').some(b => b.textContent.trim() === 'Delete Workout'),
    'Delete Workout must not be offered on nonempty workout')
  await checkDashboardCount('1')

  // 3. Add a 2nd set via WorkoutSetDialog, first checking fractional 2.5 rejection in dialog.
  const addBtn = find('.workout-item-header button')
  addBtn.click()
  await waitFor(() => find('.workout-set-dialog'), 'add set dialog')
  change('.workout-set-dialog input[name="weight"]', '25.5')
  change('.workout-set-dialog input[name="reps"]', '2.5')
  find('.workout-set-dialog .log-action--save').click()
  await waitFor(() => text('.workout-set-dialog .log-field-error').includes('whole number'),
    'fractional reps error in add dialog')
  check(postPayloads.length === 1, 'Invalid set dialog submitted API request')
  change('.workout-set-dialog input[name="reps"]', '8')
  find('.workout-set-dialog .log-action--save').click()
  await waitFor(() => all('.workout-set-row').length === 2, '2nd set added')
  check(text('.workout-history-section').includes('Set 2'), 'Set 2 label missing')

  // 4. Edit Set 2: reject 2.5 first, then save valid 27.5 kg x 6 reps.
  all('.workout-set-row')[1].querySelector('button').click()
  await waitFor(() => find('.workout-set-dialog'), 'edit set dialog')
  change('.workout-set-dialog input[name="reps"]', '2.5')
  find('.workout-set-dialog .log-action--save').click()
  await waitFor(() => text('.workout-set-dialog .log-field-error').includes('whole number'),
    'fractional reps error in edit dialog')
  change('.workout-set-dialog input[name="weight"]', '27.5')
  change('.workout-set-dialog input[name="reps"]', '6')
  find('.workout-set-dialog .log-action--save').click()
  await waitFor(() => text('.workout-history-section').includes('27.5'), 'edited set weight')

  // 5. Keyboard Escape closes dialog and restores focus to opener.
  const editOpener = all('.workout-set-row')[0].querySelector('button')
  editOpener.focus()
  editOpener.click()
  await waitFor(() => find('.workout-set-dialog'), 'edit dialog for Escape check')
  find('.workout-set-dialog').dispatchEvent(new Event('cancel', { cancelable: true }))
  await waitFor(() => !find('.workout-set-dialog'), 'dialog dismissed via cancel/Escape')
  check(document.activeElement === editOpener, 'Focus did not return to opener button')

  // 6. Delete both sets until workout is empty -> workout remains visible with "No sets recorded yet." & Dashboard stays 1.
  for (let remaining = 2; remaining >= 1; remaining--) {
    all('.workout-set-row')[0].querySelectorAll('button')[1].click()
    await waitFor(() => find('.workout-set-dialog .log-action--danger'), 'delete dialog')
    if (remaining === 1) {
      check(text('.workout-set-dialog').includes('remain in Workout History'), 'Missing last-set delete note')
    }
    find('.workout-set-dialog .log-action--danger').click()
    await waitFor(() => all('.workout-set-row').length === remaining - 1, 'set deleted')
  }
  check(all('.workout-history-item').length === 1, 'Empty workout vanished from Workout History')
  check(text('.workout-history-section').includes('No sets recorded yet.'), 'Empty workout state missing')
  await checkDashboardCount('1')

  // 7. Add a new set to the empty workout and confirm mobile 320px layout has no horizontal overflow.
  find('.workout-item-header button').click()
  await waitFor(() => find('.workout-set-dialog'), 'add set to empty workout dialog')
  change('.workout-set-dialog input[name="weight"]', '30.5')
  change('.workout-set-dialog input[name="reps"]', '10')
  find('.workout-set-dialog .log-action--save').click()
  await waitFor(() => all('.workout-set-row').length === 1 && text('.workout-history-section').includes('30.5'),
    'new set added to empty workout')

  find('#root').style.width = '320px'
  await new Promise(resolve => setTimeout(resolve, 40))
  const list = find('.workout-history-list')
  check(list.scrollWidth <= list.clientWidth, 'Workout history overflows horizontally at 320px mobile width')

  // 8. Delete the remaining set, test Cancel & Escape on Delete Workout, then Confirm Delete with duplicate-click guard.
  all('.workout-set-row')[0].querySelectorAll('button')[1].click()
  await waitFor(() => find('.workout-set-dialog .log-action--danger'), 'delete final set dialog')
  find('.workout-set-dialog .log-action--danger').click()
  await waitFor(() => text('.workout-history-section').includes('No sets recorded yet.'), 'empty workout state again')

  const findDeleteWorkoutBtn = () => all('.workout-item-header button')
    .find(b => b.textContent.trim() === 'Delete Workout')
  check(findDeleteWorkoutBtn(), 'Delete Workout button should appear on empty workout')

  // Cancel preserves workout and restores focus
  findDeleteWorkoutBtn().focus()
  findDeleteWorkoutBtn().click()
  await waitFor(() => find('.workout-delete-dialog'), 'delete workout confirmation dialog')
  check(text('.workout-delete-dialog').includes('permanently remove the entire workout record'),
    'Delete workout explanation missing')
  find('.workout-delete-dialog .log-action').click()
  await waitFor(() => !find('.workout-delete-dialog'), 'dialog dismissed via Cancel')
  check(document.activeElement === findDeleteWorkoutBtn(), 'Focus did not return to Delete Workout button')
  check(deleteWorkoutCalls === 0 && all('.workout-history-item').length === 1, 'Cancel mutated workout')

  // Escape preserves workout and restores focus
  findDeleteWorkoutBtn().click()
  await waitFor(() => find('.workout-delete-dialog'), 'delete workout dialog for Escape')
  find('.workout-delete-dialog').dispatchEvent(new Event('cancel', { cancelable: true }))
  await waitFor(() => !find('.workout-delete-dialog'), 'dialog dismissed via Escape')
  check(document.activeElement === findDeleteWorkoutBtn(), 'Focus did not return after Escape')
  check(deleteWorkoutCalls === 0, 'Escape mutated workout')

  // Confirm Delete disables duplicate clicks and synchronizes History & Dashboard
  const hold = {}
  deferredWorkoutDelete = hold
  findDeleteWorkoutBtn().click()
  await waitFor(() => find('.workout-delete-dialog .log-action--danger'), 'confirm delete workout button')
  const confirmBtn = find('.workout-delete-dialog .log-action--danger')
  confirmBtn.click()
  confirmBtn.click()
  await waitFor(() => hold.finish, 'in-flight DELETE /api/workout-logs')
  check(confirmBtn.disabled, 'Confirm Delete button was not disabled while deleting')
  check(deleteWorkoutCalls === 1, 'Duplicate clicks triggered multiple DELETE requests')
  hold.finish()

  await waitFor(() =>
    all('.workout-history-item').length === 0 &&
    text('.workout-history-section').includes('No workouts logged yet.') &&
    text('.workout-history-section').includes('Workout deleted.'),
    'empty history after workout delete')
  await checkDashboardCount('0')
}

test('browser workout workflow validates integer reps, keeps empty workouts, supports multi-set add/edit/delete, empty workout deletion, keyboard & mobile',
  { skip: !chrome }, () => runBrowserScenario(workoutWorkflowScenario, 'workflow'))

test('browser workout dialogs handle network errors, 404 ownership errors, and 401 session expiration',
  { skip: !chrome }, () => runBrowserScenario(workoutWorkflowScenario, 'errors-and-expiry'))

test('browser delete workout dialog handles 403, 404, 409, network failures, and 401 session expiration',
  { skip: !chrome }, () => runBrowserScenario(workoutWorkflowScenario, 'delete-workout-errors'))
