import test from 'node:test'
import { chrome, runBrowserScenario } from './support/browser.mjs'

async function dashboardScenario(mode) {
  const empty = mode === 'states'
  const exercise = { id: 1, name: 'Bench Press', muscleGroup: 'Chest' }
  const otherExercise = { id: 2, name: 'Squat', muscleGroup: 'Legs' }
  const oldDate = '2026-11-16'
  const workouts = empty ? [] : [
    { id: 11, exercise, workoutDate: oldDate },
    { id: 12, exercise: otherExercise, workoutDate: oldDate },
  ]
  const history = []
  function logSet(workout, weight, reps, setNumber) {
    history.push({ ...workout, exerciseSetId: history.length + 100, weight, reps, setNumber })
  }
  if (!empty) {
    for (let set = 1; set <= 3; set++) logSet(workouts[0], 45, 8, set)
    for (let set = 1; set <= 2; set++) logSet(workouts[1], 50, 8, set)
  }
  const bodyWeights = empty ? [] : [
    { id: 99, logDate: '2026-11-17', weight: 81 },
    { id: 4, logDate: null, measurementDate: '2026-11-19', weight: 72.35 },
    { id: 100, logDate: '2026-11-31', weight: 92 },
  ]
  const nutrition = empty ? [] : [
    { id: 77, logDate: '2026-11-17', calories: 1999, protein: 120, carbs: 200, fat: 60 },
    { id: 3, logDate: '2026-11-19', calories: 2154.75, protein: 123.25, carbs: 0, fat: null },
    { id: 88, logDate: null, calories: 2880 },
  ]
  const workoutsPath = '/api/workout-logs'
  const historyPath = '/api/workout-logs/history'
  const weightPath = '/api/body-weight-logs'
  const nutritionPath = '/api/nutrition-logs'
  const summaryPaths = [workoutsPath, weightPath, nutritionPath]
  const reads = {}
  const delayedWeights = []
  let finishWorkouts
  let holdWeights = false
  let expireWorkouts = false
  let rejectWrites = false
  const json = (data, status = 200) => new Response(JSON.stringify(data), {
    status, headers: { 'Content-Type': 'application/json' },
  })
  const check = (condition, message) => { if (!condition) throw new Error(message) }

  window.confirm = () => true
  window.fetch = async (url, options) => {
    check(options.credentials === 'include', 'Session cookies missing from request')
    const path = new URL(url, window.location.href).pathname
    const method = options.method ?? 'GET'
    if (method === 'GET') {
      const times = reads[path] = (reads[path] ?? 0) + 1
      if (path === '/api/auth/me') return json({ id: 7, username: 'student' })
      if (path === '/api/auth/csrf') return json({ headerName: 'X-CSRF-TOKEN', token: 'test-token' })
      if (path === '/api/exercises') return json([exercise, otherExercise])
      if (path === historyPath) {
      return json(workouts.map((w) => ({
        ...w,
        sets: history
          .filter((h) => h.id === w.id)
          .map((h) => ({ id: h.exerciseSetId, setNumber: h.setNumber, weight: h.weight, reps: h.reps })),
      })))
    }
      if (path === workoutsPath) {
        if (expireWorkouts) return json({}, 401)
        if (empty && times === 1) {
          return new Promise(resolve => { finishWorkouts = () => resolve(json({}, 503)) })
        }
        return json(workouts)
      }
      if (path === weightPath) {
        if (holdWeights) {
          const snapshot = [...bodyWeights]
          return new Promise(resolve => {
            delayedWeights.push({ signal: options.signal, finish: () => resolve(json(snapshot)) })
          })
        }
        return json(bodyWeights)
      }
      if (path === nutritionPath) return empty && times === 1 ? json({}, 503) : json(nutrition)
    }
    check(options.headers.get('X-CSRF-TOKEN') === 'test-token', 'Mutations need the CSRF token')
    if (rejectWrites) return json({ message: 'Test save rejected' }, 400)
    if (path === workoutsPath && method === 'POST') {
      const { exerciseId, workoutDate, weight, reps } = JSON.parse(options.body)
      const workout = { id: 20 + workouts.length, exercise: exerciseId === 1 ? exercise : otherExercise, workoutDate }
      workouts.push(workout)
      logSet(workout, weight, reps, 1)
      return json(workout, 201)
    }
    if (path === weightPath && method === 'POST') {
      const log = { id: 200 + bodyWeights.length, ...JSON.parse(options.body) }
      bodyWeights.push(log)
      return json(log, 201)
    }
    if (path === nutritionPath && method === 'POST') {
      const log = { id: 300 + nutrition.length, ...JSON.parse(options.body) }
      nutrition.push(log)
      return json(log)
    }
    if (method === 'DELETE' && path.startsWith('/api/exercise-sets/')) {
      const setId = Number(path.split('/').at(-1))
      history.splice(history.findIndex(row => row.exerciseSetId === setId), 1)
      return new Response(null, { status: 204 })
    }
    throw new Error('Unexpected mocked request ' + method + ' ' + path)
  }

  const find = selector => document.querySelector(selector)
  const all = selector => [...document.querySelectorAll(selector)]
  const text = selector => find(selector)?.textContent ?? ''
  const nav = async (sectionId, readySelector) => {
    find(`.app-nav a[data-section="${sectionId}"]`).click()
    await waitFor(() => find(readySelector), `${sectionId} section`)
  }
  const cards = () => all('.dashboard-card')
  const card = index => cards()[index]?.textContent ?? ''
  const countText = () => text('.dashboard-card .dashboard-value')
  const historyRows = () => all('.workout-history-item')
  const counts = () => summaryPaths.map(path => reads[path] ?? 0)
  const sameCounts = (previous, delta, action) => {
    const expected = previous.map((value, index) => value + delta[index])
    check(String(counts()) === String(expected), action + ' triggered unexpected summary reads: ' + counts())
  }
  const waitFor = async (predicate, description) => {
    for (let attempt = 0; attempt < 150; attempt++) {
      if (predicate()) return
      await new Promise(resolve => setTimeout(resolve, 20))
    }
    throw new Error('Timed out waiting for ' + description)
  }
  const submit = (form, values) => {
    for (const [selector, value] of Object.entries(values)) {
      const input = find(selector)
      const prototype = input instanceof HTMLSelectElement ? HTMLSelectElement.prototype : HTMLInputElement.prototype
      Object.getOwnPropertyDescriptor(prototype, 'value').set.call(input, value)
      input.dispatchEvent(new Event('input', { bubbles: true }))
      input.dispatchEvent(new Event('change', { bubbles: true }))
    }
    find(form).requestSubmit()
  }
  const addWorkout = () => submit('.workout-form', {
    '#exercise': '1', '#workoutDate': '2026-11-20', '#weight': '55', '#reps': '7',
  })
  const addWeight = (weight, date) => submit('.body-weight-form', {
    '#body-weight': weight, '#measurement-date': date,
  })
  const addNutrition = () => submit('.nutrition-form', {
    '#calories': '2199.5', '#protein': '130.5', '#carbs': '0', '#fat': '60.4', '#logDate': '2026-11-22',
  })

  await waitFor(() => find('.dashboard-section'), 'authenticated tracker')

  if (empty) {
    await waitFor(() => finishWorkouts && card(0).includes('Loading workouts'), 'workout loading card')
    await waitFor(() => card(1).includes('No weight logged yet') && card(2).includes('Could not load nutrition'),
      'independent weight and nutrition results')
    finishWorkouts()
    await waitFor(() => card(0).includes('Could not load workouts'), 'workout error')
    check(!cards()[0].querySelector('.dashboard-value'), 'Failed request displayed a workout count')
    sameCounts([0, 0, 0], [1, 1, 1], 'initial load')
    cards()[0].querySelector('button').click()
    await waitFor(() => countText() === '0', 'valid empty workout count after retry')
    sameCounts([1, 1, 1], [1, 0, 0], 'workout retry')
    cards()[2].querySelector('button').click()
    await waitFor(() => card(2).includes('No nutrition logged yet'), 'valid empty nutrition state after retry')
    sameCounts([2, 1, 1], [0, 0, 1], 'nutrition retry')

    expireWorkouts = true
    await nav('workouts', '#exercise option[value="1"]')
    addWorkout()
    await waitFor(() => find('#login-title') && text('.auth-card').includes('session has expired'), 'expiry from dashboard read')
    check(!find('.dashboard-section'), 'Old dashboard visible after expiry')
    return
  }

  await waitFor(() => countText() === '2', 'two workouts on overview')
  await waitFor(() => card(1).includes('72.35 kg') && card(2).includes('2154.75 kcal'), 'latest dated measurements')
  check(card(1).includes('2026-11-19') && !card(1).includes('92 kg'), 'Legacy weight dates sorted incorrectly')
  check(card(2).includes('123.25 g protein') && card(2).includes('0 g carbs') && card(2).includes('Fat unavailable'),
    'Decimal, zero, or missing nutrients rendered incorrectly')
  check(reads[historyPath] === 1, 'Workout history was fetched more than once')
  sameCounts([0, 0, 0], [1, 1, 1], 'initial load with histories open')

  const desktopTop = cards()[0].getBoundingClientRect().top
  check(cards().every(item => item.getBoundingClientRect().top === desktopTop), 'Desktop cards should share a row')
  find('#root').style.width = '320px'
  check(cards()[1].getBoundingClientRect().top > cards()[0].getBoundingClientRect().top,
    'Cards should stack at a narrow width')
  check(find('.dashboard-grid').scrollWidth <= find('.dashboard-grid').clientWidth, 'Cards overflow at a narrow width')
  find('#root').style.width = ''

  let previous = counts()
  await nav('workouts', '#exercise option[value="1"]')
  await waitFor(() => all('.workout-set-row').length === 5, 'two workouts with five sets')
  addWorkout()
  await waitFor(() => all('.workout-set-row').length === 6, 'new workout and set')
  sameCounts(previous, [1, 0, 0], 'workout creation')
  previous = counts()
  const newSet = all('.workout-set-row').find(row => row.querySelector('.workout-stat-badge strong')?.textContent === '55')
  newSet.querySelectorAll('button')[1].click()
  await waitFor(() => find('.workout-set-dialog'), 'delete set confirmation dialog')
  find('.workout-set-dialog .log-action--danger').click()
  await waitFor(() => all('.workout-set-row').length === 5, 'last set deleted from the new workout')
  check(historyRows().length === 3, 'Deleting the last set removed the empty workout from Workout History')
  check(text('.workout-history-section').includes('No sets recorded yet.'), 'Empty workout state missing')
  sameCounts(previous, [0, 0, 0], 'set deletion')
  await nav('overview', '.dashboard-card .dashboard-value')
  check(countText() === '3', 'Deleting a set changed the workout count')
  sameCounts(previous, [0, 0, 0], 'overview navigation after set deletion')

  previous = counts()
  await nav('body-weight', '.body-weight-form')
  addWeight('73.4', '2026-11-21')
  await waitFor(() => text('.body-weight-history-list').includes('73.4 kg'), 'shared updated weight in history')
  await nav('overview', '.dashboard-card')
  await waitFor(() => card(1).includes('73.4 kg'), 'shared updated weight on dashboard')
  sameCounts(previous, [0, 1, 0], 'body weight creation')
  previous = counts()
  await nav('nutrition', '.nutrition-form')
  addNutrition()
  await waitFor(() => text('.nutrition-history-list').includes('2199.5 kcal'), 'shared updated nutrition in history')
  await nav('overview', '.dashboard-card')
  await waitFor(() => card(2).includes('2199.5 kcal'), 'shared updated nutrition on dashboard')
  sameCounts(previous, [0, 0, 1], 'nutrition creation')

  previous = counts()
  rejectWrites = true
  for (const [sectionId, readySelector, submitForm, errorSelector] of [
    ['workouts', '.workout-form', addWorkout, '.workout-form-card .error-message'],
    ['body-weight', '.body-weight-form', () => addWeight('90', '2026-11-25'), '.body-weight-form-card .error-message'],
    ['nutrition', '.nutrition-form', addNutrition, '.nutrition-form-card .error-message'],
  ]) {
    await nav(sectionId, readySelector)
    submitForm()
    await waitFor(() => find(errorSelector), 'failed save feedback')
  }
  await nav('overview', '.dashboard-card')
  sameCounts(previous, [0, 0, 0], 'rejected saves')
  check(countText() === '3' && card(1).includes('73.4 kg') && card(2).includes('2199.5 kcal'),
    'Rejected save changed a summary')

  rejectWrites = false
  holdWeights = true
  await nav('body-weight', '.body-weight-form')
  addWeight('74.1', '2026-11-24')
  await waitFor(() => delayedWeights.length === 1, 'older weight read in flight')
  addWeight('75.2', '2026-11-25')
  await waitFor(() => delayedWeights.length === 2, 'newer weight read in flight')
  check(delayedWeights[0].signal.aborted, 'Refreshing should cancel the previous read')
  delayedWeights[1].finish()
  await waitFor(() => text('.body-weight-history-list').includes('75.2 kg'), 'latest weight response')
  delayedWeights[0].finish()
  await new Promise(resolve => setTimeout(resolve, 50))
  check(text('.body-weight-history-list').includes('75.2 kg'), 'Older weight response overwrote history')
  await nav('overview', '.dashboard-card')
  check(card(1).includes('75.2 kg'), 'Older weight response overwrote the summary')
  sameCounts(previous, [0, 2, 0], 'overlapping weight saves')
}

test('browser dashboard counts workout records, shares refreshes, and ignores failed or stale updates',
  { skip: !chrome }, () => runBrowserScenario(dashboardScenario, 'updates'))

test('browser dashboard distinguishes loading, empty, and retry states and clears on a private 401',
  { skip: !chrome }, () => runBrowserScenario(dashboardScenario, 'states'))
