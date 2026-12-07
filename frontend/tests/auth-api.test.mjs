import assert from 'node:assert/strict'
import test from 'node:test'
import {
  createBodyWeightLog, createNutritionLog, createWorkoutLog, deleteExerciseSet, deleteWorkoutLog,
  getBodyWeightLogs, getCurrentUser, getExerciseProgress, getExercises, getNutritionLogs, getWorkoutHistory,
  login, logout, register, startTrackerSession, updateExerciseSet,
} from '../src/services/api.js'

const base = '/api'
const credentials = { username: '  gymstudent  ', password: ' Synthetic test only! ' }
const publicUser = { id: 42, username: 'gymstudent', email: 'student@example.com' }
const json = (body, status = 200) => new Response(JSON.stringify(body), {
  status, headers: { 'Content-Type': 'application/json' },
})

test('/me treats a normal 401 as signed out without retries', async (t) => {
  const fetch = t.mock.method(globalThis, 'fetch', async () => json({}, 401))
  assert.equal(await getCurrentUser(), null)
  assert.equal(fetch.mock.callCount(), 1)
})

test('/me restores public user details with cookies, cache prevention, and cancellation', async (t) => {
  const controller = new AbortController()
  const fetch = t.mock.method(globalThis, 'fetch', async () => json(publicUser))
  assert.deepEqual(await getCurrentUser({ signal: controller.signal }), publicUser)
  const [url, options] = fetch.mock.calls[0].arguments
  assert.equal(url, `${base}/auth/me`)
  assert.equal(options.credentials, 'include')
  assert.equal(options.cache, 'no-store')
  assert.equal(options.signal, controller.signal)
})

test('/me server failures are not treated as an anonymous session', async (t) => {
  t.mock.method(globalThis, 'fetch', async () => json({}, 503))
  await assert.rejects(getCurrentUser(), /Unable to check your session/)
})

test('login gets CSRF before posting, preserves passwords, and does not assume authentication', async (t) => {
  const fetch = t.mock.method(globalThis, 'fetch', async (url) => url.endsWith('/csrf')
    ? json({ headerName: 'X-CSRF-TOKEN', token: 'before-login' }) : json(publicUser))
  assert.equal(await login({ ...credentials, confirmPassword: 'never-send-confirmation' }), undefined)
  assert.equal(fetch.mock.callCount(), 2)
  const [csrfUrl, csrfOptions] = fetch.mock.calls[0].arguments
  assert.equal(csrfUrl, `${base}/auth/csrf`)
  assert.equal(csrfOptions.credentials, 'include')
  assert.equal(csrfOptions.cache, 'no-store')
  const [url, options] = fetch.mock.calls[1].arguments
  assert.equal(url, `${base}/auth/login`)
  assert.equal(options.method, 'POST')
  assert.equal(options.credentials, 'include')
  assert.equal(options.headers.get('X-CSRF-TOKEN'), 'before-login')
  assert.equal(options.headers.get('Content-Type'), 'application/json')
  const body = JSON.parse(options.body)
  assert.equal(body.username, 'gymstudent')
  assert.ok(body.password === credentials.password, 'Password whitespace must remain unchanged')
  assert.equal(Object.keys(body).length, 2)
})

test('invalid credentials get a generic error without echoing server values', async (t) => {
  t.mock.method(globalThis, 'fetch', async (url) => url.endsWith('/csrf')
    ? json({ headerName: 'X-CSRF-TOKEN', token: 'token' })
    : json({ message: 'untrusted-sensitive-response' }, 401))
  await assert.rejects(login(credentials), { message: 'Invalid username or password.' })
})

test('registration sends only account fields and does not call login or /me', async (t) => {
  const fetch = t.mock.method(globalThis, 'fetch', async (url) => url.endsWith('/csrf')
    ? json({ headerName: 'X-CSRF-TOKEN', token: 'token' }) : json(publicUser, 201))
  await register({ ...credentials, email: ' student@example.com ', confirmPassword: credentials.password })
  assert.equal(fetch.mock.callCount(), 2)
  const [url, options] = fetch.mock.calls[1].arguments
  assert.equal(url, `${base}/auth/register`)
  const body = JSON.parse(options.body)
  assert.equal(body.username, 'gymstudent')
  assert.equal(body.email, 'student@example.com')
  assert.ok(body.password === credentials.password, 'Password must be sent unchanged')
  assert.equal(Object.keys(body).length, 3)
})

for (const message of ['Username is already in use', 'Email is already in use']) {
  test(`registration shows the safe conflict: ${message}`, async (t) => {
    t.mock.method(globalThis, 'fetch', async (url) => url.endsWith('/csrf')
      ? json({ headerName: 'X-CSRF-TOKEN', token: 'token' }) : json({ message }, 409))
    await assert.rejects(register({ ...credentials, email: publicUser.email }), { message })
  })
}

test('registration never displays arbitrary conflict messages', async (t) => {
  t.mock.method(globalThis, 'fetch', async (url) => url.endsWith('/csrf')
    ? json({ headerName: 'X-CSRF-TOKEN', token: 'token' })
    : json({ message: 'untrusted-sensitive-response' }, 409))
  await assert.rejects(register({ ...credentials, email: publicUser.email }), {
    message: 'That username or email is already in use. Please try another.',
  })
})

test('tokens are fetched fresh for login, logout, and the next anonymous registration', async (t) => {
  let generation = 0
  const writes = []
  t.mock.method(globalThis, 'fetch', async (url, options) => {
    if (url.endsWith('/csrf')) return json({ headerName: 'X-CSRF-TOKEN', token: `token-${++generation}` })
    writes.push({ url, token: options.headers.get('X-CSRF-TOKEN'), credentials: options.credentials })
    return url.endsWith('/logout') ? new Response(null, { status: 204 }) : json(publicUser)
  })
  await login(credentials)
  await logout()
  await register({ ...credentials, email: publicUser.email })
  assert.deepEqual(writes.map((write) => write.token), ['token-1', 'token-2', 'token-3'])
  assert.ok(writes.every((write) => write.credentials === 'include'))
})

test('CSRF retrieval failure prevents the write', async (t) => {
  const fetch = t.mock.method(globalThis, 'fetch', async () => json({}, 503))
  await assert.rejects(login(credentials), /Unable to retrieve the security token/)
  assert.equal(fetch.mock.callCount(), 1)
})

test('a rejected write is not automatically replayed', async (t) => {
  const fetch = t.mock.method(globalThis, 'fetch', async (url) => url.endsWith('/csrf')
    ? json({ headerName: 'X-CSRF-TOKEN', token: 'token' }) : json({}, 403))
  await assert.rejects(logout(), /Your session could not be verified/)
  assert.equal(fetch.mock.callCount(), 2)
})

test('existing API 401 errors do not initiate logout or authentication requests', async (t) => {
  const fetch = t.mock.method(globalThis, 'fetch', async () => json({}, 401))
  await assert.rejects(getExercises(), /Failed to fetch exercises: 401/)
  assert.equal(fetch.mock.callCount(), 1)
  assert.equal(fetch.mock.calls[0].arguments[0], `${base}/exercises`)
})

test('existing workout, set, nutrition, and weight writes retain their payloads and CSRF', async (t) => {
  const writes = []
  t.mock.method(globalThis, 'fetch', async (url, options) => {
    if (url.endsWith('/csrf')) return json({ headerName: 'X-CSRF-TOKEN', token: 'fresh-token' })
    writes.push({ url, options })
    return options.method === 'DELETE' ? new Response(null, { status: 204 }) : json({ id: 1 })
  })
  await createWorkoutLog({ exerciseId: 2, weight: 23.5, reps: 8 })
  await updateExerciseSet(50, { weight: 25.5, reps: 9 })
  await deleteExerciseSet(50)
  await createNutritionLog({ calories: 2100 })
  await createBodyWeightLog({ weight: 72.5 })
  assert.deepEqual(writes.map(({ url, options }) => [url.replace(base, ''), options.method]), [
    ['/workout-logs', 'POST'], ['/exercise-sets/50', 'PUT'], ['/exercise-sets/50', 'DELETE'],
    ['/nutrition-logs', 'POST'], ['/body-weight-logs', 'POST'],
  ])
  assert.ok(writes.every(({ options }) => options.credentials === 'include'
    && options.headers.get('X-CSRF-TOKEN') === 'fresh-token'))
  assert.deepEqual(JSON.parse(writes[0].options.body), { exerciseId: 2, weight: 23.5, reps: 8 })
  assert.deepEqual(JSON.parse(writes[1].options.body), { weight: 25.5, reps: 9 })
  assert.deepEqual(JSON.parse(writes[3].options.body), { calories: 2100 })
  assert.deepEqual(JSON.parse(writes[4].options.body), { weight: 72.5 })
})

function deferredResponse() {
  let resolve
  const promise = new Promise(complete => { resolve = complete })
  return { promise, resolve }
}

test('simultaneous private 401 responses expire the current tracker once and abort all its requests', async (t) => {
  const expired = t.mock.fn()
  t.after(startTrackerSession(expired))
  const fetch = t.mock.method(globalThis, 'fetch', async () => json({}, 401))
  const checks = [getWorkoutHistory(), getBodyWeightLogs(), getNutritionLogs()]

  const results = await Promise.allSettled(checks)
  assert.ok(results.every(result => result.status === 'rejected' && result.reason.name === 'AbortError'))
  assert.equal(expired.mock.callCount(), 1)
  assert.equal(fetch.mock.callCount(), 3)
  assert.ok(fetch.mock.calls.every(call => call.arguments[1].signal.aborted))
})

test('a private write gets a fresh CSRF token and a 401 still expires the tracker', async (t) => {
  const expired = t.mock.fn()
  t.after(startTrackerSession(expired))
  const fetch = t.mock.method(globalThis, 'fetch', async url => url.endsWith('/csrf')
    ? json({ headerName: 'X-CSRF-TOKEN', token: 'test-token' })
    : json({}, 401))

  await assert.rejects(updateExerciseSet(50, { weight: 23.5, reps: 8, setNumber: 1 }), { name: 'AbortError' })
  assert.equal(expired.mock.callCount(), 1)
  assert.equal(fetch.mock.callCount(), 2)
  assert.equal(fetch.mock.calls[1].arguments[1].headers.get('X-CSRF-TOKEN'), 'test-token')
})

test('login, registration, /me, and public catalog failures never emit tracker expiry', async (t) => {
  const expired = t.mock.fn()
  t.after(startTrackerSession(expired))
  t.mock.method(globalThis, 'fetch', async url => url.endsWith('/csrf')
    ? json({ headerName: 'X-CSRF-TOKEN', token: 'test-token' })
    : json({}, 401))

  await assert.rejects(login(credentials), { message: 'Invalid username or password.' })
  await assert.rejects(register({ ...credentials, email: publicUser.email }), /Unable to create your account/)
  assert.equal(await getCurrentUser(), null)
  await assert.rejects(getExercises(), /Failed to fetch exercises: 401/)
  assert.equal(expired.mock.callCount(), 0)
})

test('private CSRF failures and temporary network failures leave the current tracker active', async (t) => {
  const expired = t.mock.fn()
  t.after(startTrackerSession(expired))
  const fetch = t.mock.method(globalThis, 'fetch', async (url, options) => {
    if (url.endsWith('/csrf')) return json({ headerName: 'X-CSRF-TOKEN', token: 'test-token' })
    if (options.method === 'POST') return json({ message: 'Access denied or invalid CSRF token' }, 403)
    if (url.endsWith('/nutrition-logs')) throw new TypeError('Network unavailable')
    return json([{ weight: 71 }])
  })

  await assert.rejects(createBodyWeightLog({ weight: 70 }), /Could not verify this request/)
  await assert.rejects(getNutritionLogs(), /Network unavailable/)
  assert.deepEqual(await getBodyWeightLogs(), [{ weight: 71 }])
  assert.equal(expired.mock.callCount(), 0)
  assert.ok(fetch.mock.calls.every(call => !call.arguments[1].signal.aborted))
  assert.ok(fetch.mock.calls.every(call => call.arguments[1].cache === 'no-store'))
})

test('a late success after sign-out is discarded even if fetch ignores cancellation', async (t) => {
  const expired = t.mock.fn()
  const stop = startTrackerSession(expired)
  t.after(stop)
  const oldRead = deferredResponse()
  const fetch = t.mock.method(globalThis, 'fetch', () => oldRead.promise)
  const request = getWorkoutHistory()
  stop()
  oldRead.resolve(json([{ id: 'old-account-workout' }]))

  await assert.rejects(request, { name: 'AbortError' })
  assert.equal(fetch.mock.calls[0].arguments[1].signal.aborted, true)
  assert.equal(expired.mock.callCount(), 0)
})

test('neither an old 401 nor a delayed JSON body can affect the next tracker session', async (t) => {
  const previousExpired = t.mock.fn()
  const currentExpired = t.mock.fn()
  const stopPrevious = startTrackerSession(previousExpired)
  t.after(stopPrevious)
  const old401 = deferredResponse()
  const oldBody = deferredResponse()
  const parsing = deferredResponse()
  let pendingCalls = 0
  t.mock.method(globalThis, 'fetch', () => {
    if (pendingCalls++ === 0) return old401.promise
    if (pendingCalls === 2) return Promise.resolve({
      ok: true, json: () => { parsing.resolve(); return oldBody.promise },
    })
    return Promise.resolve(json([{ weight: 88 }]))
  })

  const previousRead = getNutritionLogs()
  const previousBody = getBodyWeightLogs()
  await parsing.promise
  t.after(startTrackerSession(currentExpired))
  stopPrevious()
  assert.deepEqual(await getBodyWeightLogs(), [{ weight: 88 }])
  old401.resolve(json({}, 401))
  oldBody.resolve([{ weight: 57 }])
  await assert.rejects(previousRead, { name: 'AbortError' })
  await assert.rejects(previousBody, { name: 'AbortError' })
  assert.equal(previousExpired.mock.callCount(), 0)
  assert.equal(currentExpired.mock.callCount(), 0)
})

test('a signed-out session never sends a mutation waiting for its CSRF token', async (t) => {
  const stop = startTrackerSession(t.mock.fn())
  t.after(stop)
  const token = deferredResponse()
  const fetch = t.mock.method(globalThis, 'fetch', () => token.promise)
  const request = createWorkoutLog({ weight: 23.5, reps: 8 })
  stop()
  token.resolve(json({ headerName: 'X-CSRF-TOKEN', token: 'old-token' }))

  await assert.rejects(request, { name: 'AbortError' })
  assert.equal(fetch.mock.callCount(), 1)
  assert.equal(fetch.mock.calls[0].arguments[0], base + '/auth/csrf')
})

test('cancelling a progress chart request leaves the tracker active', async (t) => {
  const expired = t.mock.fn()
  t.after(startTrackerSession(expired))
  const caller = new AbortController()
  const cancelled = deferredResponse()
  const fetch = t.mock.method(globalThis, 'fetch', url => url.endsWith('/progress')
    ? cancelled.promise
    : Promise.resolve(json([{ calories: 1800 }])))

  const progress = getExerciseProgress(1, { signal: caller.signal })
  caller.abort()
  cancelled.resolve(json({}, 401))
  await assert.rejects(progress, { name: 'AbortError' })
  assert.deepEqual(await getNutritionLogs(), [{ calories: 1800 }])
  assert.equal(fetch.mock.calls[0].arguments[1].signal.aborted, true)
  assert.equal(expired.mock.callCount(), 0)
})

const rateLimited = (headers = {}, body = { message: 'untrusted-detail' }) => new Response(JSON.stringify(body), {
  status: 429,
  headers: { 'Content-Type': 'application/json', ...headers },
})

test('login 429 displays Retry-After cleanly, never echoes server text, and never retries', async (t) => {
  const expired = t.mock.fn()
  t.after(startTrackerSession(expired))
  const fetch = t.mock.method(globalThis, 'fetch', async (url) => url.endsWith('/csrf')
    ? json({ headerName: 'X-CSRF-TOKEN', token: 'token' })
    : rateLimited({ 'Retry-After': '45' }, { message: 'internal-secret-detail' }))

  await assert.rejects(login(credentials), {
    message: 'Too many sign-in attempts. Please wait 45 seconds and try again.',
  })
  assert.equal(fetch.mock.callCount(), 2)
  assert.equal(expired.mock.callCount(), 0)
})

test('login 429 formats singular second, minutes, and safe fallback without Retry-After', async (t) => {
  let step = 0
  t.mock.method(globalThis, 'fetch', async (url) => {
    if (url.endsWith('/csrf')) return json({ headerName: 'X-CSRF-TOKEN', token: 'token' })
    step++
    if (step === 1) return rateLimited({ 'Retry-After': '1' })
    if (step === 2) return rateLimited({ 'Retry-After': '120' })
    if (step === 3) return rateLimited({}, { retryAfterSeconds: 30, message: 'untrusted' })
    return rateLimited({ 'Retry-After': 'not-a-valid-header' }, { message: 'untrusted' })
  })

  await assert.rejects(login(credentials), {
    message: 'Too many sign-in attempts. Please wait 1 second and try again.',
  })
  await assert.rejects(login(credentials), {
    message: 'Too many sign-in attempts. Please wait about 2 minutes and try again.',
  })
  await assert.rejects(login(credentials), {
    message: 'Too many sign-in attempts. Please wait 30 seconds and try again.',
  })
  await assert.rejects(login(credentials), {
    message: 'Too many sign-in attempts. Please wait a moment and try again.',
  })
})

test('registration 429 displays understandable retry message without retrying', async (t) => {
  const fetch = t.mock.method(globalThis, 'fetch', async (url) => url.endsWith('/csrf')
    ? json({ headerName: 'X-CSRF-TOKEN', token: 'token' })
    : rateLimited({ 'Retry-After': '900' }))

  await assert.rejects(register({ ...credentials, email: publicUser.email }), {
    message: 'Too many registration attempts. Please wait about 15 minutes and try again.',
  })
  assert.equal(fetch.mock.callCount(), 2)
})

test('CSRF 429 stops the write and reports safe retry guidance without retrying', async (t) => {
  const fetch = t.mock.method(globalThis, 'fetch', async () => rateLimited({ 'Retry-After': '25' }))
  await assert.rejects(login(credentials), {
    message: 'Too many requests. Please wait 25 seconds and try again.',
  })
  assert.equal(fetch.mock.callCount(), 1)
})

test('malformed CSRF payload fails safely without posting credentials', async (t) => {
  const fetch = t.mock.method(globalThis, 'fetch', async () => json({ unexpected: true }))
  await assert.rejects(login(credentials), /Unable to retrieve the security token/)
  assert.equal(fetch.mock.callCount(), 1)
})

test('deleteWorkoutLog obtains fresh CSRF, includes credentials, and handles 204/403/404/409/network errors without retrying', async (t) => {
  let step = 0
  const calls = []
  const fetch = t.mock.method(globalThis, 'fetch', async (url, options) => {
    if (url.endsWith('/csrf')) return json({ headerName: 'X-CSRF-TOKEN', token: `csrf-${++step}` })
    calls.push({ url, options })
    if (calls.length === 1) return new Response(null, { status: 204 })
    if (calls.length === 2) return json({}, 403)
    if (calls.length === 3) return json({ message: 'Workout log not found' }, 404)
    if (calls.length === 4) return json({ message: 'Workout cannot be deleted while dependent records exist' }, 409)
    throw new TypeError('Network down')
  })

  assert.equal(await deleteWorkoutLog(10), undefined)
  assert.equal(calls[0].url, `${base}/workout-logs/10`)
  assert.equal(calls[0].options.method, 'DELETE')
  assert.equal(calls[0].options.credentials, 'include')
  assert.equal(calls[0].options.headers.get('X-CSRF-TOKEN'), 'csrf-1')

  await assert.rejects(deleteWorkoutLog(10), /Could not verify this request/)
  await assert.rejects(deleteWorkoutLog(10), /This workout is no longer available/)
  await assert.rejects(deleteWorkoutLog(10), /still contains sets/)
  await assert.rejects(deleteWorkoutLog(10), TypeError)
  assert.equal(fetch.mock.callCount(), 10)
})

test('deleteWorkoutLog 401 expires the active tracker once and ignores stale responses after session switch', async (t) => {
  const oldExpired = t.mock.fn()
  const newExpired = t.mock.fn()
  const stopOld = startTrackerSession(oldExpired)
  t.after(stopOld)
  const startedDelete = deferredResponse()
  const deferredDelete = deferredResponse()
  let calls = 0
  t.mock.method(globalThis, 'fetch', (url) => {
    if (url.endsWith('/csrf')) return json({ headerName: 'X-CSRF-TOKEN', token: 'tok' })
    calls++
    if (calls === 1) {
      startedDelete.resolve()
      return deferredDelete.promise
    }
    return Promise.resolve(json({}, 401))
  })

  const pendingDelete = deleteWorkoutLog(10)
  await startedDelete.promise
  const stopNew = startTrackerSession(newExpired)
  t.after(stopNew)
  stopOld()
  deferredDelete.resolve(new Response(null, { status: 204 }))
  await assert.rejects(pendingDelete, { name: 'AbortError' })
  assert.equal(oldExpired.mock.callCount(), 0)
  assert.equal(newExpired.mock.callCount(), 0)

  await assert.rejects(deleteWorkoutLog(10), { name: 'AbortError' })
  assert.equal(newExpired.mock.callCount(), 1)
})
