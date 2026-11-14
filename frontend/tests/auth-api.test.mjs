import assert from 'node:assert/strict'
import test from 'node:test'
import {
  createBodyWeightLog, createNutritionLog, createWorkoutLog, deleteExerciseSet,
  getCurrentUser, getExercises, login, logout, register, updateExerciseSet,
} from '../src/services/api.js'

const base = 'http://localhost:8080/api'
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
