import assert from 'node:assert/strict'
import test from 'node:test'
import { deleteBodyWeightLog, startTrackerSession, updateBodyWeightLog } from '../src/services/api.js'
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
  assert.deepEqual(writes.map(({ url, options }) => [new URL(url).pathname, options.method]), [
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
  status = 401
  await assert.rejects(updateBodyWeightLog(25, edited), { name: 'AbortError' })
  assert.equal(expired.mock.callCount(), 1)
})
