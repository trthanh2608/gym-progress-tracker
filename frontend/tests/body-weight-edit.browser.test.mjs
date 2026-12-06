import test from 'node:test'
import { chrome, runBrowserScenario } from './support/browser.mjs'

async function bodyWeightScenario(mode) {
  const records = {
    alice: [
      { id: 11, logDate: '2026-11-19', weight: 59.5 },
      { id: 13, logDate: '2026-11-18', weight: null },
      { id: 12, logDate: '2026-11-16', weight: 58.75 },
      { id: 14, logDate: null, weight: 0 },
    ],
    bob: [{ id: 21, logDate: '2026-11-18', weight: 83.125 }],
  }
  const originalDate = records.alice[0].logDate
  const edited = { logDate: '2026-11-22', weight: 60.25 }
  const pathBase = '/api/body-weight-logs'
  const reads = {}
  const mutations = []
  let account = 'alice'
  let fault
  let pending
  let expireWorkoutRead
  const find = selector => document.querySelector(selector)
  const rows = () => [...document.querySelectorAll('.body-weight-history-item')]
  const row = date => rows().find(entry => entry.querySelector('.weight-item-date')?.textContent === date)
  const dialog = () => find('.body-weight-entry-dialog[open]')
  const field = name => dialog()?.querySelector('[name="' + name + '"]')
  const button = (context, label) => [...context.querySelectorAll('button')].find(item => item.textContent === label)
  const text = selector => find(selector)?.textContent ?? ''
  const latest = () => text('.dashboard-card:nth-child(2)')
  const json = (data, status = 200) => new Response(JSON.stringify(data), {
    status, headers: { 'Content-Type': 'application/json' },
  })
  const check = (condition, message) => { if (!condition) throw new Error(message) }
  const waitFor = async (predicate, description) => {
    for (let attempt = 0; attempt < 150; attempt++) {
      if (predicate()) return
      await new Promise(resolve => setTimeout(resolve, 20))
    }
    throw new Error('Timed out waiting for ' + description)
  }

  function applyMutation({ owner, id, method, payload }) {
    const list = records[owner]
    const index = list.findIndex(entry => entry.id === id)
    if (index < 0) return json({}, 404)
    if (method === 'PUT') {
      list[index] = { id, ...payload }
      return json(list[index])
    }
    list.splice(index, 1)
    return new Response(null, { status: 204 })
  }

  window.fetch = async (url, options) => {
    const path = new URL(url, window.location.href).pathname
    const method = options.method ?? 'GET'
    check(options.credentials === 'include', 'Expected session cookies on each request')
    if (method === 'GET') reads[path] = (reads[path] ?? 0) + 1
    if (path === '/api/auth/me') {
      return account ? json({ id: account === 'alice' ? 1 : 2, username: account }) : json({}, 401)
    }
    if (path === '/api/auth/csrf') return json({ headerName: 'X-CSRF-TOKEN', token: 'fixture-token' })
    if (method !== 'GET') check(options.headers.get('X-CSRF-TOKEN') === 'fixture-token', 'Missing CSRF token')
    if (path === '/api/auth/login') {
      account = JSON.parse(options.body).username
      return json({ id: 2, username: account })
    }
    if (!account) return json({}, 401)
    if (path === '/api/workout-logs' && mode === 'old-account' && account === 'alice') {
      return new Promise(resolve => {
        expireWorkoutRead = () => { account = null; resolve(json({}, 401)) }
      })
    }
    if (['/api/exercises', '/api/workout-logs', '/api/workout-logs/history', '/api/nutrition-logs'].includes(path)) return json([])
    if (path === pathBase && method === 'GET') return json(records[account])
    if (path.startsWith(pathBase + '/') && ['PUT', 'DELETE'].includes(method)) {
      const mutation = { owner: account, id: Number(path.split('/').at(-1)), method,
        payload: options.body ? JSON.parse(options.body) : undefined }
      mutations.push(mutation)
      if (mode === 'mutation-expiry') {
        account = null
        return json({}, 401)
      }
      if (fault === 'forbidden') return json({}, 403)
      if (fault === 'failed-delete') return json({}, 500)
      if (fault === 'hold' || mode === 'old-account') {
        return new Promise(resolve => {
          pending = { signal: options.signal, finish: () => resolve(applyMutation(mutation)) }
        })
      }
      return applyMutation(mutation)
    }
    throw new Error('Unexpected mocked request ' + method + ' ' + path)
  }

  const nav = async (sectionId, readySelector) => {
    find(`.app-nav a[data-section="${sectionId}"]`).click()
    await waitFor(() => find(readySelector), `${sectionId} section`)
  }
  const change = (input, value) => {
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(input, String(value))
    input.dispatchEvent(new Event('input', { bubbles: true }))
    input.dispatchEvent(new Event('change', { bubbles: true }))
  }
  const open = async (date, action) => {
    const trigger = button(row(date), action)
    trigger.click()
    await waitFor(dialog, action + ' dialog')
    return trigger
  }
  const submit = () => dialog().querySelector('form').requestSubmit()
  const unchangedReads = previous => check(reads[pathBase] === previous, 'Unexpected body weight refresh')

  await waitFor(() => latest().includes('59.5 kg'), 'initial dashboard weight')
  await nav('body-weight', '.body-weight-history-list')
  await waitFor(() => rows().length === 4, 'initial history')
  const initialReads = reads[pathBase]
  check(initialReads === 1, 'History and Dashboard should share the initial collection request')
  check(rows().every(entry => button(entry, 'Edit') && button(entry, 'Delete')), 'Measurement actions missing')

  if (mode === 'mutation-expiry') {
    await open(originalDate, 'Delete')
    submit()
    await waitFor(() => find('#login-title'), 'Login after unauthorized mutation')
    check(!dialog() && !find('.body-weight-history-section') && text('.auth-card').includes('session has expired'),
      'Expired body weight data remained visible')
    unchangedReads(initialReads)
    return
  }

  if (mode === 'old-account') {
    await open(originalDate, 'Edit')
    change(field('weight'), edited.weight)
    submit()
    await waitFor(() => expireWorkoutRead && pending, 'previous account mutation held in flight')
    expireWorkoutRead()
    await waitFor(() => find('#login-title'), 'sign-in after session expiry')
    check(pending.signal.aborted && !dialog(), 'Old edit dialog or request survived sign-out')
    change(find('#login-username'), 'bob')
    change(find('#login-password'), 'test-password')
    find('.auth-card form').requestSubmit()
    await waitFor(() => rows().length === 1 && row('2026-11-18')?.textContent.includes('83.125 kg'),
      'new account measurements')
    pending.finish()
    await new Promise(resolve => setTimeout(resolve, 40))
    check(rows().length === 1 && row('2026-11-18').textContent.includes('83.125 kg') &&
      !text('.body-weight-history-section').includes('measurement updated'),
    'Late old-account response changed the current history')
    await nav('overview', '.dashboard-card')
    await waitFor(() => latest().includes('83.125 kg'), 'new account overview weight')
    check(latest().includes('83.125 kg'), 'Late old-account response changed the current dashboard')
    unchangedReads(initialReads + 1)
    return
  }

  const unrelated = ['/api/workout-logs', '/api/workout-logs/history', '/api/nutrition-logs']
  const baseline = unrelated.map(path => reads[path])
  const editTrigger = await open(originalDate, 'Edit')
  check(field('logDate').value === originalDate && field('weight').value === '59.5', 'Incorrect prefilled values')
  change(field('weight'), '66.3')
  button(dialog(), 'Cancel').click()
  await waitFor(() => !dialog(), 'cancelled edit')
  check(document.activeElement === editTrigger && mutations.length === 0 &&
    row(originalDate).textContent.includes('59.5 kg'), 'Cancel Edit modified the measurement or lost focus')

  await open('Date unavailable', 'Edit')
  check(field('logDate').value === '' && field('weight').value === '', 'Invalid legacy values should leave fields blank')
  submit()
  await waitFor(() => field('logDate').ariaInvalid === 'true' && field('weight').ariaInvalid === 'true',
    'missing-fields errors on legacy measurement')
  button(dialog(), 'Cancel').click()
  await waitFor(() => !dialog(), 'cancelled legacy edit')
  unchangedReads(initialReads)

  await open(originalDate, 'Edit')
  change(field('logDate'), '2026-02-30')
  change(field('weight'), '0')
  submit()
  await waitFor(() => field('logDate').ariaInvalid === 'true' && field('weight').ariaInvalid === 'true',
    'invalid date and zero blocked')
  change(field('logDate'), edited.logDate)
  change(field('weight'), '-1')
  submit()
  await waitFor(() => field('weight').ariaInvalid === 'true' && field('logDate').ariaInvalid === 'false',
    'negative weight blocked')
  check(mutations.length === 0, 'Invalid edit was submitted')
  change(field('weight'), edited.weight)

  fault = 'forbidden'
  submit()
  await waitFor(() => text('.body-weight-entry-dialog .error-message').includes('Could not verify'), '403 save error')
  check(field('weight').value === '60.25' && row(originalDate),
    'Failed edit dismissed the editor or changed data')
  unchangedReads(initialReads)

  fault = 'hold'
  submit()
  await waitFor(() => pending && button(dialog(), 'Saving…')?.disabled, 'edit saving state')
  check(button(dialog(), 'Cancel').disabled, 'Cancel should be disabled during save')
  submit()
  check(mutations.length === 2 && mutations.at(-1).id === 11 && mutations.at(-1).method === 'PUT', 'Duplicate or wrong PUT')
  check(JSON.stringify(mutations.at(-1).payload) === JSON.stringify(edited), 'Incorrect PUT payload')
  unchangedReads(initialReads)
  pending.finish()
  await waitFor(() => !dialog() && row(edited.logDate)?.textContent.includes('60.25 kg'), 'updated history')
  await nav('overview', '.dashboard-card')
  check(latest().includes('60.25 kg'), 'updated dashboard')
  await nav('body-weight', '.body-weight-history-list')
  unchangedReads(initialReads + 1)

  const deleteTrigger = await open(edited.logDate, 'Delete')
  check(dialog().textContent.includes(edited.logDate) && dialog().textContent.includes('60.25 kg'),
    'Delete confirmation should identify the date and weight')
  check(document.activeElement === button(dialog(), 'Cancel') && mutations.length === 2,
    'Delete should focus Cancel and await confirmation')
  dialog().dispatchEvent(new Event('cancel', { cancelable: true }))
  await waitFor(() => !dialog(), 'Escape cancelled deletion')
  check(document.activeElement === deleteTrigger && rows().length === 4, 'Escape removed a record or lost focus')
  await open(edited.logDate, 'Delete')
  button(dialog(), 'Cancel').click()
  await waitFor(() => !dialog(), 'Cancel button cancelled deletion')
  check(mutations.length === 2, 'Cancelled deletion sent a request')
  unchangedReads(initialReads + 1)

  await open(edited.logDate, 'Delete')
  fault = 'failed-delete'
  submit()
  await waitFor(() => text('.body-weight-entry-dialog .error-message').includes('Could not delete'), 'failed deletion feedback')
  check(rows().length === 4, 'Failed delete changed the records')
  unchangedReads(initialReads + 1)

  fault = 'hold'
  pending = null
  submit()
  await waitFor(() => pending && button(dialog(), 'Deleting…')?.disabled, 'pending deletion')
  check(button(dialog(), 'Cancel').disabled && rows().length === 4, 'Pending delete removed the record early')
  submit()
  check(mutations.length === 4 && mutations.at(-1).method === 'DELETE' && mutations.at(-1).id === 11,
    'Duplicate delete or wrong record deleted')
  pending.finish()
  await waitFor(() => !dialog() && rows().length === 3, 'updated history after delete')
  check(!row(edited.logDate) && row('2026-11-18') && row('2026-11-16'), 'Delete removed the wrong record')
  await nav('overview', '.dashboard-card')
  check(latest().includes('58.75 kg'), 'next newest valid measurement on dashboard')
  await nav('body-weight', '.body-weight-history-list')
  unchangedReads(initialReads + 2)

  fault = null
  for (const date of ['2026-11-16', '2026-11-18', 'Date unavailable']) {
    await open(date, 'Delete')
    submit()
    await waitFor(() => !dialog() && !row(date), 'measurement removed')
  }
  await waitFor(() => text('.body-weight-history-section').includes('No body weight records logged yet'), 'empty history')
  await nav('overview', '.dashboard-card')
  check(latest().includes('No weight logged yet'), 'empty dashboard')
  unchangedReads(initialReads + 5)
  check(String(unrelated.map(path => reads[path])) === String(baseline), 'Mutation refreshed unrelated data')
}

for (const [mode, description] of [
  ['mutations', 'body weight edits and deletes validate, confirm, and refresh only on success'],
  ['mutation-expiry', 'a body weight mutation 401 clears the tracker and returns to Login'],
  ['old-account', 'a late body weight mutation cannot restore data after an account switch'],
]) {
  test('browser ' + description, { skip: !chrome }, () => runBrowserScenario(bodyWeightScenario, mode))
}
