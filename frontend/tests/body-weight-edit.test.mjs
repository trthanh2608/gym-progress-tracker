import assert from 'node:assert/strict'
import test from 'node:test'
import {
  createBodyWeightLog, deleteBodyWeightLog, startTrackerSession, updateBodyWeightLog,
} from '../src/services/api.js'
import { bodyWeightDraft, validateBodyWeightDraft } from '../src/utils/bodyWeightEdit.js'

const entry = { id: 25, logDate: '2024-02-29', weight: 59.5 }
const edited = { logDate: '2026-11-22', weight: 60.25 }
const json = (data, status = 200) => Response.json(data, { status })

test('body weight drafts preserve decimal values and leave invalid legacy fields blank', () => {
  const draft = bodyWeightDraft(entry)
  assert.deepEqual(draft, { logDate: '2024-02-29', weight: '59.5' })
  assert.deepEqual(validateBodyWeightDraft(draft), { errors: {}, payload: { logDate: entry.logDate, weight: 59.5 } })
  assert.deepEqual(validateBodyWeightDraft(bodyWeightDraft(edited)), { errors: {}, payload: edited })
  for (const weight of [null, NaN, Infinity, 0, -2]) {
    assert.deepEqual(bodyWeightDraft({ logDate: null, weight }), { logDate: '', weight: '' })
  }
})

test('body weight edits require a calendar date and a finite, strictly positive weight', () => {
  const draft = bodyWeightDraft(entry)
  assert.deepEqual(validateBodyWeightDraft({ logDate: '2026-11-20', weight: '72.35' }), {
    errors: {}, payload: { logDate: '2026-11-20', weight: 72.35 },
  })
  assert.deepEqual(validateBodyWeightDraft({ logDate: '2026-11-20', weight: '0.5' }), {
    errors: {}, payload: { logDate: '2026-11-20', weight: 0.5 },
  })
  const undefinedFields = validateBodyWeightDraft({})
  assert.match(undefinedFields.errors.logDate, /required/)
  assert.match(undefinedFields.errors.weight, /required/)
  assert.equal(undefinedFields.payload, null)

  const missing = validateBodyWeightDraft({ logDate: ' ', weight: '' })
  assert.match(missing.errors.logDate, /required/)
  assert.match(missing.errors.weight, /required/)
  assert.equal(missing.payload, null)

  for (const logDate of ['2026-02-29', '2026-04-31', '2026-13-01', '2026-1-02', '2026-11-19T00:00Z']) {
    const result = validateBodyWeightDraft({ ...draft, logDate })
    assert.match(result.errors.logDate, /valid calendar date/)
    assert.equal(result.payload, null)
  }
  for (const weight of ['0', '-0', '-1', 'NaN', 'Infinity', '1e309', '60kg', '0x32']) {
    const result = validateBodyWeightDraft({ ...draft, weight })
    assert.match(result.errors.weight, /finite weight greater than 0/)
    assert.equal(result.payload, null)
  }
})

test('body weight PUT and DELETE use record URLs, session cookies, and a fresh CSRF token', async t => {
  const expired = t.mock.fn()
  t.after(startTrackerSession(expired))
  let csrfCalls = 0
  const writes = []
  t.mock.method(globalThis, 'fetch', async (url, options) => {
    if (url.endsWith('/csrf')) {
      assert.equal(options.credentials, 'include')
      return json({ headerName: 'X-CSRF-TOKEN', token: 'csrf-' + ++csrfCalls })
    }
    writes.push({ url, options })
    return options.method === 'DELETE' ? new Response(null, { status: 204 }) : json({ id: 25, ...edited })
  })

  assert.deepEqual(await updateBodyWeightLog(25, { ...edited, id: 90, userId: 9, user: { id: 9 } }), {
    id: 25, ...edited,
  })
  assert.equal(await deleteBodyWeightLog(25), undefined)
  assert.equal(csrfCalls, 2)
  assert.deepEqual(writes.map(({ url, options }) => [url, options.method]), [
    ['/api/body-weight-logs/25', 'PUT'], ['/api/body-weight-logs/25', 'DELETE'],
  ])
  assert.ok(writes.every(({ options }, index) => options.credentials === 'include' &&
    options.headers.get('X-CSRF-TOKEN') === 'csrf-' + (index + 1)))
  assert.deepEqual(JSON.parse(writes[0].options.body), edited)
  assert.equal(writes[1].options.body, undefined)
  assert.equal(expired.mock.callCount(), 0)
})

test('body weight mutations distinguish validation, forbidden, missing, and expired session responses', async t => {
  const expired = t.mock.fn()
  t.after(startTrackerSession(expired))
  let status = 400
  t.mock.method(globalThis, 'fetch', async url => url.endsWith('/csrf')
    ? json({ headerName: 'X-CSRF-TOKEN', token: 'csrf' }) : json({}, status))

  await assert.rejects(updateBodyWeightLog(25, edited), /Check the body weight date and values/)
  status = 403
  await assert.rejects(deleteBodyWeightLog(25), /Could not verify this request/)
  status = 404
  await assert.rejects(deleteBodyWeightLog(25), /no longer available/)
  assert.equal(expired.mock.callCount(), 0)
  status = 429
  await assert.rejects(updateBodyWeightLog(25, edited), /Please wait a moment/)
  await assert.rejects(deleteBodyWeightLog(25), /Please wait a moment/)
  status = 401
  await assert.rejects(updateBodyWeightLog(25, edited), { name: 'AbortError' })
  assert.equal(expired.mock.callCount(), 1)
})

test('createBodyWeightLog forwards signal, CSRF, handles 400/403/404/409/429/500/TypeError, and expires on 401', async t => {
  const expired = t.mock.fn()
  t.after(startTrackerSession(expired))
  const caller = new AbortController()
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
      return json({ id: 91, ...JSON.parse(options.body) }, 201)
    }
    if (mode === 429) {
      return new Response(JSON.stringify({ retryAfterSeconds: 30 }), {
        status: 429, headers: { 'Content-Type': 'application/json', 'Retry-After': '30' },
      })
    }
    return json({ message: 'internal detail leak' }, mode)
  })

  const created = await createBodyWeightLog({ logDate: '2026-12-07', weight: 72.35 }, { signal: caller.signal })
  assert.deepEqual(created, { id: 91, logDate: '2026-12-07', weight: 72.35 })
  assert.ok(seenSignal instanceof AbortSignal && !seenSignal.aborted)

  for (const [nextMode, pattern] of [
    [400, /Check the body weight date and values/],
    [403, /Could not verify this request/],
    [404, /no longer available/],
    [409, /conflicts with an existing record/],
    [429, /Please wait 30 seconds/],
    [500, /Could not save this body weight entry/],
  ]) {
    mode = nextMode
    await assert.rejects(createBodyWeightLog(edited), (err) => {
      assert.match(err.message, pattern)
      assert.doesNotMatch(err.message, /internal detail leak/)
      return true
    })
  }

  mode = 'offline'
  await assert.rejects(createBodyWeightLog(edited), TypeError)

  const preAborted = new AbortController()
  preAborted.abort()
  await assert.rejects(createBodyWeightLog(edited, { signal: preAborted.signal }), { name: 'AbortError' })

  assert.equal(expired.mock.callCount(), 0)
  mode = 401
  await assert.rejects(createBodyWeightLog(edited), { name: 'AbortError' })
  assert.equal(expired.mock.callCount(), 1)
})
