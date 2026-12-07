import assert from 'node:assert/strict'
import test from 'node:test'
import {
  createNutritionLog, deleteNutritionLog, startTrackerSession, updateNutritionLog,
} from '../src/services/api.js'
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
  assert.deepEqual(requests.map(({ url, options }) => [url, options.method]), [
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
  status = 429
  await assert.rejects(updateNutritionLog(25, editable), /Please wait a moment/)
  await assert.rejects(deleteNutritionLog(25), /Please wait a moment/)
  status = 401
  await assert.rejects(updateNutritionLog(25, editable), { name: 'AbortError' })
  assert.equal(expired.mock.callCount(), 1)
})

test('createNutritionLog forwards signal, preserves zeros, handles 400/403/404/409/429/500/TypeError, and expires on 401', async t => {
  const expired = t.mock.fn()
  t.after(startTrackerSession(expired))
  const caller = new AbortController()
  const zeroEntry = { logDate: '2026-12-07', calories: 2154.75, protein: 123.25, carbs: 0, fat: 56.75 }
  let mode = 'ok'
  let seenSignal
  let csrfCalls = 0

  t.mock.method(globalThis, 'fetch', async (url, options) => {
    if (url.endsWith('/csrf')) {
      return json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-' + ++csrfCalls })
    }
    seenSignal = options.signal
    if (mode === 'offline') throw new TypeError('Offline')
    if (mode === 'ok') {
      assert.equal(options.method, 'POST')
      assert.equal(options.credentials, 'include')
      assert.equal(options.headers.get('X-CSRF-TOKEN'), 'csrf-1')
      return json({ id: 92, ...JSON.parse(options.body) })
    }
    if (mode === 429) {
      return new Response(JSON.stringify({ retryAfterSeconds: 45 }), {
        status: 429, headers: { 'Content-Type': 'application/json', 'Retry-After': '45' },
      })
    }
    return json({ message: 'internal detail leak' }, mode)
  })

  const created = await createNutritionLog(zeroEntry, { signal: caller.signal })
  assert.deepEqual(created, { id: 92, ...zeroEntry })
  assert.ok(seenSignal instanceof AbortSignal && !seenSignal.aborted)

  for (const [nextMode, pattern] of [
    [400, /Check the nutrition date and values/],
    [403, /Could not verify this request/],
    [404, /no longer available/],
    [409, /conflicts with an existing record/],
    [429, /Please wait 45 seconds/],
    [500, /Could not save this nutrition entry/],
  ]) {
    mode = nextMode
    await assert.rejects(createNutritionLog(editable), (err) => {
      assert.match(err.message, pattern)
      assert.doesNotMatch(err.message, /internal detail leak/)
      return true
    })
  }

  mode = 'offline'
  await assert.rejects(createNutritionLog(editable), TypeError)

  const preAborted = new AbortController()
  preAborted.abort()
  await assert.rejects(createNutritionLog(editable, { signal: preAborted.signal }), { name: 'AbortError' })

  assert.equal(expired.mock.callCount(), 0)
  mode = 401
  await assert.rejects(createNutritionLog(editable), { name: 'AbortError' })
  assert.equal(expired.mock.callCount(), 1)
})
