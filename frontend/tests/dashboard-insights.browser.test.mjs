import test from 'node:test'
import { chrome, runBrowserScenario } from './support/browser.mjs'

async function insightsScenario(mode) {
  const localDate = (offsetDays = 0) => {
    const date = new Date()
    date.setDate(date.getDate() + offsetDays)
    const yyyy = date.getFullYear()
    const mm = String(date.getMonth() + 1).padStart(2, '0')
    const dd = String(date.getDate()).padStart(2, '0')
    return `${yyyy}-${mm}-${dd}`
  }

  const today = localDate(0)
  const twoDaysAgo = localDate(-2)
  const tenDaysAgo = localDate(-10)
  const check = (condition, message) => { if (!condition) throw new Error(message) }
  const find = (selector) => document.querySelector(selector)
  const all = (selector) => [...document.querySelectorAll(selector)]
  const text = (selector) => find(selector)?.textContent ?? ''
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

  let failFirstReads = mode === 'edge-states'
  let deferRecovery = false
  let resolveWeights
  const reads = {}
  const buttonWithText = (prefix) =>
    all('.daily-nutrition__shortcut').find((button) => button.textContent.trim().startsWith(prefix))

  const bodyWeightsData = mode === 'edge-states'
    ? [{ id: 1, logDate: twoDaysAgo, weight: 74.5 }] // single-point edge state after retry recovery
    : mode === 'consistency'
      ? [
        { id: 'bad', logDate: today, weight: 80.0 },
        { id: 10, logDate: today, weight: 74.1235 },
        { id: null, logDate: twoDaysAgo, weight: 70.0 },
        { id: 0, logDate: twoDaysAgo, weight: 75.1234 },
        { id: true, logDate: tenDaysAgo, weight: 82.0 },
        { id: 0, logDate: tenDaysAgo, weight: 76.2 },
      ]
      : mode === 'dense-scroll'
        ? Array.from({ length: 18 }, (_, index) => ({
          id: index + 1,
          logDate: localDate(index - 17),
          weight: 70 + (index % 5) * 0.4,
        }))
        : [
          { id: 1, logDate: tenDaysAgo, weight: 76.2 },
          { id: 2, logDate: twoDaysAgo, weight: 75.4 },
          { id: 3, logDate: today, weight: 74.8 },
          { id: 4, logDate: '2026-02-31', weight: 99 },
        ]

  const nutritionData = mode === 'edge-states'
    ? [{ id: 13, logDate: twoDaysAgo, calories: 1850, protein: 135, carbs: 0, fat: null }] // today empty, earlier day has Unavailable fat
    : [
      { id: 11, logDate: today, calories: 1200, protein: 85.5, carbs: 110, fat: 35.2 },
      { id: 12, logDate: today, calories: 950.25, protein: 45.25, carbs: 90, fat: 25.3 },
      { id: 13, logDate: twoDaysAgo, calories: 1850, protein: 135, carbs: 0, fat: 52 },
    ]

  const workoutsData = mode === 'edge-states'
    ? []
    : mode === 'consistency'
      ? [
        { id: 1, exercise: { id: 1, name: 'Barbell Back Squat', muscleGroup: 'Legs' }, workoutDate: today },
        { id: '1', exercise: { id: 1, name: 'Barbell Back Squat', muscleGroup: 'Legs' }, workoutDate: today },
        { id: 2, exercise: { id: 2, name: 'Bench Press', muscleGroup: 'Chest' }, workoutDate: tenDaysAgo },
      ]
      : [
        { id: 21, exercise: { id: 1, name: 'Barbell Back Squat', muscleGroup: 'Legs' }, workoutDate: today },
        { id: 22, exercise: { id: 2, name: 'Bench Press', muscleGroup: 'Chest' }, workoutDate: today },
        { id: 23, exercise: { id: 1, name: 'Barbell Back Squat', muscleGroup: 'Legs' }, workoutDate: tenDaysAgo },
      ]

  const historyData = mode === 'edge-states'
    ? []
    : mode === 'consistency'
      ? [
        {
          id: 1, exerciseId: 1, exerciseName: 'Barbell Back Squat', workoutDate: today,
          sets: [{ id: 301, setNumber: 1, weight: 90, reps: 5 }],
        },
        {
          id: '1', exerciseId: 1, exerciseName: 'Barbell Back Squat', workoutDate: today,
          sets: [{ id: 999, setNumber: 2, weight: 95, reps: 5 }],
        },
        {
          id: 2, exerciseId: 2, exerciseName: 'Bench Press', workoutDate: tenDaysAgo,
          sets: [{ id: 302, setNumber: 1, weight: 65, reps: 8 }],
        },
      ]
      : [
        {
          id: 21, exerciseId: 1, exerciseName: 'Barbell Back Squat', workoutDate: today,
          sets: [{ id: 301, setNumber: 1, weight: 90, reps: 5 }, { id: 302, setNumber: 2, weight: 95, reps: 5 }],
        },
        {
          id: 22, exerciseId: 2, exerciseName: 'Bench Press', workoutDate: today,
          sets: [{ id: 303, setNumber: 1, weight: 65, reps: 8 }],
        },
        {
          id: 23, exerciseId: 1, exerciseName: 'Barbell Back Squat', workoutDate: tenDaysAgo,
          sets: [{ id: 304, setNumber: 1, weight: 85, reps: 5 }],
        },
      ]

  window.fetch = async (url, options = {}) => {
    const path = new URL(url, window.location.href).pathname
    const method = options.method ?? 'GET'
    if (method === 'GET') {
      reads[path] = (reads[path] ?? 0) + 1
    }
    if (path === '/api/auth/me') return json({ id: 7, username: 'alice' })
    if (path === '/api/auth/csrf') return json({ headerName: 'X-CSRF-TOKEN', token: 'tok' })
    if (path === '/api/exercises') return json([{ id: 1, name: 'Barbell Back Squat', muscleGroup: 'Legs' }])
    if (path === '/api/body-weight-logs' && method === 'GET') {
      if (failFirstReads && reads[path] === 1) throw new TypeError('Offline')
      if (deferRecovery) return new Promise((resolve) => { resolveWeights = () => resolve(json(bodyWeightsData)) })
      return json(bodyWeightsData)
    }
    if (path === '/api/body-weight-logs' && method === 'POST') {
      const created = { id: 99, ...JSON.parse(options.body) }
      bodyWeightsData.push(created)
      return json(created, 201)
    }
    if (path === '/api/nutrition-logs' && method === 'GET') {
      if (failFirstReads && reads[path] === 1) return json({}, 503)
      return json(nutritionData)
    }
    if (path === '/api/nutrition-logs' && method === 'POST') {
      const created = { id: 88, ...JSON.parse(options.body) }
      nutritionData.push(created)
      return json(created, 201)
    }
    if (path === '/api/workout-logs' && method === 'GET') {
      if (failFirstReads && reads[path] === 1) return json({}, 503)
      return json(workoutsData)
    }
    if (path === '/api/workout-logs' && method === 'POST') {
      const { exerciseId, workoutDate, weight, reps } = JSON.parse(options.body)
      const created = { id: 77, exercise: { id: exerciseId, name: 'Barbell Back Squat', muscleGroup: 'Legs' }, workoutDate }
      workoutsData.push(created)
      historyData.unshift({
        id: 77, exerciseId, exerciseName: 'Barbell Back Squat', workoutDate,
        sets: [{ id: 401, setNumber: 1, weight, reps }],
      })
      return json(created, 201)
    }
    if (path === '/api/workout-logs/history' && method === 'GET') {
      if (failFirstReads && reads[path] === 1) return json({}, 503)
      return json(historyData)
    }
    throw new Error(`Unexpected fetch: ${method} ${path}`)
  }

  const changeInput = (input, value) => {
    const prototype = input instanceof HTMLSelectElement ? HTMLSelectElement.prototype : HTMLInputElement.prototype
    Object.getOwnPropertyDescriptor(prototype, 'value').set.call(input, value)
    input.dispatchEvent(new Event('input', { bubbles: true }))
    input.dispatchEvent(new Event('change', { bubbles: true }))
  }

  if (mode === 'light-theme') {
    await waitFor(() =>
      all('.body-weight-chart__point').length === 3 &&
      text('.daily-nutrition-panel').includes('2150.25 kcal'),
    'loaded light theme dashboard')
    check(window.matchMedia('(prefers-color-scheme: light)').matches === true, 'Expected light color scheme')
    check(document.querySelectorAll('style').length === 0, 'Unexpected inline <style> tag in light mode')
    const rootBg = getComputedStyle(document.body).backgroundColor
    const panelBg = getComputedStyle(find('.body-weight-chart-panel')).backgroundColor
    const headingColor = getComputedStyle(find('#dashboard-title')).color
    const axisFill = getComputedStyle(find('.body-weight-chart__axis')).fill
    check(rootBg === 'rgb(248, 248, 251)', `Expected light root background, got ${rootBg}`)
    check(panelBg === 'rgb(255, 255, 255)', `Expected light surface card, got ${panelBg}`)
    check(headingColor === 'rgb(17, 16, 24)', `Expected dark heading text in light mode, got ${headingColor}`)
    check(axisFill !== panelBg, 'Chart axis label fill had zero contrast in light mode')
    return
  }

  if (mode === 'consistency') {
    await waitFor(() =>
      all('.body-weight-chart__point').length === 3 &&
      all('.workout-insights__item').length === 2,
    'loaded consistency check dashboard')

    // Latest Body Weight KPI and BodyWeightTrendChart agree on mixed IDs and 4-decimal formatting.
    check(all('.dashboard-card')[1].querySelector('.dashboard-value').textContent === '74.124 kg',
      'Latest Body Weight KPI did not match rounded valid-ID winner')
    check(all('.dashboard-card')[1].querySelector('.dashboard-date').textContent.trim() === today,
      'Latest Body Weight KPI date mismatch')
    check(all('.dashboard-pill')[0].textContent.trim() === 'Latest: 74.124 kg',
      'Body Weight Trend Latest pill disagreed with KPI')
    const pointLabels = all('.body-weight-chart__point').map((el) => el.getAttribute('aria-label'))
    check(
      pointLabels[0].endsWith('76.2 kg') &&
      pointLabels[1].endsWith('75.123 kg') &&
      pointLabels[2].endsWith('74.124 kg'),
      `Unexpected chart point weights for mixed same-day IDs: ${JSON.stringify(pointLabels)}`,
    )

    // Total Workouts KPI and Workout Insights agree on deduplicated numeric/string workout IDs.
    check(text('.dashboard-card .dashboard-value') === '2', 'Total Workouts KPI did not deduplicate workout IDs')
    check(text('.dashboard-card .dashboard-date') === '1 logged this week', 'Total Workouts weekly sub-label mismatch')
    const insightStrong = all('.workout-insights__stat dd strong').map((el) => el.textContent.trim())
    const insightSubs = all('.workout-insights__stat .workout-insights__sub').map((el) => el.textContent.trim())
    check(JSON.stringify(insightStrong) === JSON.stringify(['1', '1', '3']),
      `Unexpected deduplicated workout insight totals: ${JSON.stringify(insightStrong)}`)
    check(
      JSON.stringify(insightSubs) === JSON.stringify(['of 2 total logs', '2 unique days total', '2 this week']),
      `Unexpected deduplicated workout insight sub-labels: ${JSON.stringify(insightSubs)}`,
    )
    return
  }

  if (mode === 'dense-scroll') {
    await waitFor(() => find('#root'), 'app root')
    const root = find('#root')
    root.style.width = '320px'
    await waitFor(() => all('.body-weight-chart__point').length === 18, '18 dense body weight points')
    const viewport = find('.body-weight-chart__viewport')
    await waitFor(() => viewport.scrollWidth > viewport.clientWidth && viewport.scrollLeft > 0,
      'dense body weight chart scrolled to newest point at 320px')
    check(root.scrollWidth <= root.clientWidth, 'Dense body weight chart overflowed page root at 320px')
    root.style.width = ''
    return
  }

  if (mode === 'edge-states') {
    await waitFor(() =>
      find('.body-weight-chart-panel .dashboard-retry') &&
      find('.daily-nutrition-panel .dashboard-retry') &&
      find('.workout-insights-panel .dashboard-retry'),
    'retry controls across failed dashboard insight panels')

    failFirstReads = false
    deferRecovery = true
    find('.body-weight-chart-panel .dashboard-retry').click()
    await waitFor(() => text('.body-weight-chart-panel').includes('Loading body weight trend') && resolveWeights,
      'loading state during body weight trend retry')
    resolveWeights()
    await waitFor(() => all('.body-weight-chart__point').length === 1, 'single-point chart after retry')
    check(text('.body-weight-chart__summary') === `1 dated measurement on ${twoDaysAgo}: 74.5 kg.`,
      'Single-point chart summary mismatch')
    check(find('.body-weight-chart__line') === null, 'Single-point chart must not draw a polyline')

    find('.daily-nutrition-panel .dashboard-retry').click()
    await waitFor(() => text('.daily-nutrition-panel').includes(`No nutrition entries logged for ${today}`),
      'empty today nutrition state')
    const latestShortcut = buttonWithText(`Latest (${twoDaysAgo})`)
    check(Boolean(latestShortcut), 'Latest (<date>) shortcut button missing when today is empty')
    latestShortcut.click()
    await waitFor(() => find('.daily-nutrition__date-input').value === twoDaysAgo, 'Latest date applied')
    const macroValues = all('.daily-nutrition__metric dd').map((el) => el.textContent.trim())
    check(
      JSON.stringify(macroValues) === JSON.stringify(['1850 kcal', '135 g', '0 g', 'Unavailable']),
      `Unexpected daily macro values after Latest click: ${JSON.stringify(macroValues)}`,
    )

    find('.workout-insights-panel .dashboard-retry').click()
    find('button[aria-label="Retry recent workout activity"]').click()
    await waitFor(() => text('.workout-insights-panel').includes('No workouts logged yet.'), 'empty workout insights state')
    return
  }

  await waitFor(() =>
    all('.body-weight-chart__point').length === 3 &&
    all('.daily-nutrition__metric dd').length === 4 &&
    all('.workout-insights__item').length === 3,
  'loaded dashboard insights with real multi-entry data')

  // Exact shared-collection count assertions (no duplicate initial reads).
  for (const apiPath of ['/api/workout-logs', '/api/workout-logs/history', '/api/body-weight-logs', '/api/nutrition-logs']) {
    check(reads[apiPath] === 1, `Expected 1 read for ${apiPath}, got ${reads[apiPath]}`)
  }

  // Exact chart subtitle, KPI vs trend latest agreement, accessible summary, and keyboard navigation.
  check(text('.body-weight-chart-panel .dashboard-panel-subtitle') === 'Latest recorded body weight per day (kg)',
    'Unexpected body weight chart subtitle')
  check(all('.dashboard-card')[1].querySelector('.dashboard-value').textContent === '74.8 kg', 'KPI weight mismatch')
  check(all('.dashboard-pill')[0].textContent.trim() === 'Latest: 74.8 kg', 'Trend Latest badge disagreed with KPI')
  check(all('.dashboard-pill')[1].textContent.trim() === '-1.4 kg change', 'Delta badge mismatch')
  check(text('.body-weight-chart__summary').includes(`${tenDaysAgo} (76.2 kg) to ${today} (74.8 kg)`),
    'Body weight accessible summary mismatch')
  check(text('.dashboard-card .dashboard-value') === '3', 'Total Workouts KPI value mismatch')
  check(all('.dashboard-card')[2].querySelector('.dashboard-date').textContent.trim() === `Latest entry · ${today}`,
    'Latest Nutrition KPI card sub-label mismatch')

  const points = () => all('.body-weight-chart__point')
  points()[2].focus()
  points()[2].dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowLeft', bubbles: true }))
  await waitFor(() => document.activeElement === points()[1] && text('.body-weight-chart__detail').includes('75.4 kg'),
    'keyboard ArrowLeft weight chart navigation')

  // Exact Workout Insights value assertions per DOM slot.
  const insightStrong = all('.workout-insights__stat dd strong').map((el) => el.textContent.trim())
  const insightSubs = all('.workout-insights__stat .workout-insights__sub').map((el) => el.textContent.trim())
  check(JSON.stringify(insightStrong) === JSON.stringify(['2', '1', '4']),
    `Unexpected workout insight totals: ${JSON.stringify(insightStrong)}`)
  check(
    JSON.stringify(insightSubs) === JSON.stringify(['of 3 total logs', '2 unique days total', '3 this week']),
    `Unexpected workout insight sub-labels: ${JSON.stringify(insightSubs)}`,
  )

  // Daily Nutrition Summary default today totals + picker switching + Today shortcut (zero refetches).
  const dateInput = find('.daily-nutrition__date-input')
  check(dateInput.value === today, 'Daily nutrition date did not default to local today')
  const todayMacros = all('.daily-nutrition__metric dd').map((el) => el.textContent.trim())
  check(
    JSON.stringify(todayMacros) === JSON.stringify(['2150.25 kcal', '130.75 g', '200 g', '60.5 g']),
    `Unexpected today macro totals: ${JSON.stringify(todayMacros)}`,
  )

  changeInput(dateInput, twoDaysAgo)
  await waitFor(() => all('.daily-nutrition__metric dd')[0]?.textContent.trim() === '1850 kcal', 'switched date macros')
  check(reads['/api/nutrition-logs'] === 1, 'Date selection triggered unexpected nutrition refetch')
  buttonWithText('Today').click()
  await waitFor(() => dateInput.value === today && all('.daily-nutrition__metric dd')[0]?.textContent.trim() === '2150.25 kcal',
    'Today shortcut restored today aggregated totals')

  // Switch date away from today, mutate nutrition, body weight, and workouts, and verify Overview updates without duplicate fetches.
  changeInput(dateInput, tenDaysAgo)
  await waitFor(() => text('.daily-nutrition-panel').includes(`No nutrition entries logged for ${tenDaysAgo}`),
    'empty date state in Daily Nutrition Summary')

  find('.app-nav a[data-section="nutrition"]').click()
  await waitFor(() => find('.nutrition-form'), 'nutrition section')
  changeInput(find('#calories'), '500')
  changeInput(find('#protein'), '30')
  changeInput(find('#carbs'), '40')
  changeInput(find('#fat'), '15')
  changeInput(find('#logDate'), today)
  find('.nutrition-form').requestSubmit()
  await waitFor(() => reads['/api/nutrition-logs'] === 2, 'nutrition refreshed after create')

  find('.app-nav a[data-section="body-weight"]').click()
  await waitFor(() => find('.body-weight-form'), 'body weight section')
  changeInput(find('#body-weight'), '75.8')
  changeInput(find('#measurement-date'), today)
  find('.body-weight-form').requestSubmit()
  await waitFor(() => reads['/api/body-weight-logs'] === 2, 'body weight refreshed after create')

  find('.app-nav a[data-section="workouts"]').click()
  await waitFor(() => find('#exercise option[value="1"]'), 'workouts section')
  changeInput(find('#exercise'), '1')
  changeInput(find('#workoutDate'), today)
  changeInput(find('#weight'), '100')
  changeInput(find('#reps'), '5')
  find('.workout-form').requestSubmit()
  await waitFor(() => reads['/api/workout-logs/history'] === 2 && reads['/api/workout-logs'] === 2,
    'workouts refreshed after create')

  find('.app-nav a[data-section="overview"]').click()
  await waitFor(() => all('.daily-nutrition__metric dd').length === 4, 'returned to overview with reset today date')
  // Returning to Overview intentionally resets selected nutrition date to local today and reflects new entries.
  check(find('.daily-nutrition__date-input').value === today, 'Expected selectedDate to reset to today on Overview remount')
  check(all('.daily-nutrition__metric dd')[0].textContent.trim() === '2650.25 kcal', 'Overview nutrition missed new entry')
  check(all('.dashboard-pill')[0].textContent.trim() === 'Latest: 75.8 kg', 'Overview weight chart missed new entry')
  check(all('.dashboard-card')[1].querySelector('.dashboard-value').textContent === '75.8 kg', 'KPI weight missed new entry')
  check(JSON.stringify(all('.workout-insights__stat dd strong').map((el) => el.textContent.trim())) === JSON.stringify(['3', '1', '5']),
    'Overview workout insights missed new workout entry')

  for (const apiPath of ['/api/workout-logs', '/api/workout-logs/history', '/api/body-weight-logs', '/api/nutrition-logs']) {
    check(reads[apiPath] === 2, `Expected exactly 2 reads (1 initial + 1 mutation) for ${apiPath}, got ${reads[apiPath]}`)
  }

  // Mobile 375px and 320px responsive checks with zero horizontal overflow.
  const root = find('#root')
  for (const width of [375, 320]) {
    root.style.width = `${width}px`
    await new Promise((resolve) => setTimeout(resolve, 30))
    check(root.scrollWidth <= root.clientWidth, `Dashboard root overflowed horizontally at ${width}px`)
    for (const selector of ['.body-weight-chart-panel', '.daily-nutrition-panel', '.workout-insights-panel']) {
      const el = find(selector)
      check(el.scrollWidth <= el.clientWidth, `${selector} overflowed at ${width}px`)
    }
    const nutRect = find('.daily-nutrition-panel').getBoundingClientRect()
    const insRect = find('.workout-insights-panel').getBoundingClientRect()
    check(nutRect.bottom <= insRect.top + 1, `Insights grid did not stack cleanly at ${width}px`)
  }
  root.style.width = ''
}

test('browser dashboard renders weight trend chart, daily nutrition aggregation, workout insights, date switching, mutations, and mobile layout without extra fetches',
  { skip: !chrome }, () => runBrowserScenario(insightsScenario, 'insights'))

test('browser dashboard insights handle loading, error, retry recovery, Latest shortcut, Unavailable macros, and single-point chart',
  { skip: !chrome }, () => runBrowserScenario(insightsScenario, 'edge-states'))

test('browser dense body-weight chart scrolls within viewport without page-level mobile overflow',
  { skip: !chrome }, () => runBrowserScenario(insightsScenario, 'dense-scroll'))

test('browser dashboard renders readable semantic light-theme colors with zero inline styles',
  { skip: !chrome }, () => runBrowserScenario(insightsScenario, 'light-theme', { colorScheme: 'light' }))

test('browser KPI cards and insight panels agree on mixed same-day IDs, 4-decimal weights, and duplicate workout IDs',
  { skip: !chrome }, () => runBrowserScenario(insightsScenario, 'consistency'))
