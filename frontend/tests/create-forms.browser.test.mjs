import test from 'node:test'
import { chrome, runBrowserScenario } from './support/browser.mjs'

async function createFormsScenario(mode) {
  const localToday = () => {
    const now = new Date()
    const yyyy = now.getFullYear()
    const mm = String(now.getMonth() + 1).padStart(2, '0')
    const dd = String(now.getDate()).padStart(2, '0')
    return `${yyyy}-${mm}-${dd}`
  }

  const today = localToday()
  const bodyWeights = []
  const nutritionLogs = []
  const posts = []
  let nextWeightId = 10
  let nextNutritionId = 20
  let fault = null
  let holdPost = false
  let pendingPost = null
  let expired = false
  const runtimeErrors = []
  const originalConsoleError = console.error
  console.error = (...args) => {
    runtimeErrors.push(args.map(String).join(' '))
    originalConsoleError.apply(console, args)
  }
  window.addEventListener('error', (event) => runtimeErrors.push(event.message || 'window-error'))
  window.addEventListener('unhandledrejection', (event) => runtimeErrors.push(String(event.reason)))

  const json = (data, status = 200, extraHeaders = {}) => new Response(JSON.stringify(data), {
    status,
    headers: { 'Content-Type': 'application/json', ...extraHeaders },
  })
  const check = (condition, message) => { if (!condition) throw new Error(message) }
  const find = (selector) => document.querySelector(selector)
  const all = (selector) => [...document.querySelectorAll(selector)]
  const text = (selector) => find(selector)?.textContent ?? ''
  const waitFor = async (predicate, description) => {
    for (let attempt = 0; attempt < 150; attempt++) {
      if (predicate()) return
      await new Promise((resolve) => setTimeout(resolve, 20))
    }
    throw new Error('Timed out waiting for ' + description)
  }
  const change = (selector, value) => {
    const input = find(selector)
    check(input, 'Missing input ' + selector)
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(input, value)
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
    if (path === '/api/auth/me') return expired ? json({}, 401) : json({ id: 7, username: 'alice' })
    if (path === '/api/auth/csrf') return json({ headerName: 'X-CSRF-TOKEN', token: 'tok' })
    if (expired) return json({}, 401)
    if (path === '/api/exercises') return json([])
    if (path === '/api/workout-logs' || path === '/api/workout-logs/history') return json([])
    if (path === '/api/body-weight-logs' && method === 'GET') return json(bodyWeights)
    if (path === '/api/nutrition-logs' && method === 'GET') return json(nutritionLogs)

    if ((path === '/api/body-weight-logs' || path === '/api/nutrition-logs') && method === 'POST') {
      const payload = JSON.parse(options.body)
      posts.push({ path, payload })
      if (fault === 'offline') {
        fault = null
        throw new TypeError('Offline')
      }
      if (fault === 429) {
        fault = null
        return json({ retryAfterSeconds: path === '/api/body-weight-logs' ? 30 : 45 }, 429, {
          'Retry-After': path === '/api/body-weight-logs' ? '30' : '45',
        })
      }
      if (typeof fault === 'number') {
        const status = fault
        fault = null
        if (status === 401) expired = true
        return json({ message: 'internal backend detail' }, status)
      }
      const finish = () => {
        if (path === '/api/body-weight-logs') {
          const created = { id: nextWeightId++, ...payload }
          bodyWeights.push(created)
          return json(created, 201)
        }
        const created = { id: nextNutritionId++, ...payload }
        nutritionLogs.push(created)
        return json(created, 200)
      }
      if (holdPost) {
        holdPost = false
        return new Promise((resolve) => {
          pendingPost = { signal: options.signal, resolve: () => resolve(finish()) }
        })
      }
      return finish()
    }

    throw new Error(`Unexpected request ${method} ${path}`)
  }

  await waitFor(() => find('.dashboard-section'), 'authenticated overview')

  if (mode === 'light-theme') {
    check(window.matchMedia('(prefers-color-scheme: light)').matches === true, 'Expected light color scheme')
    const probe = document.createElement('div')
    probe.className = 'auth-sr-only'
    probe.style.color = 'var(--danger-text)'
    probe.style.borderColor = 'var(--danger-border)'
    document.body.append(probe)
    const expectedDangerText = getComputedStyle(probe).color
    const expectedDangerBorder = getComputedStyle(probe).borderTopColor
    probe.remove()

    await nav('body-weight', '.body-weight-form')
    find('.body-weight-form').requestSubmit()
    await waitFor(() =>
      find('#body-weight-error') &&
      getComputedStyle(find('#body-weight')).borderTopColor === expectedDangerBorder,
    'light-theme body weight validation error')
    const weightErrorColor = getComputedStyle(find('#body-weight-error')).color
    const weightBorderColor = getComputedStyle(find('#body-weight')).borderTopColor
    const weightCardBg = getComputedStyle(find('.body-weight-form-card')).backgroundColor
    check(weightErrorColor === expectedDangerText,
      `Expected body weight error color ${expectedDangerText}, got ${weightErrorColor}`)
    check(weightBorderColor === expectedDangerBorder,
      `Expected body weight invalid border ${expectedDangerBorder}, got ${weightBorderColor}`)
    check(weightErrorColor !== weightCardBg, 'Body weight error text had zero contrast in light mode')

    await nav('nutrition', '.nutrition-form')
    find('.nutrition-form').requestSubmit()
    await waitFor(() =>
      find('#calories-error') &&
      getComputedStyle(find('#calories')).borderTopColor === expectedDangerBorder,
    'light-theme nutrition validation error')
    const nutritionErrorColor = getComputedStyle(find('#calories-error')).color
    const nutritionBorderColor = getComputedStyle(find('#calories')).borderTopColor
    const nutritionCardBg = getComputedStyle(find('.nutrition-form-card')).backgroundColor
    check(nutritionErrorColor === expectedDangerText,
      `Expected nutrition error color ${expectedDangerText}, got ${nutritionErrorColor}`)
    check(nutritionBorderColor === expectedDangerBorder,
      `Expected nutrition invalid border ${nutritionBorderColor} vs ${expectedDangerBorder}`)
    check(nutritionErrorColor !== nutritionCardBg, 'Nutrition error text had zero contrast in light mode')
    check(runtimeErrors.length === 0, `Unexpected runtime/console errors: ${runtimeErrors.join('; ')}`)
    return
  }

  if (mode === 'body-weight') {
    await nav('body-weight', '.body-weight-form')
    check(find('#measurement-date').value === today, 'Body weight date did not default to local today')
    check(find('.body-weight-form').noValidate === true, 'Body weight form missing noValidate')
    check(find('#body-weight').step === 'any' && !find('#body-weight').min, 'Restrictive min/step still on weight input')

    // Empty weight & sanitized/cleared date -> inline errors + focus first invalid + 0 POSTs.
    change('#measurement-date', '2026-02-30')
    find('.body-weight-form').requestSubmit()
    await waitFor(() =>
      find('#body-weight').ariaInvalid === 'true' &&
      find('#measurement-date').ariaInvalid === 'true' &&
      find('#body-weight-error')?.textContent.includes('required') &&
      find('#measurement-date-error')?.textContent.includes('Measurement date is required'),
    'body weight validation errors')
    check(document.activeElement === find('#body-weight'), 'Expected focus on first invalid body weight field')
    check(find('#body-weight').getAttribute('aria-describedby') === 'body-weight-error', 'Missing weight aria-describedby')

    // Zero, negative, and overflow rejected; clearing field error on edit.
    for (const [invalidWeight, expectedMsg] of [
      ['0', 'greater than 0'],
      ['-2.5', 'greater than 0'],
      ['1e309', 'Weight is required'],
    ]) {
      change('#body-weight', invalidWeight)
      await waitFor(() => !find('#body-weight-error'), 'field error cleared on edit')
      change('#measurement-date', today)
      find('.body-weight-form').requestSubmit()
      await waitFor(() => find('#body-weight-error')?.textContent.includes(expectedMsg),
        `reject invalid weight ${invalidWeight}`)
    }
    check(posts.length === 0, 'Invalid body weight triggered unexpected POST')

    // HTTP 400, 403, 429, 500, and TypeError offline handling without echoing server text.
    change('#body-weight', '72.35')
    change('#measurement-date', today)
    for (const [nextFault, expectedText] of [
      [400, 'Check the body weight date and values'],
      [403, 'Could not verify this request'],
      [429, 'Please wait 30 seconds'],
      [500, 'Could not save this body weight entry'],
      ['offline', 'Cannot reach the server'],
    ]) {
      fault = nextFault
      find('.body-weight-form').requestSubmit()
      await waitFor(() => text('.body-weight-form-card .error-message').includes(expectedText),
        `body weight error ${nextFault}`)
      check(!text('.body-weight-form-card .error-message').includes('internal backend detail'),
        'Raw backend error leaked into form')
      check(find('.body-weight-form-card .error-message').getAttribute('role') === 'alert', 'Missing role=alert')
    }

    // Editing input clears stale API error; same-tick double-submit lock + sub-1kg valid positive weight + 72.35 refresh.
    change('#body-weight', '0.75')
    await waitFor(() => !find('.body-weight-form-card .error-message'), 'stale body weight API error cleared')
    const beforeDoubleWeight = posts.length
    holdPost = true
    const weightForm = find('.body-weight-form')
    weightForm.requestSubmit()
    weightForm.requestSubmit()
    await waitFor(() => pendingPost && weightForm.getAttribute('aria-busy') === 'true',
      'in-flight body weight save')
    check(find('.body-weight-form .submit-button').disabled === true, 'Submit button not disabled during weight save')
    check(posts.length === beforeDoubleWeight + 1, 'Same-tick double submit sent duplicate body weight POST')
    pendingPost.resolve()
    await waitFor(() => text('.body-weight-form-card .success-message').includes('logged successfully') &&
      text('.body-weight-history-list').includes('0.75 kg'), 'sub-1kg weight saved and refreshed')
    check(find('.body-weight-form-card .success-message').getAttribute('role') === 'status', 'Missing role=status')

    change('#body-weight', '72.35')
    find('.body-weight-form').requestSubmit()
    await waitFor(() => text('.body-weight-history-list').includes('72.35 kg'), 'decimal 72.35 weight saved')
    await nav('overview', '.dashboard-card')
    check(all('.dashboard-card')[1].querySelector('.dashboard-value').textContent === '72.35 kg',
      'Dashboard KPI missed new body weight')

    // Unmount while POST is pending: navigating away keeps the save alive and refreshes shared collection on resolve.
    await nav('body-weight', '.body-weight-form')
    change('#body-weight', '71.9')
    pendingPost = null
    holdPost = true
    find('.body-weight-form').requestSubmit()
    await waitFor(() => pendingPost, 'pending weight POST before section unmount')
    await nav('overview', '.dashboard-card')
    check(!pendingPost.signal.aborted, 'Navigating away aborted an in-flight body weight save')
    pendingPost.resolve()
    await waitFor(() => all('.dashboard-card')[1].querySelector('.dashboard-value').textContent === '71.9 kg',
      'Overview did not refresh after background body weight save completed')

    // 401 session expiration cleanly returns to Login without leaving form error state.
    await nav('body-weight', '.body-weight-form')
    change('#body-weight', '72.1')
    fault = 401
    find('.body-weight-form').requestSubmit()
    await waitFor(() => find('#login-title') && text('.auth-card').includes('session has expired'),
      'login after body weight 401')
    check(!find('.body-weight-form'), 'Body weight form remained visible after 401')
    check(runtimeErrors.length === 0, `Unexpected runtime/console errors: ${runtimeErrors.join('; ')}`)
    return
  }

  // Nutrition create workflow checks.
  await nav('nutrition', '.nutrition-form')
  check(find('#logDate').value === today, 'Nutrition date did not default to local today')
  check(find('.nutrition-form').noValidate === true, 'Nutrition form missing noValidate')
  check(all('.nutrition-form input[type="number"]').every((input) => input.step === 'any'),
    'Nutrition numeric inputs still have restrictive step')

  // Missing nutrient (fat blank) + negative protein + invalid date -> rejected, missing never becomes 0.
  change('#calories', '2154.75')
  change('#protein', '-5')
  change('#carbs', '0')
  change('#logDate', '2026-02-30')
  find('.nutrition-form').requestSubmit()
  await waitFor(() =>
    find('#protein').ariaInvalid === 'true' &&
    find('#fat').ariaInvalid === 'true' &&
    find('#logDate').ariaInvalid === 'true' &&
    find('#fat-error')?.textContent.includes('Fat is required'),
  'nutrition field validation errors')
  check(document.activeElement === find('#protein'), 'Expected focus on first invalid nutrition field')
  check(find('#fat').getAttribute('aria-describedby') === 'fat-error', 'Missing fat aria-describedby')
  check(posts.length === 0, 'Invalid nutrition triggered unexpected POST')

  // Valid decimals + genuine 0 carbs + error scenarios.
  change('#protein', '123.25')
  change('#fat', '56.75')
  change('#logDate', today)
  for (const [nextFault, expectedText] of [
    [400, 'Check the nutrition date and values'],
    [403, 'Could not verify this request'],
    [429, 'Please wait 45 seconds'],
    [500, 'Could not save this nutrition entry'],
    ['offline', 'Cannot reach the server'],
  ]) {
    fault = nextFault
    find('.nutrition-form').requestSubmit()
    await waitFor(() => text('.nutrition-form-card .error-message').includes(expectedText),
      `nutrition error ${nextFault}`)
    check(!text('.nutrition-form-card .error-message').includes('internal backend detail'),
      'Raw backend error leaked into nutrition form')
  }

  // Same-tick double-submit lock + preserving genuine zero carbs across History and Overview.
  change('#carbs', '5')
  await waitFor(() => !find('.nutrition-form-card .error-message'), 'stale nutrition error cleared')
  change('#carbs', '0')
  const beforeDoubleNutrition = posts.length
  holdPost = true
  const nutritionForm = find('.nutrition-form')
  nutritionForm.requestSubmit()
  nutritionForm.requestSubmit()
  await waitFor(() => pendingPost && nutritionForm.getAttribute('aria-busy') === 'true',
    'in-flight nutrition save')
  check(find('.nutrition-form .submit-button').disabled === true, 'Submit button not disabled during nutrition save')
  check(posts.length === beforeDoubleNutrition + 1, 'Same-tick double submit sent duplicate nutrition POST')
  check(posts.at(-1).payload.carbs === 0, 'Zero carbs was not preserved numerically in POST payload')
  pendingPost.resolve()
  await waitFor(() => text('.nutrition-form-card .success-message').includes('saved successfully') &&
    text('.nutrition-history-list').includes('0 g carbs') &&
    text('.nutrition-history-list').includes('2154.75 kcal'), 'nutrition saved and refreshed')

  await nav('overview', '.dashboard-card')
  await waitFor(() => text('.daily-nutrition-panel').includes('2154.75 kcal'), 'overview daily nutrition refreshed')
  const macroValues = all('.daily-nutrition__metric dd').map((el) => el.textContent.trim())
  check(macroValues[2] === '0 g', `Expected exact Carbs total '0 g', got '${macroValues[2]}'`)

  // Unmount while POST is pending: navigating away keeps save alive and refreshes shared collection on resolve.
  await nav('nutrition', '.nutrition-form')
  change('#calories', '500')
  change('#protein', '30')
  change('#carbs', '10')
  change('#fat', '5')
  pendingPost = null
  holdPost = true
  find('.nutrition-form').requestSubmit()
  await waitFor(() => pendingPost, 'pending nutrition POST before section unmount')
  await nav('overview', '.dashboard-card')
  check(!pendingPost.signal.aborted, 'Navigating away aborted an in-flight nutrition save')
  pendingPost.resolve()
  await waitFor(() => text('.daily-nutrition-panel').includes('2654.75 kcal'),
    'Overview did not refresh after background nutrition save completed')

  // 401 session expiration cleanly transitions to Login.
  await nav('nutrition', '.nutrition-form')
  change('#calories', '500')
  change('#protein', '30')
  change('#carbs', '40')
  change('#fat', '10')
  fault = 401
  find('.nutrition-form').requestSubmit()
  await waitFor(() => find('#login-title') && text('.auth-card').includes('session has expired'),
    'login after nutrition 401')
  check(!find('.nutrition-form'), 'Nutrition form remained visible after 401')
  check(runtimeErrors.length === 0, `Unexpected runtime/console errors: ${runtimeErrors.join('; ')}`)
}

test('browser BodyWeightForm validates decimals/sub-1kg, prevents double-submit, formats errors, and refreshes shared state',
  { skip: !chrome }, () => runBrowserScenario(createFormsScenario, 'body-weight'))

test('browser NutritionForm validates macros, preserves zero, prevents double-submit, formats errors, and refreshes shared state',
  { skip: !chrome }, () => runBrowserScenario(createFormsScenario, 'nutrition'))

test('browser BodyWeightForm and NutritionForm render readable semantic error tokens in light mode',
  { skip: !chrome }, () => runBrowserScenario(createFormsScenario, 'light-theme', { colorScheme: 'light' }))
