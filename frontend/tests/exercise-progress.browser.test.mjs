import test from 'node:test'
import { chrome, runBrowserScenario } from './support/browser.mjs'

function browserScenario() {
  const exercises = [
    { id: 1, name: 'Bench Press', muscleGroup: 'Chest' },
    { id: 2, name: 'Squat', muscleGroup: 'Legs' },
    { id: 3, name: 'Row', muscleGroup: 'Back' },
    { id: 4, name: 'Deadlift', muscleGroup: 'Back' },
  ]
  const localDate = offset => {
    const date = new Date()
    date.setDate(date.getDate() + offset)
    return [date.getFullYear(), date.getMonth() + 1, date.getDate()]
      .map(number => String(number).padStart(2, '0')).join('-')
  }
  const row = (id, exercise, offset, weight, reps) => ({
    id, exercise: exercises[exercise - 1], exerciseSetId: id,
    workoutDate: localDate(offset), weight, reps, setNumber: 1,
  })
  let sets = [
    row(1, 1, 0, 23.5, 8), row(2, 1, 0, 20, 10), row(3, 1, -1, 18, 9),
    row(4, 1, -45, 15, 12), row(5, 2, 0, 61, 5),
    ...Array.from({ length: 24 }, (_, i) => row(10 + i, 3, -i * 28, 40 + i, 8)),
  ]
  const workouts = sets.map(({ id, exercise, workoutDate }) => ({ id, exercise, workoutDate }))
  const progressRequests = []
  let deferred
  let nextId = 100
  const json = data => new Response(JSON.stringify(data), { headers: { 'Content-Type': 'application/json' } })
  const check = (condition, description) => { if (!condition) throw new Error(description) }

  window.confirm = () => true
  window.fetch = async (url, options) => {
    const endpoint = new URL(url, window.location.href).pathname
    const method = options.method ?? 'GET'
    check(options.credentials === 'include', 'API calls should carry session cookies')
    if (endpoint === '/api/auth/me') return json({ id: 7, username: 'student' })
    if (endpoint === '/api/auth/csrf') return json({ headerName: 'X-CSRF-TOKEN', token: 'test-token' })
    if (endpoint === '/api/exercises') return json(exercises)
    if (endpoint === '/api/workout-logs' && method === 'GET') return json(workouts)
    if (endpoint === '/api/workout-logs/history') {
      return json(workouts.map(w => ({
        ...w,
        sets: sets
          .filter(s => s.id === w.id || s.workoutLogId === w.id)
          .map(s => ({ id: s.exerciseSetId, setNumber: s.setNumber, weight: s.weight, reps: s.reps })),
      })))
    }
    if (endpoint === '/api/body-weight-logs' || endpoint === '/api/nutrition-logs') return json([])
    const progress = /^\/api\/exercises\/(\d+)\/progress$/.exec(endpoint)
    if (progress) {
      const exercise = Number(progress[1])
      progressRequests.push({ exercise, signal: options.signal })
      const points = sets.filter(set => set.exercise.id === exercise)
        .map(set => ({ date: set.workoutDate, weight: set.weight, reps: set.reps }))
      if (deferred?.exercise === exercise && !deferred.finish) {
        // Deliberately resolve even if the request was aborted to exercise the stale-result guard.
        return new Promise(resolve => { deferred.finish = () => resolve(json(points)) })
      }
      return json(points)
    }
    check(options.headers.get('X-CSRF-TOKEN') === 'test-token', 'Mutations should retain CSRF protection')
    if (endpoint === '/api/workout-logs' && method === 'POST') {
      const { exerciseId, workoutDate, weight, reps } = JSON.parse(options.body)
      const set = { ...row(nextId++, exerciseId, 0, weight, reps), workoutDate }
      sets.push(set)
      workouts.push({ id: set.id, exercise: set.exercise, workoutDate })
      return json(set)
    }
    if (endpoint === '/api/exercise-sets' && method === 'POST') {
      const { workoutLogId, weight, reps } = JSON.parse(options.body)
      const workout = workouts.find(w => w.id === workoutLogId)
      const setNumber = sets.filter(s => (s.workoutLogId ?? s.id) === workoutLogId).length + 1
      const id = nextId++
      const created = { id, workoutLogId, exercise: workout.exercise, exerciseSetId: id, workoutDate: workout.workoutDate, weight, reps, setNumber }
      sets.push(created)
      return json({ id, setNumber, weight, reps })
    }
    const setId = Number(endpoint.split('/').at(-1))
    if (endpoint.startsWith('/api/exercise-sets/') && method === 'PUT') {
      const set = sets.find(item => item.exerciseSetId === setId)
      Object.assign(set, JSON.parse(options.body))
      return json(set)
    }
    if (endpoint.startsWith('/api/exercise-sets/') && method === 'DELETE') {
      sets = sets.filter(set => set.exerciseSetId !== setId)
      return new Response(null, { status: 204 })
    }
    throw new Error('Unexpected mocked request ' + method + ' ' + endpoint)
  }

  const find = selector => document.querySelector(selector)
  const all = selector => [...document.querySelectorAll(selector)]
  const chart = () => find('.exercise-progress')
  const points = () => all('.exercise-progress__point')
  const detail = () => find('.exercise-progress__detail')?.textContent ?? ''
  const labels = () => points().map(point => point.getAttribute('aria-label'))
  const range = name => all('.exercise-progress__ranges button').find(button => button.textContent === name)
  const exercise = name => all('.exercise-item').find(item => item.querySelector('.exercise-name').textContent === name)
  const openProgress = name => exercise(name).querySelector('button').click()
  const waitFor = async (predicate, description) => {
    for (let attempt = 0; attempt < 150; attempt++) {
      if (predicate()) return
      await new Promise(resolve => setTimeout(resolve, 20))
    }
    throw new Error('Timed out waiting for ' + description)
  }
  const waitForWeight = weight => waitFor(() => labels().some(label => label.includes(', ' + weight + ' kg,')),
    weight + ' kg point')
  const historyRow = weight => all('.workout-set-row').find(item =>
    item.querySelector('.workout-stat-badge strong')?.textContent === String(weight))
  const workoutCardByWeight = weight => all('.workout-history-item').find(card =>
    [...card.querySelectorAll('.workout-stat-badge strong')].some(el => el.textContent === String(weight)))
  const change = (input, value) => {
    const prototype = input instanceof HTMLSelectElement ? HTMLSelectElement.prototype : HTMLInputElement.prototype
    Object.getOwnPropertyDescriptor(prototype, 'value').set.call(input, value)
    input.dispatchEvent(new Event('input', { bubbles: true }))
    input.dispatchEvent(new Event('change', { bubbles: true }))
  }
  const nav = async (sectionId, readySelector) => {
    await waitFor(() => find(`.app-nav a[data-section="${sectionId}"]`), `${sectionId} nav link`)
    find(`.app-nav a[data-section="${sectionId}"]`).click()
    await waitFor(() => find(readySelector), `${sectionId} section`)
  }
  const create = async (exerciseId, weight) => {
    await nav('workouts', '#exercise option[value="1"]')
    change(find('#exercise'), String(exerciseId))
    change(find('#workoutDate'), localDate(0))
    change(find('#weight'), String(weight))
    change(find('#reps'), '7')
    find('.workout-form').requestSubmit()
    await waitFor(() => historyRow(weight), 'new workout in history')
  }

  async function run() {
    await nav('progress', '.exercise-item')
    await waitFor(() => exercise('Bench Press'), 'exercise catalog')
    const root = find('#root')
    root.style.width = '320px'
    openProgress('Bench Press')
    await waitForWeight(23.5)
    check(points().length === 3, 'Same-day sets should render one marker')
    check(range('All Time').getAttribute('aria-pressed') === 'true', 'Default range should show all history')

    const newest = points().at(-1)
    newest.dispatchEvent(new PointerEvent('pointerover', { bubbles: true, pointerType: 'mouse' }))
    await waitFor(() => detail().includes('23.5 kg') && detail().includes('8 reps'), 'mouse point details')
    check(find('.exercise-progress__detail time').dateTime === localDate(0), 'Detail should retain the workout date')
    newest.dispatchEvent(new PointerEvent('pointerout', { bubbles: true, pointerType: 'mouse' }))
    newest.focus()
    newest.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft', bubbles: true }))
    await waitFor(() => document.activeElement === points()[1] && detail().includes('18 kg'), 'keyboard point navigation')
    document.activeElement.blur()
    const first = points()[0]
    first.dispatchEvent(new PointerEvent('pointerdown', { bubbles: true, pointerType: 'touch' }))
    first.click()
    await waitFor(() => first.getAttribute('aria-pressed') === 'true' && detail().includes('15 kg'), 'pinned touch point')
    const detailBox = find('.exercise-progress__detail')
    check(detailBox.scrollWidth <= detailBox.clientWidth, 'Point details should fit on a narrow chart')

    range('7 Days').click()
    await waitFor(() => points().length === 2, 'filtered points')
    check(progressRequests.length === 1, 'Range changes should use the data already fetched')
    openProgress('Squat')
    await waitForWeight(61)
    check(range('7 Days').getAttribute('aria-pressed') === 'true', 'Range should carry across exercises')
    check(!labels().join(' ').includes('23.5 kg'), 'Previous exercise points should disappear')

    range('All Time').click()
    openProgress('Row')
    await waitFor(() => points().length === 24, 'long history')
    const viewport = find('.exercise-progress__viewport')
    await waitFor(() => viewport.scrollLeft > 0, 'latest points in scrollable history')
    check(viewport.scrollWidth > viewport.clientWidth, 'Dense timeline should scroll within the chart')
    check(chart().scrollWidth <= chart().clientWidth, 'Plot must fit inside the card on mobile')
    root.style.width = ''
    await waitFor(() => viewport.scrollWidth === viewport.clientWidth, 'responsive desktop width')

    deferred = { exercise: 1 }
    openProgress('Bench Press')
    await waitFor(() => deferred.finish, 'deferred request')
    const oldRequest = progressRequests.at(-1)
    openProgress('Squat')
    await waitForWeight(61)
    check(oldRequest.signal.aborted, 'Changing the exercise should abort the old request')
    deferred.finish()
    await new Promise(resolve => setTimeout(resolve, 30))
    check(labels().length === 1 && labels()[0].includes('61 kg'), 'A late response should not overwrite the new exercise')

    openProgress('Bench Press')
    await waitForWeight(23.5)
    let count = progressRequests.length
    await create(1, 30)
    await nav('progress', '.exercise-progress')
    await waitForWeight(30)
    check(progressRequests.length === ++count, 'Workout creation should refresh this chart once')

    // Adding a heavier set to an existing workout also refreshes the chart.
    await nav('workouts', '.workout-history-item')
    workoutCardByWeight(30).querySelector('.workout-item-header button').click()
    await waitFor(() => find('.workout-set-dialog input[name="weight"]'), 'add set dialog')
    change(find('.workout-set-dialog input[name="weight"]'), '31.5')
    change(find('.workout-set-dialog input[name="reps"]'), '6')
    find('.workout-set-dialog .log-action--save').click()
    await waitFor(() => historyRow(31.5), 'new set in history')
    await nav('progress', '.exercise-progress')
    await waitForWeight(31.5)
    check(progressRequests.length === ++count, 'Adding a set should refresh this chart once')

    await nav('workouts', '.workout-history-item')
    historyRow(31.5).querySelector('button').click()
    const weightInput = '.workout-set-dialog input[name="weight"]'
    await waitFor(() => find(weightInput), 'workout set edit dialog')
    change(find(weightInput), '33.5')
    find('.workout-set-dialog .log-action--save').click()
    await waitFor(() => historyRow(33.5), 'edited set in history')
    await nav('progress', '.exercise-progress')
    await waitForWeight(33.5)
    check(progressRequests.length === ++count, 'Set editing should refresh this chart once')

    await nav('workouts', '.workout-history-item')
    await waitFor(() => historyRow(33.5), 'edited set in history')
    historyRow(33.5).querySelectorAll('button')[1].click()
    await waitFor(() => find('.workout-set-dialog .log-action--danger'), 'delete set dialog')
    find('.workout-set-dialog .log-action--danger').click()
    await waitFor(() => !historyRow(33.5), 'set removed from history')
    await nav('progress', '.exercise-progress')
    await waitForWeight(30)
    check(progressRequests.length === ++count, 'Set deletion should refresh this chart once')

    await nav('workouts', '.workout-history-item')
    await waitFor(() => historyRow(30), 'remaining set in history')
    historyRow(30).querySelectorAll('button')[1].click()
    await waitFor(() => find('.workout-set-dialog .log-action--danger'), 'delete final set dialog')
    find('.workout-set-dialog .log-action--danger').click()
    await waitFor(() => !historyRow(30), 'final set removed from history')
    await nav('progress', '.exercise-progress')
    await waitForWeight(23.5)
    check(progressRequests.length === ++count, 'Final set deletion should refresh this chart once')

    await create(2, 65)
    check(progressRequests.length === count,
      'Unmounted chart must not send background progress requests while in Workouts')
    await nav('progress', '.exercise-progress')
    await waitForWeight(23.5)
    check(progressRequests.length === ++count,
      'Returning to Progress reloads the selected exercise chart from server')
    check(!labels().join(' ').includes('65 kg'),
      'Unrelated Squat workout must not alter the Bench Press chart')
    openProgress('Squat')
    await waitForWeight(65)
    check(progressRequests.length === ++count,
      'Switching to Squat while Progress is mounted shows the newly logged weight')

    openProgress('Deadlift')
    await waitFor(() => chart().textContent.includes('Log a workout'), 'helpful empty-history state')
    deferred = { exercise: 1 }
    openProgress('Bench Press')
    await waitFor(() => deferred.finish, 'in-flight request before closing')
    const closingRequest = progressRequests.at(-1)
    find('.exercise-progress__header button').click()
    await waitFor(() => !chart() && closingRequest.signal.aborted, 'closed chart cancels its request')
    deferred.finish()
  }

  return run()
}

test('browser chart interactions, exercise switching and mutation refresh', { skip: !chrome }, () => {
  return runBrowserScenario(browserScenario)
})
