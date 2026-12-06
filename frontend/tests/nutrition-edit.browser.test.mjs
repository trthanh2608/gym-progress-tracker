import test from 'node:test'
import { chrome, runBrowserScenario } from './support/browser.mjs'

async function nutritionScenario(mode) {
  const records = {
    alice: [
      { id: 11, logDate: '2026-11-19', calories: 2154.75, protein: 123.25, carbs: 120.5, fat: 56.75 },
      { id: 12, logDate: '2026-11-16', calories: 1801.5, protein: 104, carbs: 210, fat: 43 },
    ],
    bob: [{ id: 21, logDate: '2026-11-18', calories: 2931.5, protein: 151, carbs: 204, fat: 55 }],
  }
  const ids = { alice: 1, bob: 2 }
  const edited = { logDate: '2026-11-22', calories: 2312.125, protein: 0, carbs: 221.375, fat: 50.6 }
  const nutritionPath = '/api/nutrition-logs'
  const reads = {}
  const mutations = []
  let account = 'alice'
  let fault
  let pending
  let expireWorkoutRead
  const find = selector => document.querySelector(selector)
  const all = selector => [...document.querySelectorAll(selector)]
  const text = selector => find(selector)?.textContent ?? ''
  const rows = () => all('.nutrition-history-item')
  const history = () => find('.nutrition-history-section')
  const row = date => rows().find(entry => entry.querySelector('.nutrition-item-date')?.textContent === date)
  const dialog = () => find('.nutrition-entry-dialog[open]')
  const field = name => dialog()?.querySelector('[name="' + name + '"]')
  const button = (context, label) => [...context.querySelectorAll('button')].find(item => item.textContent === label)
  const latest = () => text('.dashboard-card:last-child')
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
    const collection = records[owner]
    const index = collection.findIndex(entry => entry.id === id)
    if (index < 0) return json({}, 404)
    if (method === 'PUT') {
      collection[index] = { id, ...payload }
      return json(collection[index])
    }
    collection.splice(index, 1)
    return new Response(null, { status: 204 })
  }

  window.fetch = async (url, options) => {
    const path = new URL(url, window.location.href).pathname
    const method = options.method ?? 'GET'
    check(options.credentials === 'include', 'Expected session cookies on each request')
    if (method === 'GET') reads[path] = (reads[path] ?? 0) + 1
    if (path === '/api/auth/me') return account ? json({ id: ids[account], username: account }) : json({}, 401)
    if (path === '/api/auth/csrf') return json({ headerName: 'X-CSRF-TOKEN', token: 'fixture-token' })
    if (method !== 'GET') check(options.headers.get('X-CSRF-TOKEN') === 'fixture-token', 'Missing CSRF token')
    if (path === '/api/auth/login') {
      account = JSON.parse(options.body).username
      return json({ id: ids[account], username: account })
    }
    if (!account) return json({}, 401)
    if (path === '/api/workout-logs' && mode === 'old-account' && account === 'alice') {
      return new Promise(resolve => {
        expireWorkoutRead = () => { account = null; resolve(json({}, 401)) }
      })
    }
    if (['/api/exercises', '/api/workout-logs', '/api/workout-logs/history', '/api/body-weight-logs'].includes(path)) return json([])
    if (path === nutritionPath && method === 'GET') return json(records[account])
    if (path.startsWith(nutritionPath + '/') && ['PUT', 'DELETE'].includes(method)) {
      const mutation = {
        owner: account, id: Number(path.split('/').at(-1)), method,
        payload: options.body ? JSON.parse(options.body) : undefined,
      }
      mutations.push(mutation)
      if (mode === 'expired-mutation') {
        account = null
        return json({}, 401)
      }
      if (fault === 'reject-save') return json({}, 403)
      if (fault === 'reject-delete') return json({}, 500)
      if (fault === 'hold' || mode === 'old-account') {
        return new Promise(resolve => {
          pending = { signal: options.signal, finish: () => resolve(applyMutation(mutation)) }
        })
      }
      return applyMutation(mutation)
    }
    throw new Error('Unexpected mocked API call ' + method + ' ' + path)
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
  const signInAsBob = () => {
    change(find('#login-username'), 'bob')
    change(find('#login-password'), 'test-password')
    find('.auth-card form').requestSubmit()
  }
  const open = async (date, action) => {
    const trigger = button(row(date), action)
    trigger.click()
    await waitFor(dialog, action + ' dialog')
    return trigger
  }
  const submit = () => dialog().querySelector('form').requestSubmit()
  const unchangedReads = previous => check(reads[nutritionPath] === previous, 'Unexpected nutrition refresh')

  await waitFor(() => latest().includes('2154.75 kcal'), 'initial summary')
  await nav('nutrition', '.nutrition-history-list')
  await waitFor(() => rows().length === 2, 'initial nutrition history')
  const beforeMutations = reads[nutritionPath]
  check(rows().every(entry => button(entry, 'Edit') && button(entry, 'Delete')), 'Entry actions missing')

  if (mode === 'expired-mutation') {
    await open('2026-11-19', 'Delete')
    submit()
    await waitFor(() => find('#login-title'), 'Login after unauthorized delete')
    check(text('.auth-card').includes('session has expired') && !dialog() && !history(), 'Expired nutrition data remained visible')
    unchangedReads(beforeMutations)
    return
  }

  if (mode === 'old-account') {
    await open('2026-11-19', 'Edit')
    change(field('calories'), '3333.5')
    submit()
    await waitFor(() => pending && expireWorkoutRead, 'old mutation held open')
    expireWorkoutRead()
    await waitFor(() => find('#login-title'), 'Login after previous session expired')
    check(pending.signal.aborted && !dialog() && !history(), 'Old dialog or request survived sign-out')
    signInAsBob()
    await waitFor(() => text('.header-account').includes('bob') && rows().length === 1, 'new account nutrition history')
    pending.finish()
    await new Promise(resolve => setTimeout(resolve, 40))
    check(rows().length === 1 && row('2026-11-18'),
      'Late old-account mutation changed the current nutrition history')
    check(!text('.nutrition-history-section').includes('entry updated'), 'New account inherited stale success feedback')
    await nav('overview', '.dashboard-card')
    await waitFor(() => latest().includes('2931.5 kcal'), 'new account dashboard')
    check(latest().includes('2931.5 kcal'), 'Late old-account mutation changed the current dashboard')
    unchangedReads(beforeMutations + 1)
    return
  }

  const unrelated = ['/api/workout-logs', '/api/workout-logs/history', '/api/body-weight-logs']
  const initialReads = unrelated.map(path => reads[path])
  const editTrigger = await open('2026-11-19', 'Edit')
  const original = records.alice[0]
  for (const name of Object.keys(edited)) {
    check(field(name)?.value === String(original[name]), 'Incorrect prefilled value for ' + name)
  }
  change(field('protein'), '14.75')
  button(dialog(), 'Cancel').click()
  await waitFor(() => !dialog(), 'cancelled edit')
  check(document.activeElement === editTrigger, 'Cancel should restore focus to Edit')
  check(mutations.length === 0 && row('2026-11-19').textContent.includes('123.25 g protein'), 'Cancelled edit persisted')
  unchangedReads(beforeMutations)

  await open('2026-11-19', 'Edit')
  change(field('logDate'), '2026-02-30')
  change(field('protein'), '-0.5')
  change(field('fat'), '')
  submit()
  await waitFor(() => field('logDate').ariaInvalid === 'true' && field('protein').ariaInvalid === 'true' &&
    field('fat').ariaInvalid === 'true', 'date and numeric validation errors')
  check(document.activeElement === field('logDate') && mutations.length === 0, 'Invalid edit was submitted or not focused')
  for (const [name, value] of Object.entries(edited)) change(field(name), value)

  fault = 'reject-save'
  submit()
  await waitFor(() => text('.nutrition-entry-dialog .error-message').includes('Could not verify'), 'CSRF-style save error')
  check(field('calories').value === '2312.125' && row('2026-11-19'),
    'Failed edit closed the form or changed the stored entry')
  unchangedReads(beforeMutations)

  fault = 'hold'
  submit()
  await waitFor(() => pending && button(dialog(), 'Saving…')?.disabled, 'edit saving state')
  check(button(dialog(), 'Cancel').disabled, 'Cancel should be disabled during save')
  submit()
  check(mutations.length === 2 && mutations.at(-1).id === 11 && mutations.at(-1).method === 'PUT',
    'Duplicate edit or wrong record sent')
  check(JSON.stringify(mutations.at(-1).payload) === JSON.stringify(edited), 'PUT payload differs from the five editable fields')
  unchangedReads(beforeMutations)
  pending.finish()
  await waitFor(() => !dialog() && row('2026-11-22'), 'updated nutrition history')
  check(row('2026-11-22').textContent.includes('0 g protein'), 'Zero value lost on edit')
  check(text('.nutrition-history-section').includes('Nutrition entry updated.'), 'Missing edit success feedback')
  await nav('overview', '.dashboard-card')
  check(latest().includes('2312.125 kcal'), 'updated latest nutrition card')
  await nav('nutrition', '.nutrition-history-list')
  unchangedReads(beforeMutations + 1)

  const deleteTrigger = await open('2026-11-22', 'Delete')
  check(dialog().textContent.includes('2026-11-22'), 'Delete confirmation must identify the date')
  check(document.activeElement === button(dialog(), 'Cancel'), 'Delete should initially focus Cancel')
  check(mutations.length === 2, 'Opened dialog deleted a record without confirmation')
  button(dialog(), 'Cancel').click()
  await waitFor(() => !dialog(), 'cancelled deletion')
  check(document.activeElement === deleteTrigger && mutations.length === 2 && rows().length === 2,
    'Cancel should keep both entries and return focus')
  unchangedReads(beforeMutations + 1)

  await open('2026-11-22', 'Delete')
  dialog().dispatchEvent(new Event('cancel', { cancelable: true }))
  await waitFor(() => !dialog(), 'native keyboard cancellation')
  check(document.activeElement === deleteTrigger && mutations.length === 2,
    'Escape should return focus without deleting the entry')

  await open('2026-11-22', 'Delete')
  fault = 'reject-delete'
  submit()
  await waitFor(() => text('.nutrition-entry-dialog .error-message').includes('Could not delete'), 'delete error')
  check(rows().length === 2, 'Failed deletion changed the visible data')
  unchangedReads(beforeMutations + 1)

  fault = 'hold'
  pending = null
  submit()
  await waitFor(() => pending && button(dialog(), 'Deleting…')?.disabled, 'deleting state')
  check(button(dialog(), 'Cancel').disabled && rows().length === 2, 'Pending delete released controls or removed a record')
  submit()
  check(mutations.length === 4 && mutations.at(-1).id === 11 && mutations.at(-1).method === 'DELETE',
    'Duplicate deletion or wrong record sent')
  pending.finish()
  await waitFor(() => !dialog() && rows().length === 1, 'updated nutrition history after delete')
  check(row('2026-11-16') && text('.nutrition-history-section').includes('Nutrition entry deleted.'),
    'Wrong entry removed or missing delete feedback')
  await nav('overview', '.dashboard-card')
  check(latest().includes('1801.5 kcal'), 'next latest nutrition card')
  await nav('nutrition', '.nutrition-history-list')
  unchangedReads(beforeMutations + 2)

  fault = null
  await open('2026-11-16', 'Delete')
  submit()
  await waitFor(() => !dialog() && history().textContent.includes('No nutrition records logged yet'), 'empty history after the last delete')
  await nav('overview', '.dashboard-card')
  check(latest().includes('No nutrition logged yet'), 'empty dashboard after the last delete')
  unchangedReads(beforeMutations + 3)
  check(String(unrelated.map(path => reads[path])) === String(initialReads), 'Nutrition changes refreshed unrelated resources')
}

for (const [mode, description] of [
  ['mutations', 'nutrition edit and delete validate, confirm, and refresh only on success'],
  ['expired-mutation', 'a nutrition mutation 401 clears the tracker and returns to Login'],
  ['old-account', 'a late nutrition mutation cannot restore data after another account signs in'],
]) {
  test('browser ' + description, { skip: !chrome }, () => runBrowserScenario(nutritionScenario, mode))
}
