import assert from 'node:assert/strict'
import test from 'node:test'
import { deleteNutritionLog, startTrackerSession, updateNutritionLog } from '../src/services/api.js'
import { nutritionDraft, validateNutritionDraft } from '../src/utils/nutritionEdit.js'

const entry = { id: 25, logDate: '2024-02-29', calories: 2241.125, protein: 103.75, carbs: 0, fat: 65.5 }
const editable = { logDate: entry.logDate, calories: entry.calories, protein: entry.protein, carbs: entry.carbs, fat: entry.fat }
const json = (body, status = 200) => Response.json(body, { status })

test('nutrition draft prefills the five editable fields and preserves decimals and zero', () => {
  const draft = nutritionDraft(entry)
  assert.deepEqual(draft, { logDate: '2024-02-29', calories: '2241.125', protein: '103.75', carbs: '0', fat: '65.5' })
  assert.deepEqual(validateNutritionDraft(draft), { errors: {}, payload: editable })
  assert.equal(nutritionDraft({ ...entry, fat: null }).fat, '')
})

test('nutrition edits require all five fields and reject invalid calendar dates and numbers', () => {
  const valid = nutritionDraft(entry)
  for (const name of Object.keys(valid)) {
    const result = validateNutritionDraft({ ...valid, [name]: ' ' })
    assert.match(result.errors[name], /required/)
    assert.equal(result.payload, null)
  }
  for (const logDate of ['2026-02-29', '2026-04-31', '2026-13-01', '2026-2-01', '2026-01-01T00:00:00Z']) {
    const result = validateNutritionDraft({ ...valid, logDate })
    assert.match(result.errors.logDate, /valid calendar date/)
    assert.equal(result.payload, null)
  }
  for (const value of ['-0.1', 'NaN', 'Infinity', '1e309', '20kg', '0x1']) {
    const result = validateNutritionDraft({ ...valid, calories: value })
    assert.match(result.errors.calories, /finite number/)
    assert.equal(result.payload, null)
  }
})

test('nutrition PUT and DELETE keep the session and fetch fresh CSRF tokens for each action', async t => {
  let csrfCalls = 0
  const requests = []
  const expired = t.mock.fn()
  t.after(startTrackerSession(expired))
  t.mock.method(globalThis, 'fetch', async (url, options) => {
    if (url.endsWith('/csrf')) return json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-' + ++csrfCalls })
    requests.push({ url, options })
    return options.method === 'DELETE' ? new Response(null, { status: 204 }) : json(entry)
  })

  assert.deepEqual(await updateNutritionLog(25, { ...entry, userId: 19, user: { id: 19 } }), entry)
  assert.equal(await deleteNutritionLog(25), undefined)
  assert.equal(csrfCalls, 2)
  assert.deepEqual(requests.map(({ url, options }) => [new URL(url).pathname, options.method]), [
    ['/api/nutrition-logs/25', 'PUT'], ['/api/nutrition-logs/25', 'DELETE'],
  ])
  assert.ok(requests.every(({ options }, index) => options.credentials === 'include' &&
    options.headers.get('X-CSRF-TOKEN') === 'csrf-' + (index + 1)))
  assert.equal(requests[0].options.headers.get('Content-Type'), 'application/json')
  assert.deepEqual(JSON.parse(requests[0].options.body), editable)
  assert.equal(requests[1].options.body, undefined)
  assert.equal(expired.mock.callCount(), 0)
})

test('nutritional mutation errors distinguish validation, verification, and expired sessions', async t => {
  const expired = t.mock.fn()
  t.after(startTrackerSession(expired))
  let status = 400
  t.mock.method(globalThis, 'fetch', async url => url.endsWith('/csrf')
    ? json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' }) : json({}, status))

  await assert.rejects(updateNutritionLog(25, editable), /Check the nutrition date and values/)
  status = 403
  await assert.rejects(deleteNutritionLog(25), /Could not verify this request/)
  status = 404
  await assert.rejects(deleteNutritionLog(25), /no longer available/)
  assert.equal(expired.mock.callCount(), 0)
  status = 401
  await assert.rejects(updateNutritionLog(25, editable), { name: 'AbortError' })
  assert.equal(expired.mock.callCount(), 1)
})
