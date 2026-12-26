import test from 'node:test'
import { chrome, runBrowserScenario } from './support/browser.mjs'

async function historyRetryAndThemeScenario(mode) {
  const weights = [{ id: 11, logDate: '2026-12-06', weight: 72.5 }]
  const nutrition = [{ id: 21, logDate: '2026-12-06', calories: 2100, protein: 140, carbs: 210, fat: 65 }]
  const reads = {}
  let failWeightFirst = mode === 'retry-and-crud'
  let failNutritionFirst = mode === 'retry-and-crud'
  let deferNextWeight = false
  let deferNextNutrition = false
  let resolveWeight = null
  let resolveNutrition = null
  const runtimeErrors = []
  console.error = (...args) => runtimeErrors.push(args.map(String).join(' '))
  window.addEventListener('error', (event) => runtimeErrors.push(event.message || 'window-error'))
  window.addEventListener('unhandledrejection', (event) => runtimeErrors.push(String(event.reason)))

  const json = (data, status = 200) => new Response(JSON.stringify(data), {
    status, headers: { 'Content-Type': 'application/json' },
  })
  const check = (condition, message) => { if (!condition) throw new Error(message) }
  const find = (selector) => document.querySelector(selector)
  const text = (selector) => find(selector)?.textContent ?? ''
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

  window.fetch = async (url, options = {}) => {
    const path = new URL(url, window.location.href).pathname
    const method = options.method ?? 'GET'
    if (method === 'GET') {
      reads[path] = (reads[path] ?? 0) + 1
    }
    if (path === '/api/auth/me') return json({ id: 7, username: 'alice' })
    if (path === '/api/auth/csrf') return json({ headerName: 'X-CSRF-TOKEN', token: 'tok' })
    if (path === '/api/exercises' || path === '/api/workout-logs' || path === '/api/workout-logs/history') {
      return json([])
    }
    if (path === '/api/body-weight-logs' && method === 'GET') {
      if (failWeightFirst) {
        failWeightFirst = false
        throw new TypeError('Offline')
      }
      if (deferNextWeight) {
        deferNextWeight = false
        return new Promise((resolve) => {
          resolveWeight = () => resolve(json(weights))
        })
      }
      return json(weights)
    }
    if (path === '/api/body-weight-logs/11' && method === 'PUT') {
      weights[0] = { id: 11, ...JSON.parse(options.body) }
      return json(weights[0])
    }
    if (path === '/api/nutrition-logs' && method === 'GET') {
      if (failNutritionFirst) {
        failNutritionFirst = false
        return json({}, 503)
      }
      if (deferNextNutrition) {
        deferNextNutrition = false
        return new Promise((resolve) => {
          resolveNutrition = () => resolve(json(nutrition))
        })
      }
      return json(nutrition)
    }
    if (path === '/api/nutrition-logs/21' && method === 'DELETE') {
      nutrition.splice(0, 1)
      return new Response(null, { status: 204 })
    }
    throw new Error(`Unexpected request ${method} ${path}`)
  }

  await waitFor(() => find('.dashboard-section'), 'authenticated overview')

  if (mode === 'theme-light' || mode === 'theme-dark') {
    const scheme = mode === 'theme-light' ? 'light' : 'dark'
    check(window.matchMedia(`(prefers-color-scheme: ${scheme})`).matches === true,
      `Expected ${scheme} color scheme`)

    const probe = document.createElement('div')
    probe.className = 'auth-sr-only'
    probe.style.color = 'var(--danger-text)'
    probe.style.borderColor = 'var(--danger-border)'
    probe.style.backgroundColor = 'var(--danger-bg)'
    document.body.append(probe)
    const dangerText = getComputedStyle(probe).color
    const dangerBorder = getComputedStyle(probe).borderTopColor
    const dangerBg = getComputedStyle(probe).backgroundColor
    probe.remove()

    const verifySectionDialogTokens = async (sectionId, listSelector, dialogSelector, invalidInputName) => {
      await nav(sectionId, listSelector)
      const listDeleteBtn = find(`${listSelector} .log-action--danger`)
      check(listDeleteBtn, `Missing list delete button in ${sectionId}`)
      check(getComputedStyle(listDeleteBtn).color === dangerText,
        `${sectionId} list delete color mismatch in ${scheme}`)
      check(getComputedStyle(listDeleteBtn).borderTopColor === dangerBorder,
        `${sectionId} list delete border mismatch in ${scheme}`)

      find(`${listSelector} .log-action:not(.log-action--danger)`).click()
      await waitFor(() => find(`${dialogSelector}[open]`), `${sectionId} edit dialog`)
      const invalidField = find(`${dialogSelector} [name="${invalidInputName}"]`)
      change(invalidField, '')
      find(`${dialogSelector} form`).requestSubmit()
      await waitFor(() => find(`${dialogSelector} .log-field-error`), `${sectionId} field error`)
      const dialogBg = getComputedStyle(find(dialogSelector)).backgroundColor
      const fieldErrorColor = getComputedStyle(find(`${dialogSelector} .log-field-error`)).color
      const fieldBorderColor = getComputedStyle(invalidField).borderTopColor
      check(fieldErrorColor === dangerText, `${sectionId} dialog field error color mismatch in ${scheme}`)
      check(fieldErrorColor !== dialogBg, `${sectionId} dialog field error lacked contrast in ${scheme}`)
      check(fieldBorderColor === dangerBorder, `${sectionId} dialog invalid border mismatch in ${scheme}`)
      find(`${dialogSelector} .log-action:not(.log-action--save)`).click()
      await waitFor(() => !find(`${dialogSelector}[open]`), `closed ${sectionId} edit dialog`)

      listDeleteBtn.click()
      await waitFor(() => find(`${dialogSelector}[open] .log-action--danger`), `${sectionId} delete dialog`)
      const confirmDelete = find(`${dialogSelector} .log-action--danger`)
      const confirmStyles = getComputedStyle(confirmDelete)
      check(confirmStyles.color === dangerText, `${sectionId} confirm delete color mismatch in ${scheme}`)
      check(confirmStyles.borderTopColor === dangerBorder, `${sectionId} confirm delete border mismatch in ${scheme}`)
      check(confirmStyles.backgroundColor === dangerBg, `${sectionId} confirm delete bg mismatch in ${scheme}`)
      check(confirmStyles.color !== dialogBg, `${sectionId} confirm delete had zero contrast in ${scheme}`)
      find(`${dialogSelector} .log-action:not(.log-action--danger)`).click()
      await waitFor(() => !find(`${dialogSelector}[open]`), `closed ${sectionId} delete dialog`)
    }

    await verifySectionDialogTokens('body-weight', '.body-weight-history-list', '.body-weight-entry-dialog', 'weight')
    await verifySectionDialogTokens('nutrition', '.nutrition-history-list', '.nutrition-entry-dialog', 'calories')
    check(runtimeErrors.length === 0, `Unexpected runtime errors: ${runtimeErrors.join('; ')}`)
    return
  }

  // Body Weight History Retry, duplicate prevention, shared collection preservation, and Edit continuity.
  await nav('body-weight', '.body-weight-history-section .retry-button')
  const bwError = find('.body-weight-history-section .error-message')
  const bwRetry = find('.body-weight-history-section .retry-button')
  check(bwError.getAttribute('role') === 'alert', 'BodyWeightHistory error missing role=alert')
  check(bwError.textContent.includes('Cannot reach the server'), 'Normalized offline error missing')
  check(bwRetry.getAttribute('aria-label') === 'Retry loading body weight history', 'Missing Retry aria-label')
  bwRetry.focus()
  check(document.activeElement === bwRetry, 'BodyWeightHistory Retry button should be keyboard focusable')

  deferNextWeight = true
  bwRetry.click()
  bwRetry.click()
  await waitFor(() => resolveWeight && find('.body-weight-history-section').getAttribute('aria-busy') === 'true',
    'loading state while retrying body weight history')
  check(reads['/api/body-weight-logs'] === 2, 'Rapid BodyWeightHistory Retry clicks caused duplicate request')
  check(find('.body-weight-history-section .status-message')?.getAttribute('role') === 'status',
    'BodyWeightHistory loading state missing role=status')
  resolveWeight()
  await waitFor(() => text('.body-weight-history-list').includes('72.5 kg') &&
    find('.body-weight-history-section').getAttribute('aria-busy') === 'false',
  'recovered body weight history')
  check(!find('.body-weight-history-section .retry-button'), 'Retry button remained after recovery')

  await nav('overview', '.dashboard-card')
  check(find('.dashboard-card:nth-child(2) .dashboard-value').textContent === '72.5 kg',
    'Dashboard did not preserve recovered body weight collection')
  check(reads['/api/body-weight-logs'] === 2, 'Navigating to Overview triggered duplicate body weight fetch')

  await nav('body-weight', '.body-weight-history-list')
  find('.body-weight-history-item .log-action:not(.log-action--danger)').click()
  await waitFor(() => find('.body-weight-entry-dialog[open]'), 'body weight edit dialog after retry')
  change(find('.body-weight-entry-dialog [name="weight"]'), '73.0')
  find('.body-weight-entry-dialog form').requestSubmit()
  await waitFor(() => !find('.body-weight-entry-dialog[open]') && text('.body-weight-history-list').includes('73 kg'),
    'body weight edit succeeded after retry recovery')

  // Nutrition History Retry, duplicate prevention, shared collection preservation, and Delete continuity.
  await nav('nutrition', '.nutrition-history-section .retry-button')
  const nutError = find('.nutrition-history-section .error-message')
  const nutRetry = find('.nutrition-history-section .retry-button')
  check(nutError.getAttribute('role') === 'alert', 'NutritionHistory error missing role=alert')
  check(nutError.textContent.includes('Unable to load nutrition logs. Please try again.'), 'NutritionHistory error details missing')
  check(nutRetry.getAttribute('aria-label') === 'Retry loading nutrition history', 'Missing Nutrition Retry aria-label')
  nutRetry.focus()
  check(document.activeElement === nutRetry, 'NutritionHistory Retry button should be keyboard focusable')

  deferNextNutrition = true
  nutRetry.click()
  nutRetry.click()
  await waitFor(() => resolveNutrition && find('.nutrition-history-section').getAttribute('aria-busy') === 'true',
    'loading state while retrying nutrition history')
  check(reads['/api/nutrition-logs'] === 2, 'Rapid NutritionHistory Retry clicks caused duplicate request')
  check(find('.nutrition-history-section .status-message')?.getAttribute('role') === 'status',
    'NutritionHistory loading state missing role=status')
  resolveNutrition()
  await waitFor(() => text('.nutrition-history-list').includes('2100 kcal') &&
    find('.nutrition-history-section').getAttribute('aria-busy') === 'false',
  'recovered nutrition history')
  check(!find('.nutrition-history-section .retry-button'), 'Nutrition Retry button remained after recovery')

  await nav('overview', '.dashboard-card')
  check(find('.dashboard-card:nth-child(3)').textContent.includes('2100 kcal'),
    'Dashboard did not preserve recovered nutrition collection')
  check(reads['/api/nutrition-logs'] === 2, 'Navigating to Overview triggered duplicate nutrition fetch')

  await nav('nutrition', '.nutrition-history-list')
  find('.nutrition-history-item .log-action--danger').click()
  await waitFor(() => find('.nutrition-entry-dialog[open] .log-action--danger'), 'nutrition delete dialog after retry')
  find('.nutrition-entry-dialog .log-action--danger').click()
  await waitFor(() => !find('.nutrition-entry-dialog[open]') &&
    text('.nutrition-history-section').includes('No nutrition records logged yet.'),
  'nutrition delete succeeded after retry recovery')
  check(runtimeErrors.length === 0, `Unexpected runtime errors: ${runtimeErrors.join('; ')}`)
}

test('browser BodyWeightHistory and NutritionHistory recover via Retry without duplicate fetches and preserve CRUD',
  { skip: !chrome }, () => runBrowserScenario(historyRetryAndThemeScenario, 'retry-and-crud'))

test('browser LogEntryDialog and history danger styles resolve semantic tokens in light mode',
  { skip: !chrome }, () => runBrowserScenario(historyRetryAndThemeScenario, 'theme-light', { colorScheme: 'light' }))

test('browser LogEntryDialog and history danger styles resolve semantic tokens in dark mode',
  { skip: !chrome }, () => runBrowserScenario(historyRetryAndThemeScenario, 'theme-dark', { colorScheme: 'dark' }))
