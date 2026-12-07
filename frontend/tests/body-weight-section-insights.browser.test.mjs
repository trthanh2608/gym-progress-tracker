import test from 'node:test'
import { chrome, runBrowserScenario } from './support/browser.mjs'

async function bodyWeightSectionInsightsScenario(mode) {
  const localDate = (offsetDays = 0) => {
    const date = new Date()
    date.setDate(date.getDate() + offsetDays)
    const yyyy = date.getFullYear()
    const mm = String(date.getMonth() + 1).padStart(2, '0')
    const dd = String(date.getDate()).padStart(2, '0')
    return `${yyyy}-${mm}-${dd}`
  }

  const today = localDate(0)
  const threeDaysAgo = localDate(-3)
  const sevenDaysAgo = localDate(-7)
  const tenDaysAgo = localDate(-10)
  const unloggedDate = localDate(-20)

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

  let weightRecords = mode === 'edge-states'
    ? []
    : [
      { id: 10, logDate: today, weight: 74.0 },
      { id: 12, logDate: today, weight: 74.6 },
      { id: 8, logDate: threeDaysAgo, weight: 74.2 },
      { id: null, logDate: sevenDaysAgo, weight: 75.0 },
      { id: undefined, logDate: sevenDaysAgo, weight: 75.5 },
      { id: 9, logDate: tenDaysAgo, weight: null },
      { id: 15, logDate: null, weight: 73.0 },
    ]

  let failFirstWeightGet = mode === 'retry'
  let deferNextWeightGet = false
  let resolveDeferredWeight = null
  const reads = {}
  let nextId = 50

  window.fetch = async (url, options = {}) => {
    const path = new URL(url, window.location.href).pathname
    const method = options.method ?? 'GET'
    if (method === 'GET') {
      reads[path] = (reads[path] ?? 0) + 1
    }
    if (path === '/api/auth/me') return json({ id: 7, username: 'alice' })
    if (path === '/api/auth/csrf') return json({ headerName: 'X-CSRF-TOKEN', token: 'tok' })
    if (['/api/exercises', '/api/workout-logs', '/api/workout-logs/history', '/api/nutrition-logs'].includes(path)) {
      return json([])
    }
    if (path === '/api/body-weight-logs' && method === 'GET') {
      if (failFirstWeightGet) {
        failFirstWeightGet = false
        throw new TypeError('Offline')
      }
      if (deferNextWeightGet) {
        deferNextWeightGet = false
        return new Promise((resolve) => {
          resolveDeferredWeight = () => resolve(json(weightRecords))
        })
      }
      return json(weightRecords)
    }
    if (path === '/api/body-weight-logs' && method === 'POST') {
      const created = { id: ++nextId, ...JSON.parse(options.body) }
      weightRecords.push(created)
      return json(created, 201)
    }
    if (path.startsWith('/api/body-weight-logs/') && method === 'PUT') {
      const id = Number(path.split('/').at(-1))
      const payload = JSON.parse(options.body)
      weightRecords = weightRecords.map((item) => (item.id === id ? { id, ...payload } : item))
      return json({ id, ...payload })
    }
    if (path.startsWith('/api/body-weight-logs/') && method === 'DELETE') {
      const id = Number(path.split('/').at(-1))
      weightRecords = weightRecords.filter((item) => item.id !== id)
      return new Response(null, { status: 204 })
    }
    throw new Error(`Unexpected request ${method} ${path}`)
  }

  await waitFor(() => find('.dashboard-section'), 'initial overview render')

  if (mode === 'retry') {
    await nav('body-weight', '.body-weight-history-section .retry-button')
    check(!find('.body-weight-summary'), 'BodyWeightSummary should not render duplicate error state on #body-weight')
    check(all('.app-shell-main [role="alert"]').length === 1, 'Expected exactly one alert region on load error')
    check(all('.app-shell-main .retry-button').length === 1, 'Expected single Retry button owned by BodyWeightHistory')

    deferNextWeightGet = true
    find('.body-weight-history-section .retry-button').click()
    await waitFor(
      () => resolveDeferredWeight && find('.body-weight-history-section').getAttribute('aria-busy') === 'true',
      'pending body weight retry',
    )
    check(all('.app-shell-main [role="status"]').length === 1, 'Expected exactly one loading status region on retry')
    check(!find('.body-weight-summary'), 'BodyWeightSummary should stay hidden while loading')

    resolveDeferredWeight()
    await waitFor(
      () => find('.body-weight-summary') && find('.body-weight-history-list'),
      'recovered summary and body weight history',
    )
    check(reads['/api/body-weight-logs'] === 2, `Expected 2 reads after retry, got ${reads['/api/body-weight-logs']}`)
    check(runtimeErrors.length === 0, `Unexpected runtime errors: ${runtimeErrors.join('; ')}`)
    return
  }

  await nav('body-weight', '.body-weight-summary')

  if (mode === 'edge-states') {
    await waitFor(
      () => text('.body-weight-summary').includes('No body weight measurements logged yet.') &&
        text('.body-weight-history-section').includes('No body weight records logged yet.'),
      'empty history state',
    )
    check(!find('#measurement-date-hint'), 'Unexpected duplicate-date hint on empty history')
    check(
      !/(NaN|Infinity|undefined)/.test(text('.body-weight-summary')),
      'Summary must not render NaN, Infinity, or undefined when empty',
    )

    // Log first valid measurement -> single-day summary without previous/change comparison.
    change(find('#body-weight'), '74.5')
    change(find('#measurement-date'), today)
    find('.body-weight-form').requestSubmit()
    await waitFor(
      () => find('[data-metric="latest"] strong')?.textContent.trim() === '74.5 kg',
      'first valid measurement reflected in summary',
    )
    check(find('[data-metric="latest"] .body-weight-summary__sub')?.textContent.trim() === today,
      'Latest sub-label date mismatch on single record')
    check(find('[data-metric="previous"] .body-weight-summary__unavailable')?.textContent.trim() === 'Unavailable',
      'Single-day history must show Previous as Unavailable')
    check(find('[data-metric="change"] .body-weight-summary__unavailable')?.textContent.trim() === 'Unavailable',
      'Single-day history must show Change as Unavailable')
    check(!find('.body-weight-summary__notice'), 'Unexpected duplicate notice on single measurement')

    // Log second valid measurement on the SAME day -> never compares same-day rows; flags duplicate date.
    change(find('#body-weight'), '75.1')
    change(find('#measurement-date'), today)
    find('.body-weight-form').requestSubmit()
    await waitFor(
      () => find('[data-metric="latest"] strong')?.textContent.trim() === '75.1 kg' &&
        find('.body-weight-summary__notice'),
      'second same-day measurement updated latest and showed duplicate notice',
    )
    check(find('[data-metric="previous"] .body-weight-summary__unavailable')?.textContent.trim() === 'Unavailable',
      'Two measurements on the same day must not be compared as previous day')
    check(find('[data-metric="change"] .body-weight-summary__unavailable')?.textContent.trim() === 'Unavailable',
      'Change must stay Unavailable when only one unique day exists')
    check(all('.body-weight-history-item').length === 2, 'Expected both same-day records rendered')
    check(all('.weight-item-badge').filter((el) => el.textContent.trim() === 'Multiple on date (2)').length === 2,
      'Expected duplicate-date badge on both same-day cards')
    check(runtimeErrors.length === 0, `Unexpected runtime errors: ${runtimeErrors.join('; ')}`)
    return
  }

  await waitFor(
    () => find('.body-weight-summary [data-metric="latest"] strong') && find('.body-weight-history-list'),
    'summary metrics and history list',
  )

  if (mode === 'theme-light' || mode === 'theme-dark') {
    const scheme = mode === 'theme-light' ? 'light' : 'dark'
    check(window.matchMedia(`(prefers-color-scheme: ${scheme})`).matches === true, `Expected ${scheme} theme`)

    for (const selector of [
      '.body-weight-summary',
      '.body-weight-summary__metric',
      '.body-weight-summary__direction',
      '.body-weight-summary__notice',
      '.weight-item-badge',
      '.weight-item-badge--representative',
      '.field-hint-message',
    ]) {
      const el = find(selector)
      check(el, `Missing styled element ${selector}`)
      const styles = getComputedStyle(el)
      check(styles.color !== styles.backgroundColor, `${selector} lacked readable contrast in ${scheme}`)
    }
    check(runtimeErrors.length === 0, `Unexpected runtime errors: ${runtimeErrors.join('; ')}`)
    return
  }

  // Heading hierarchy and exact summary metrics.
  check(find('.body-weight-form-card h2')?.textContent.trim() === 'Log Body Weight', 'Expected h2 on BodyWeightForm')
  check(find('.body-weight-summary h2')?.textContent.trim() === 'Body Weight Summary', 'Expected h2 on BodyWeightSummary')
  check(find('.body-weight-history-section h2')?.textContent.trim() === 'Body Weight History', 'Expected h2 on BodyWeightHistory')

  check(
    text('.body-weight-summary__meta') === '5 valid measurements across 3 days (7 total records)',
    `Unexpected summary meta text: '${text('.body-weight-summary__meta')}'`,
  )
  check(find('[data-metric="latest"] strong')?.textContent.trim() === '74.6 kg', 'Latest weight mismatch')
  check(find('[data-metric="latest"] .body-weight-summary__sub')?.textContent.trim() === today, 'Latest date mismatch')
  check(find('[data-metric="previous"] strong')?.textContent.trim() === '74.2 kg', 'Previous weight mismatch')
  check(find('[data-metric="previous"] .body-weight-summary__sub')?.textContent.trim() === threeDaysAgo,
    'Previous date mismatch')
  check(find('[data-metric="change"] strong')?.textContent.trim() === '+0.4 kg', 'Change mismatch')
  check(find('[data-metric="change"] .body-weight-summary__direction')?.textContent.trim() === 'Increased',
    'Direction label mismatch')

  const noticeEl = find('.body-weight-summary__notice')
  check(noticeEl && noticeEl.getAttribute('role') === 'note', 'Expected role="note" on duplicate-date notice')
  check(
    noticeEl.querySelector('.body-weight-summary__notice-dates')?.textContent.trim() ===
      `${today} (2 records) · ${sevenDaysAgo} (2 records)`,
    'Duplicate notice dates text mismatch',
  )

  // All 7 history items rendered with duplicate badges and representative indicator only for numeric ID winner.
  const cards = all('.body-weight-history-item')
  check(cards.length === 7, `Expected 7 rendered history cards, got ${cards.length}`)
  const persistedCards = cards.filter((card) => button(card, 'Edit') && button(card, 'Delete'))
  check(persistedCards.length === 5, `Expected 5 cards with Edit/Delete actions, got ${persistedCards.length}`)

  const todayCards = cards.filter((card) => card.querySelector('.weight-item-date')?.textContent === today)
  check(todayCards.length === 2, 'Expected both today cards rendered')
  check(todayCards.every((card) => card.textContent.includes('Multiple on date (2)')),
    'Missing duplicate-date badge on today cards')
  const todayRepCard = todayCards.find((card) => card.textContent.includes('Daily latest'))
  check(todayRepCard && todayRepCard.querySelector('.weight-item-value')?.textContent.trim() === '74.6 kg',
    'Daily latest badge should mark higher numeric ID card (74.6 kg)')
  check(all('.weight-item-badge--representative').length === 1,
    'Missing-ID duplicate date must not receive Daily latest badge')

  const missingIdDupCards = cards.filter((card) => card.querySelector('.weight-item-date')?.textContent === sevenDaysAgo)
  check(missingIdDupCards.length === 2, 'Two missing-ID records on same date must not collapse')
  check(missingIdDupCards.every((card) => card.textContent.includes('Multiple on date (2)')),
    'Missing duplicate-date badge on missing-ID cards')

  // Verify parity with Overview KPI/chart and zero duplicate reads.
  const readsInitial = reads['/api/body-weight-logs']
  check(readsInitial === 1, `Expected 1 read so far, got ${readsInitial}`)
  await nav('overview', '.dashboard-card')
  check(all('.dashboard-card')[1]?.querySelector('.dashboard-value')?.textContent.trim() === '74.6 kg',
    'Dashboard Latest KPI did not match BodyWeightSummary')
  await nav('body-weight', '.body-weight-summary')
  check(reads['/api/body-weight-logs'] === readsInitial, 'Navigation triggered extra body weight read')

  // Duplicate-date hint in BodyWeightForm updates when date changes with zero extra reads.
  const dateInput = find('#measurement-date')
  check(dateInput.value === today, 'Expected form date default to local today')
  check(
    find('#measurement-date-hint')?.textContent.trim() ===
      `2 measurements are already logged for ${today}. Saving will add another entry for this date.`,
    'Initial today duplicate hint mismatch',
  )
  check(dateInput.getAttribute('aria-describedby') === 'measurement-date-hint',
    'Date input should reference duplicate-date hint via aria-describedby')

  change(dateInput, threeDaysAgo)
  await waitFor(
    () => find('#measurement-date-hint')?.textContent.trim() ===
      `A measurement is already logged for ${threeDaysAgo}. Saving will add another entry for this date.`,
    'single-record duplicate hint on date switch',
  )
  change(dateInput, unloggedDate)
  await waitFor(() => !find('#measurement-date-hint'), 'duplicate hint cleared for unlogged date')
  check(!dateInput.getAttribute('aria-describedby'), 'aria-describedby should clear when hint disappears')
  change(dateInput, today)
  await waitFor(() => find('#measurement-date-hint'), 'duplicate hint restored for today')
  check(reads['/api/body-weight-logs'] === readsInitial, 'Changing form date triggered extra API fetch')

  // Keyboard focus check on form controls and currently mounted history action buttons.
  const weightInput = find('#body-weight')
  weightInput.focus()
  check(document.activeElement === weightInput, 'Weight input should be focusable')
  const firstEditBtn = button(find('.body-weight-history-item'), 'Edit')
  firstEditBtn.focus()
  check(document.activeElement === firstEditBtn, 'Edit button should be focusable')

  // Non-blocking save on duplicate date -> updates summary to Decreased, updates hint & duplicate count.
  change(weightInput, '73.8')
  find('.body-weight-form').requestSubmit()
  await waitFor(
    () => find('[data-metric="latest"] strong')?.textContent.trim() === '73.8 kg',
    'non-blocking duplicate save reflected in summary',
  )
  check(find('[data-metric="previous"] strong')?.textContent.trim() === '74.2 kg', 'Previous should remain threeDaysAgo')
  check(find('[data-metric="change"] strong')?.textContent.trim() === '-0.4 kg', 'Expected -0.4 kg change')
  check(find('[data-metric="change"] .body-weight-summary__direction')?.textContent.trim() === 'Decreased',
    'Expected Decreased direction')
  check(
    find('#measurement-date-hint')?.textContent.trim() ===
      `3 measurements are already logged for ${today}. Saving will add another entry for this date.`,
    'Expected form hint count updated to 3 after save',
  )

  // Edit latest entry on today (73.8 -> 74.2) -> Stable (0 kg).
  const createdCard = all('.body-weight-history-item').find(
    (card) => card.querySelector('.weight-item-date')?.textContent === today && card.textContent.includes('73.8 kg'),
  )
  button(createdCard, 'Edit').click()
  await waitFor(() => find('.body-weight-entry-dialog[open]'), 'edit dialog opened')
  change(find('.body-weight-entry-dialog [name="weight"]'), '74.2')
  find('.body-weight-entry-dialog form').requestSubmit()
  await waitFor(
    () => !find('.body-weight-entry-dialog[open]') &&
      find('[data-metric="latest"] strong')?.textContent.trim() === '74.2 kg',
    'summary updated after edit',
  )
  check(find('[data-metric="change"] strong')?.textContent.trim() === '0 kg', 'Expected 0 kg change after edit')
  check(find('[data-metric="change"] .body-weight-summary__direction')?.textContent.trim() === 'Stable',
    'Expected Stable direction after edit')

  // Delete an entry -> preserves remaining cards and updates duplicate count back to 2.
  const olderTodayCard = all('.body-weight-history-item').find(
    (card) => card.querySelector('.weight-item-date')?.textContent === today && card.textContent.includes('74 kg'),
  )
  button(olderTodayCard, 'Delete').click()
  await waitFor(() => find('.body-weight-entry-dialog[open] .log-action--danger'), 'delete confirmation dialog')
  find('.body-weight-entry-dialog .log-action--danger').click()
  await waitFor(
    () => !find('.body-weight-entry-dialog[open]') && all('.body-weight-history-item').length === 7,
    'history count updated after delete',
  )
  check(
    find('#measurement-date-hint')?.textContent.trim() ===
      `2 measurements are already logged for ${today}. Saving will add another entry for this date.`,
    'Expected form hint count decremented to 2 after delete',
  )

  // Responsive overflow check across desktop (1100px), tablet (768px), 375px, and 320px.
  const root = find('#root')
  for (const width of [null, 768, 375, 320]) {
    root.style.width = width ? `${width}px` : ''
    await new Promise((resolve) => setTimeout(resolve, 30))
    const label = width ? `${width}px` : 'desktop'
    check(root.scrollWidth <= root.clientWidth, `Body weight section root overflowed at ${label}`)
    for (const selector of ['.body-weight-form-card', '.body-weight-summary', '.body-weight-history-section']) {
      const el = find(selector)
      check(el && el.scrollWidth <= el.clientWidth, `${selector} overflowed at ${label}`)
    }
  }
  root.style.width = ''

  check(runtimeErrors.length === 0, `Unexpected runtime/console errors: ${runtimeErrors.join('; ')}`)
}

test('browser Body Weight section shows summary trend, duplicate awareness, form hint, CRUD updates, and responsive layout',
  { skip: !chrome }, () => runBrowserScenario(bodyWeightSectionInsightsScenario, 'insights'))

test('browser Body Weight section handles empty, single-day, and same-day edge states without NaN or false comparisons',
  { skip: !chrome }, () => runBrowserScenario(bodyWeightSectionInsightsScenario, 'edge-states'))

test('browser Body Weight section Retry recovery avoids duplicate alerts and duplicate GET fetches',
  { skip: !chrome }, () => runBrowserScenario(bodyWeightSectionInsightsScenario, 'retry'))

test('browser Body Weight section insights resolve semantic theme tokens in light mode',
  { skip: !chrome }, () => runBrowserScenario(bodyWeightSectionInsightsScenario, 'theme-light', { colorScheme: 'light' }))

test('browser Body Weight section insights resolve semantic theme tokens in dark mode',
  { skip: !chrome }, () => runBrowserScenario(bodyWeightSectionInsightsScenario, 'theme-dark', { colorScheme: 'dark' }))
