import test from 'node:test'
import { chrome, runBrowserScenario } from './support/browser.mjs'

async function nutritionSectionInsightsScenario(mode) {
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
  const fiveDaysAgo = localDate(-5)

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
  const change = (input, value) => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(input, String(value))
    input.dispatchEvent(new Event('input', { bubbles: true }))
    input.dispatchEvent(new Event('change', { bubbles: true }))
  }
  const nav = async (sectionId, readySelector) => {
    find(`.app-nav a[data-section="${sectionId}"]`).click()
    await waitFor(() => find(readySelector), `${sectionId} section`)
  }
  const button = (context, label) =>
    [...context.querySelectorAll('button')].find((item) => item.textContent.trim() === label)

  const runtimeErrors = []
  console.error = (...args) => runtimeErrors.push(args.map(String).join(' '))
  window.addEventListener('error', (event) => runtimeErrors.push(event.message || 'window-error'))
  window.addEventListener('unhandledrejection', (event) => runtimeErrors.push(String(event.reason)))

  let nutritionRecords = mode === 'duplicate-ids'
    ? [
      { id: 10, logDate: today, calories: 600, protein: 40, carbs: 50, fat: 20 },
      { id: '10', logDate: today, calories: 600, protein: 40, carbs: 50, fat: 20 },
      { id: 20, logDate: twoDaysAgo, calories: 800, protein: 60, carbs: 80, fat: 25 },
      { id: '20', logDate: twoDaysAgo, calories: 800, protein: 60, carbs: 80, fat: 25 },
      { id: 21, logDate: twoDaysAgo, calories: 400, protein: 30, carbs: 40, fat: 10 },
    ]
    : [
      { id: 1, logDate: today, calories: 1200.1, protein: 80.25, carbs: 0, fat: 30.4 },
      { id: 2, logDate: today, calories: 950.2, protein: 40.5, carbs: 0, fat: 15.1 },
      { id: 3, logDate: twoDaysAgo, calories: 1850, protein: 0, carbs: 210, fat: null },
      { id: 4, logDate: fiveDaysAgo, calories: 2000, protein: 140, carbs: 200, fat: 60 },
      { id: 5, logDate: '2026-02-30', measurementDate: today, calories: 500, protein: 30, carbs: 40, fat: 10 },
      { id: 6, logDate: null, calories: 350, protein: 20, carbs: 35, fat: 12 },
    ]

  let failFirstNutritionGet = mode === 'retry'
  let deferNextNutritionGet = false
  let resolveDeferredNutrition = null
  const reads = {}
  let nextId = 100

  window.fetch = async (url, options = {}) => {
    const path = new URL(url, window.location.href).pathname
    const method = options.method ?? 'GET'
    if (method === 'GET') {
      reads[path] = (reads[path] ?? 0) + 1
    }
    if (path === '/api/auth/me') return json({ id: 7, username: 'alice' })
    if (path === '/api/auth/csrf') return json({ headerName: 'X-CSRF-TOKEN', token: 'tok' })
    if (['/api/exercises', '/api/workout-logs', '/api/workout-logs/history', '/api/body-weight-logs'].includes(path)) {
      return json([])
    }
    if (path === '/api/nutrition-logs' && method === 'GET') {
      if (failFirstNutritionGet) {
        failFirstNutritionGet = false
        return json({}, 503)
      }
      if (deferNextNutritionGet) {
        deferNextNutritionGet = false
        return new Promise((resolve) => {
          resolveDeferredNutrition = () => resolve(json(nutritionRecords))
        })
      }
      return json(nutritionRecords)
    }
    if (path === '/api/nutrition-logs' && method === 'POST') {
      const created = { id: ++nextId, ...JSON.parse(options.body) }
      nutritionRecords.push(created)
      return json(created, 201)
    }
    if (path.startsWith('/api/nutrition-logs/') && method === 'PUT') {
      const id = Number(path.split('/').at(-1))
      const payload = JSON.parse(options.body)
      nutritionRecords = nutritionRecords.map((item) => (item.id === id ? { id, ...payload } : item))
      return json({ id, ...payload })
    }
    if (path.startsWith('/api/nutrition-logs/') && method === 'DELETE') {
      const id = Number(path.split('/').at(-1))
      nutritionRecords = nutritionRecords.filter((item) => item.id !== id)
      return new Response(null, { status: 204 })
    }
    throw new Error(`Unexpected request ${method} ${path}`)
  }

  await waitFor(() => find('.dashboard-section'), 'initial overview render')

  if (mode === 'retry') {
    await nav('nutrition', '.nutrition-history-section .retry-button')
    check(!find('.daily-nutrition-panel'), 'DailyNutritionSummary should not render duplicate error state on #nutrition')
    check(all('.app-shell-main [role="alert"]').length === 1, 'Expected exactly one alert region on nutrition load error')
    check(all('.app-shell-main .retry-button').length === 1, 'Expected single Retry button owned by NutritionHistory')

    deferNextNutritionGet = true
    find('.nutrition-history-section .retry-button').click()
    await waitFor(
      () => resolveDeferredNutrition && find('.nutrition-history-section').getAttribute('aria-busy') === 'true',
      'pending nutrition retry',
    )
    check(all('.app-shell-main [role="status"]').length === 1, 'Expected exactly one loading status region on retry')
    check(!find('.daily-nutrition-panel'), 'DailyNutritionSummary should stay hidden while loading')

    resolveDeferredNutrition()
    await waitFor(
      () => find('.daily-nutrition-panel') && all('.nutrition-date-group').length === 4,
      'recovered summary and grouped nutrition history',
    )
    check(reads['/api/nutrition-logs'] === 2, `Expected 2 total nutrition reads after retry, got ${reads['/api/nutrition-logs']}`)
    check(runtimeErrors.length === 0, `Unexpected runtime errors: ${runtimeErrors.join('; ')}`)
    return
  }

  await nav('nutrition', '.nutrition-date-group')
  const expectedGroupCount = mode === 'duplicate-ids' ? 2 : 4
  await waitFor(
    () => find('.daily-nutrition-panel') && all('.nutrition-date-group').length === expectedGroupCount,
    'grouped nutrition section and shared summary panel',
  )

  if (mode === 'duplicate-ids') {
    const dupGroups = all('.nutrition-date-group')
    const todayDupCards = [...dupGroups[0].querySelectorAll('.nutrition-history-item')]
    check(todayDupCards.length === 2, 'Expected both duplicate-ID records rendered on today')
    check(
      todayDupCards.every((card) => button(card, 'Edit') && button(card, 'Delete')),
      'Duplicate-ID records must preserve Edit and Delete actions',
    )
    check(
      dupGroups[0].querySelector('.nutrition-date-group__count')?.textContent.trim() ===
        '2 entries · Daily total uses 1 unique entry',
      'Expected singular unique-entry clarification for today group',
    )
    check(
      dupGroups[1].querySelector('.nutrition-date-group__count')?.textContent.trim() ===
        '3 entries · Daily total uses 2 unique entries',
      'Expected plural unique-entry clarification for earlier date group',
    )
    const todayTotalsRegion = dupGroups[0].querySelector('.nutrition-date-group__totals')
    check(
      todayTotalsRegion?.getAttribute('role') === 'group' &&
        todayTotalsRegion?.getAttribute('aria-label') === `Daily nutrition totals for ${today}`,
      'Totals container must expose role="group" and descriptive aria-label',
    )
    const todayDupTotals = [...dupGroups[0].querySelectorAll('.nutrition-date-group__total-item dd')]
      .map((el) => el.textContent.trim())
    check(
      JSON.stringify(todayDupTotals) === JSON.stringify(['600 kcal', '40 g', '50 g', '20 g']),
      `Expected deduplicated today totals, got ${JSON.stringify(todayDupTotals)}`,
    )
    check(
      all('.daily-nutrition__metric dd')[0]?.textContent.trim() === '600 kcal',
      'DailyNutritionSummary should also use deduplicated aggregation',
    )
    check(reads['/api/nutrition-logs'] === 1, `Expected 1 nutrition read, got ${reads['/api/nutrition-logs']}`)
    check(runtimeErrors.length === 0, `Unexpected runtime errors: ${runtimeErrors.join('; ')}`)
    return
  }

  if (mode === 'theme-light' || mode === 'theme-dark') {
    const scheme = mode === 'theme-light' ? 'light' : 'dark'
    check(window.matchMedia(`(prefers-color-scheme: ${scheme})`).matches === true, `Expected ${scheme} theme`)

    for (const selector of [
      '.daily-nutrition-panel',
      '.nutrition-date-group',
      '.nutrition-date-group__badge',
      '.nutrition-date-group__totals',
      '.nutrition-history-item',
    ]) {
      const el = find(selector)
      check(el, `Missing styled element ${selector}`)
      const styles = getComputedStyle(el)
      check(styles.color !== styles.backgroundColor, `${selector} lacked text contrast in ${scheme}`)
    }
    check(runtimeErrors.length === 0, `Unexpected runtime errors: ${runtimeErrors.join('; ')}`)
    return
  }

  // Verify heading hierarchy and descending group order ending with Date unavailable.
  check(find('.daily-nutrition-panel h2')?.textContent.trim() === 'Daily Nutrition Summary',
    'Expected h2 heading on shared DailyNutritionSummary in #nutrition')
  check(find('.nutrition-history-section > h2')?.textContent.trim() === 'Nutrition History',
    'Expected h2 heading on NutritionHistory')
  const groupHeadings = all('.nutrition-date-group__heading').map((el) => el.textContent.trim())
  check(
    JSON.stringify(groupHeadings) === JSON.stringify([today, twoDaysAgo, fiveDaysAgo, 'Date unavailable']),
    `Unexpected group heading order: ${JSON.stringify(groupHeadings)}`,
  )
  check(all('.nutrition-date-group__heading').every((el) => el.tagName === 'H3'),
    'Date group headings must be semantic h3 elements')

  // Today badge, entry counts, incomplete notice, zero values vs Unavailable, and omitted totals for undated records.
  const groups = all('.nutrition-date-group')
  check(all('.nutrition-date-group__badge').length === 1, 'Expected Today badge on today group only')
  check(groups[0].querySelector('.nutrition-date-group__badge')?.textContent.trim() === 'Today',
    'Today badge text mismatch')
  check(groups[0].querySelector('.nutrition-date-group__count')?.textContent.trim() === '2 entries',
    'Today entry count mismatch')

  const todayTotalsRegion = groups[0].querySelector('.nutrition-date-group__totals')
  check(
    todayTotalsRegion?.getAttribute('role') === 'group' &&
      todayTotalsRegion?.getAttribute('aria-label') === `Daily nutrition totals for ${today}`,
    'Expected role="group" and accessible label on Today totals container',
  )

  const todayGroupTotals = [...groups[0].querySelectorAll('.nutrition-date-group__total-item dd')].map((el) => el.textContent.trim())
  check(
    JSON.stringify(todayGroupTotals) === JSON.stringify(['2150.3 kcal', '120.75 g', '0 g', '45.5 g']),
    `Today totals mismatch: ${JSON.stringify(todayGroupTotals)}`,
  )

  check(
    groups[1].querySelector('.nutrition-date-group__count')?.textContent.includes('1 entry (1 missing some nutrient values)'),
    'Two-days-ago entry count / incomplete notice mismatch',
  )
  const twoDaysAgoTotals = [...groups[1].querySelectorAll('.nutrition-date-group__total-item dd')].map((el) => el.textContent.trim())
  check(
    JSON.stringify(twoDaysAgoTotals) === JSON.stringify(['1850 kcal', '0 g', '210 g', 'Unavailable']),
    `Zero vs Unavailable totals mismatch: ${JSON.stringify(twoDaysAgoTotals)}`,
  )

  check(!groups[3].querySelector('.nutrition-date-group__totals'), 'Date unavailable group should not render daily totals')
  check(groups[3].querySelectorAll('.nutrition-history-item').length === 2,
    'Expected malformed logDate and null logDate records preserved in Date unavailable group')

  // Shared DailyNutritionSummary defaults to today, matches today's group, and switches dates with 0 extra API calls.
  const dateInput = find('.daily-nutrition__date-input')
  check(dateInput && dateInput.value === today, 'Expected DailyNutritionSummary to default to local today')
  check(all('.daily-nutrition__metric dd').map((el) => el.textContent.trim()).join('|') === todayGroupTotals.join('|'),
    'DailyNutritionSummary totals did not match Today group totals')

  const readsBeforeDateSwitch = reads['/api/nutrition-logs']
  check(readsBeforeDateSwitch === 1, `Expected 1 nutrition read so far, got ${readsBeforeDateSwitch}`)

  change(dateInput, twoDaysAgo)
  await waitFor(() => all('.daily-nutrition__metric dd')[0]?.textContent.trim() === '1850 kcal',
    'DailyNutritionSummary switched to twoDaysAgo')
  check(all('.daily-nutrition__metric dd')[1]?.textContent.trim() === '0 g', 'Zero protein lost on date switch')
  check(all('.daily-nutrition__metric dd')[3]?.textContent.trim() === 'Unavailable', 'Unavailable fat lost on date switch')

  const todayShortcut = [...all('.daily-nutrition__shortcut')].find((btn) => btn.textContent.trim() === 'Today')
  check(todayShortcut, 'Expected Today shortcut when viewing earlier date')
  todayShortcut.focus()
  check(document.activeElement === todayShortcut, 'Today shortcut should be keyboard focusable')
  todayShortcut.click()
  await waitFor(() => dateInput.value === today && all('.daily-nutrition__metric dd')[0]?.textContent.trim() === '2150.3 kcal',
    'Today shortcut restored today totals')

  change(dateInput, localDate(-12))
  await waitFor(() => text('.daily-nutrition-panel').includes(`No nutrition entries logged for ${localDate(-12)}`),
    'empty date state')
  const latestShortcut = [...all('.daily-nutrition__shortcut')].find((btn) => btn.textContent.trim().startsWith('Latest ('))
  check(latestShortcut && latestShortcut.textContent.includes(today), 'Expected Latest shortcut targeting today')
  latestShortcut.click()
  await waitFor(() => dateInput.value === today && all('.daily-nutrition__metric dd')[0]?.textContent.trim() === '2150.3 kcal',
    'Latest shortcut restored latest logged date')
  check(reads['/api/nutrition-logs'] === readsBeforeDateSwitch, 'Date switching caused extra nutrition API fetch')

  // Edit an entry in the Today group -> updates both Today group total and DailyNutritionSummary.
  const todayCards = [...groups[0].querySelectorAll('.nutrition-history-item')]
  button(todayCards[0], 'Edit').click()
  await waitFor(() => find('.nutrition-entry-dialog[open]'), 'nutrition edit dialog inside grouped history')
  change(find('.nutrition-entry-dialog [name="calories"]'), '1000.2')
  find('.nutrition-entry-dialog form').requestSubmit()
  await waitFor(
    () => !find('.nutrition-entry-dialog[open]') && text('.daily-nutrition-panel').includes('2200.3 kcal'),
    'summary and group updated after edit',
  )
  const updatedGroupCals = all('.nutrition-date-group')[0]
    .querySelector('.nutrition-date-group__total-item dd')?.textContent.trim()
  check(updatedGroupCals === '2200.3 kcal', `Expected updated group calories '2200.3 kcal', got '${updatedGroupCals}'`)

  // Delete an entry from a multi-entry group and the single entry from fiveDaysAgo -> group disappears when empty.
  const latestTodayCards = [...all('.nutrition-date-group')[0].querySelectorAll('.nutrition-history-item')]
  button(latestTodayCards[1], 'Delete').click()
  await waitFor(() => find('.nutrition-entry-dialog[open] .log-action--danger'), 'delete dialog for today entry')
  find('.nutrition-entry-dialog .log-action--danger').click()
  await waitFor(
    () => !find('.nutrition-entry-dialog[open]') && all('.nutrition-date-group')[0]?.querySelector('.nutrition-date-group__count')?.textContent.trim() === '1 entry',
    'today group count decremented after delete',
  )
  check(all('.daily-nutrition__metric dd')[0]?.textContent.trim() === '1000.2 kcal',
    'DailyNutritionSummary did not update after delete')

  const fiveDaysAgoGroup = all('.nutrition-date-group').find((group) => group.textContent.includes(fiveDaysAgo))
  button(fiveDaysAgoGroup.querySelector('.nutrition-history-item'), 'Delete').click()
  await waitFor(() => find('.nutrition-entry-dialog[open] .log-action--danger'), 'delete dialog for fiveDaysAgo entry')
  find('.nutrition-entry-dialog .log-action--danger').click()
  await waitFor(
    () => !find('.nutrition-entry-dialog[open]') && !all('.nutrition-date-group').some((g) => g.textContent.includes(fiveDaysAgo)),
    'fiveDaysAgo group removed after last entry deleted',
  )

  // Create a new entry on today via NutritionForm -> updates grouped history & summary.
  change(find('#calories'), '500')
  change(find('#protein'), '35')
  change(find('#carbs'), '25')
  change(find('#fat'), '10')
  change(find('#logDate'), today)
  find('.nutrition-form').requestSubmit()
  await waitFor(
    () => text('.daily-nutrition-panel').includes('1500.2 kcal') &&
      all('.nutrition-date-group')[0]?.querySelector('.nutrition-date-group__count')?.textContent.trim() === '2 entries',
    'new meal reflected in grouped history and DailyNutritionSummary',
  )

  // Responsive check across desktop (1100px) and mobile (375px, 320px) with zero horizontal overflow.
  const root = find('#root')
  for (const width of [null, 375, 320]) {
    root.style.width = width ? `${width}px` : ''
    await new Promise((resolve) => setTimeout(resolve, 30))
    const label = width ? `${width}px` : 'desktop'
    check(root.scrollWidth <= root.clientWidth, `Nutrition root overflowed horizontally at ${label}`)
    for (const selector of ['.daily-nutrition-panel', '.nutrition-history-section', '.nutrition-date-group']) {
      for (const el of all(selector)) {
        check(el.scrollWidth <= el.clientWidth, `${selector} overflowed horizontally at ${label}`)
      }
    }
  }
  root.style.width = ''

  // Navigating to Overview and back preserves shared data without duplicate reads.
  const readsBeforeNav = reads['/api/nutrition-logs']
  await nav('overview', '.daily-nutrition-panel')
  check(text('.daily-nutrition-panel').includes('1500.2 kcal'), 'Overview summary missed Nutrition section mutations')
  await nav('nutrition', '.nutrition-date-group')
  check(reads['/api/nutrition-logs'] === readsBeforeNav, 'Section navigation triggered extra nutrition fetch')
  check(runtimeErrors.length === 0, `Unexpected runtime/console errors: ${runtimeErrors.join('; ')}`)
}

test('browser Nutrition section groups meals by date, shows totals & Today badge, preserves CRUD, and stays overflow-free',
  { skip: !chrome }, () => runBrowserScenario(nutritionSectionInsightsScenario, 'insights'))

test('browser Nutrition section distinguishes duplicate-ID card count from deduplicated daily totals and exposes accessible group role',
  { skip: !chrome }, () => runBrowserScenario(nutritionSectionInsightsScenario, 'duplicate-ids'))

test('browser Nutrition section Retry recovery keeps single alert/status live region and zero duplicate fetches',
  { skip: !chrome }, () => runBrowserScenario(nutritionSectionInsightsScenario, 'retry'))

test('browser Nutrition section grouped UI resolves semantic tokens in light mode',
  { skip: !chrome }, () => runBrowserScenario(nutritionSectionInsightsScenario, 'theme-light', { colorScheme: 'light' }))

test('browser Nutrition section grouped UI resolves semantic tokens in dark mode',
  { skip: !chrome }, () => runBrowserScenario(nutritionSectionInsightsScenario, 'theme-dark', { colorScheme: 'dark' }))
