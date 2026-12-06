import assert from 'node:assert/strict'
import http from 'node:http'
import https from 'node:https'
import { readFile } from 'node:fs/promises'
import { resolve } from 'node:path'
import { build } from 'vite'
import { startPrivateHttpsProxy } from '../../backend/demo/private_https_proxy.mjs'

const backendPort = Number(process.env.GYM_API_PORT)
const proxySecret = process.env.GYM_PROXY_SHARED_SECRET ?? ''
const certFile = process.env.GYM_HTTPS_CERT_FILE ?? ''
const keyFile = process.env.GYM_HTTPS_KEY_FILE ?? ''
const caFile = process.env.GYM_HTTPS_CA_FILE ?? ''

assert.ok(Number.isInteger(backendPort) && backendPort >= 1024 && backendPort <= 65535 && backendPort !== 8080,
  'Use backend/demo/run_demo.py --https-rehearsal to start an isolated backend.')
assert.ok(proxySecret.length >= 16, 'Missing GYM_PROXY_SHARED_SECRET.')
assert.ok(certFile && keyFile && caFile, 'Missing ephemeral TLS certificate paths.')

const [cert, key, ca] = await Promise.all([
  readFile(certFile, 'utf8'),
  readFile(keyFile, 'utf8'),
  readFile(caFile, 'utf8'),
])

await build({ logLevel: 'error' })

const proxy = await startPrivateHttpsProxy({
  cert,
  key,
  backendPort,
  distDir: resolve('dist'),
  proxySecret,
  allowedHosts: ['localhost', '127.0.0.1'],
})

function httpsRequest(path, {
  method = 'GET',
  headers = {},
  body = null,
  trustCa = true,
  host = 'localhost',
} = {}) {
  return new Promise((resolveReq, rejectReq) => {
    const payload = body == null ? null : (typeof body === 'string' ? body : JSON.stringify(body))
    const reqHeaders = { ...headers }
    if (payload != null && !reqHeaders['Content-Type']) {
      reqHeaders['Content-Type'] = 'application/json'
    }
    if (payload != null) {
      reqHeaders['Content-Length'] = Buffer.byteLength(payload)
    }

    const req = https.request(
      {
        hostname: '127.0.0.1',
        servername: host,
        port: proxy.port,
        path,
        method,
        headers: { Host: `${host}:${proxy.port}`, ...reqHeaders },
        ca: trustCa ? ca : undefined,
        rejectUnauthorized: true,
        timeout: 15_000,
      },
      (res) => {
        const chunks = []
        res.on('data', (chunk) => chunks.push(chunk))
        res.on('end', () => {
          resolveReq({
            status: res.statusCode,
            headers: res.headers,
            body: Buffer.concat(chunks).toString('utf8'),
          })
        })
      },
    )
    req.on('error', rejectReq)
    req.on('timeout', () => req.destroy(new Error('HTTPS request timed out')))
    if (payload != null) req.write(payload)
    req.end()
  })
}

function directHttpRequest(path, headers = {}) {
  return new Promise((resolveReq, rejectReq) => {
    const req = http.request(
      {
        hostname: '127.0.0.1',
        port: backendPort,
        path,
        method: 'GET',
        headers: { Host: `localhost:${backendPort}`, ...headers },
        timeout: 10_000,
      },
      (res) => {
        const chunks = []
        res.on('data', (chunk) => chunks.push(chunk))
        res.on('end', () => {
          resolveReq({
            status: res.statusCode,
            headers: res.headers,
            body: Buffer.concat(chunks).toString('utf8'),
          })
        })
      },
    )
    req.on('error', rejectReq)
    req.end()
  })
}

function extractSessionCookie(headers) {
  const cookies = headers['set-cookie'] ?? []
  const sessionHeader = cookies.find((c) => c.startsWith('JSESSIONID='))
  assert.ok(sessionHeader, 'Expected JSESSIONID Set-Cookie header')
  assert.ok(sessionHeader.includes('Secure'), 'Session cookie must include Secure attribute')
  assert.ok(sessionHeader.includes('HttpOnly'), 'Session cookie must include HttpOnly attribute')
  assert.ok(/SameSite=Lax/i.test(sessionHeader), 'Session cookie must include SameSite=Lax')
  return sessionHeader.split(';', 1)[0]
}

try {
  // 1. Negative TLS check: without the ephemeral CA, strict verification must reject the cert.
  await assert.rejects(
    httpsRequest('/api/health/live', { trustCa: false }),
    (err) => ['UNABLE_TO_VERIFY_LEAF_SIGNATURE', 'SELF_SIGNED_CERT_IN_CHAIN', 'DEPTH_ZERO_SELF_SIGNED_CERT']
      .includes(err.code),
    'TLS verification must fail when the ephemeral CA is not trusted',
  )
  console.log('PASS strict TLS verification rejects untrusted certificates (no TLS bypass).')

  // 2. Direct backend bypass check: bypassing the private proxy must fail closed with 403.
  const direct = await directHttpRequest('/api/health/live')
  assert.equal(direct.status, 403, 'Direct backend access bypassing trusted proxy must return 403')
  const directSpoof = await directHttpRequest('/api/health/live', {
    'X-Forwarded-For': '203.0.113.9',
    'X-Forwarded-Proto': 'https',
    'X-Forwarded-Host': 'localhost',
    'X-Proxy-Secret': 'wrong-secret-value-0000',
  })
  assert.equal(directSpoof.status, 403, 'Spoofed proxy secret must be rejected with 403')
  console.log('PASS backend refuses direct requests that bypass the verified private proxy.')

  // 3. Same-origin React SPA served over HTTPS with strict CSP & security headers.
  const spa = await httpsRequest('/')
  assert.equal(spa.status, 200)
  assert.match(spa.headers['content-type'] ?? '', /text\/html/)
  assert.ok(spa.body.includes('id="root"'), 'Expected React SPA root element')
  assert.ok(spa.headers['strict-transport-security'], 'Expected HSTS header over HTTPS')
  assert.equal(spa.headers['x-content-type-options'], 'nosniff')
  assert.equal(spa.headers['x-frame-options'], 'DENY')
  assert.equal(spa.headers['referrer-policy'], 'no-referrer')
  assert.ok(spa.headers['permissions-policy']?.includes('camera=()'))
  assert.ok(spa.headers['content-security-policy']?.includes("script-src 'self'"))
  assert.ok(!spa.headers['content-security-policy']?.includes('unsafe-inline'))
  assert.ok(!spa.headers['content-security-policy']?.includes('unsafe-eval'))
  console.log('PASS React production SPA loads over verified local HTTPS with strict CSP and security headers.')

  // 4. Health liveness & readiness over HTTPS (minimal, no secrets, full API security headers).
  for (const healthPath of ['/api/health/live', '/api/health/ready']) {
    const res = await httpsRequest(healthPath)
    assert.equal(res.status, 200, `${healthPath} should return 200`)
    assert.equal(res.headers['cache-control'], 'no-store')
    assert.equal(res.headers['x-content-type-options'], 'nosniff')
    assert.equal(res.headers['x-frame-options'], 'DENY')
    assert.equal(res.headers['referrer-policy'], 'no-referrer')
    assert.ok(res.headers['permissions-policy']?.includes('camera=()'))
    assert.equal(res.headers['content-security-policy'], "default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'")
    assert.ok(res.headers['strict-transport-security'], 'Expected HSTS header on API response over HTTPS')
    assert.deepEqual(JSON.parse(res.body), { status: 'UP' })
    assert.ok(!res.body.toLowerCase().includes('mysql') && !res.body.toLowerCase().includes('jdbc'))
  }
  assert.equal((await httpsRequest('/api/health/live', { method: 'POST' })).status, 403)
  assert.equal((await httpsRequest('/api/health/details')).status, 401)
  assert.equal((await httpsRequest('/actuator/health')).status, 404)
  console.log('PASS /api/health/live and /api/health/ready return minimal UP JSON + API security headers over HTTPS.')

  // 5. Host & X-Forwarded-Host spoofing checks.
  const badHost = await httpsRequest('/api/health/live', { headers: { Host: 'evil.example:443' } })
  assert.equal(badHost.status, 400, 'Untrusted Host header must be rejected with 400')
  const strippedForwardedHost = await httpsRequest('/api/health/live', {
    headers: { 'X-Forwarded-Host': 'evil.example' },
  })
  assert.equal(strippedForwardedHost.status, 200, 'Proxy must strip client-supplied X-Forwarded-Host')
  console.log('PASS untrusted Host rejected and client-supplied X-Forwarded-Host stripped.')

  // 6. Public catalog, unauthenticated guard, CSRF enforcement.
  const catalogRes = await httpsRequest('/api/exercises')
  assert.equal(catalogRes.status, 200)
  const catalog = JSON.parse(catalogRes.body)
  assert.equal(catalog.length, 9)
  const squat = catalog.find((e) => e.name === 'Barbell Back Squat')
  assert.ok(squat)
  assert.equal((await httpsRequest('/api/workout-logs')).status, 401)
  assert.equal((await httpsRequest('/api/auth/login', { method: 'POST', body: {} })).status, 403)

  // 7. Real HTTPS auth lifecycle: CSRF -> register -> login -> rotated Secure cookie -> workout -> logout -> ownership.
  async function getCsrf(cookie = null) {
    const res = await httpsRequest('/api/auth/csrf', { headers: cookie ? { Cookie: cookie } : {} })
    assert.equal(res.status, 200)
    assert.ok(res.headers['strict-transport-security'], 'Spring must emit HSTS when verified proxy sends https')
    const nextCookie = res.headers['set-cookie'] ? extractSessionCookie(res.headers) : cookie
    const data = JSON.parse(res.body)
    return { cookie: nextCookie, headerName: data.headerName, token: data.token }
  }

  const password = 'Only-Synthetic-Https!42'
  const csrfA = await getCsrf()
  const regA = await httpsRequest('/api/auth/register', {
    method: 'POST',
    headers: { Cookie: csrfA.cookie, [csrfA.headerName]: csrfA.token },
    body: { username: 'HttpsFixtureA', email: 'https-a@example.test', password },
  })
  assert.equal(regA.status, 201)

  const loginA = await httpsRequest('/api/auth/login', {
    method: 'POST',
    headers: { Cookie: csrfA.cookie, [csrfA.headerName]: csrfA.token },
    body: { username: 'HttpsFixtureA', password },
  })
  assert.equal(loginA.status, 200)
  const authCookieA = extractSessionCookie(loginA.headers)
  assert.notEqual(authCookieA, csrfA.cookie, 'Login must rotate JSESSIONID')
  assert.equal((await httpsRequest('/api/auth/me', { headers: { Cookie: csrfA.cookie } })).status, 401)
  const meA = await httpsRequest('/api/auth/me', { headers: { Cookie: authCookieA } })
  assert.equal(meA.status, 200)
  assert.equal(JSON.parse(meA.body).username, 'HttpsFixtureA')

  const writeCsrfA = await getCsrf(authCookieA)
  const workoutA = await httpsRequest('/api/workout-logs', {
    method: 'POST',
    headers: { Cookie: authCookieA, [writeCsrfA.headerName]: writeCsrfA.token },
    body: { exerciseId: squat.id, workoutDate: '2026-01-15', weight: 60.5, reps: 6 },
  })
  assert.equal(workoutA.status, 201)
  const workoutAId = JSON.parse(workoutA.body).id

  // Old pre-login CSRF token must be rejected on logout; fresh CSRF succeeds and invalidates cookie.
  assert.equal((await httpsRequest('/api/auth/logout', {
    method: 'POST',
    headers: { Cookie: authCookieA, [csrfA.headerName]: csrfA.token },
  })).status, 403)
  const logoutCsrfA = await getCsrf(authCookieA)
  assert.equal((await httpsRequest('/api/auth/logout', {
    method: 'POST',
    headers: { Cookie: authCookieA, [logoutCsrfA.headerName]: logoutCsrfA.token },
  })).status, 204)
  assert.equal((await httpsRequest('/api/auth/me', { headers: { Cookie: authCookieA } })).status, 401)

  // Account B cannot read Account A's workout.
  const csrfB = await getCsrf()
  assert.equal((await httpsRequest('/api/auth/register', {
    method: 'POST',
    headers: { Cookie: csrfB.cookie, [csrfB.headerName]: csrfB.token },
    body: { username: 'HttpsFixtureB', email: 'https-b@example.test', password },
  })).status, 201)
  const loginB = await httpsRequest('/api/auth/login', {
    method: 'POST',
    headers: { Cookie: csrfB.cookie, [csrfB.headerName]: csrfB.token },
    body: { username: 'HttpsFixtureB', password },
  })
  assert.equal(loginB.status, 200)
  const authCookieB = extractSessionCookie(loginB.headers)
  assert.deepEqual(JSON.parse((await httpsRequest('/api/workout-logs', {
    headers: { Cookie: authCookieB },
  })).body), [])
  assert.equal((await httpsRequest(`/api/workout-logs/${workoutAId}`, {
    headers: { Cookie: authCookieB },
  })).status, 404)
  console.log('PASS HTTPS cookies (Secure/HttpOnly/SameSite=Lax), CSRF, HSTS, rotation, logout, and ownership verified.')

  // 8. Rate limiting over HTTPS with spoofed X-Forwarded-For / Forwarded rotation.
  // Two logins already succeeded (HttpsFixtureA, HttpsFixtureB); default login limit is 10 per 60s.
  const rateCsrf = await getCsrf()
  let hit429 = null
  for (let i = 1; i <= 12; i++) {
    const attempt = await httpsRequest('/api/auth/login', {
      method: 'POST',
      headers: {
        Cookie: rateCsrf.cookie,
        [rateCsrf.headerName]: rateCsrf.token,
        'X-Forwarded-For': `198.51.100.${i}`,
        Forwarded: `for=198.51.100.${i};proto=https`,
      },
      body: { username: `unknown-user-${i}`, password: 'Wrong-Password!99' },
    })
    if (attempt.status === 429) {
      hit429 = attempt
      break
    }
    assert.equal(attempt.status, 401, `Attempt ${i} within limit should return 401, got ${attempt.status}`)
  }
  assert.ok(hit429, 'Expected login rate limit 429 even when rotating spoofed forwarding headers')
  const retryAfter = Number(hit429.headers['retry-after'])
  assert.ok(Number.isInteger(retryAfter) && retryAfter >= 1, 'Expected positive integer Retry-After header')
  const rateBody = JSON.parse(hit429.body)
  assert.equal(rateBody.status, 429)
  assert.equal(rateBody.message, 'Too many requests. Please try again later.')
  assert.ok(!hit429.body.includes('Wrong-Password!99'))
  // CSRF still enforced even while rate-limited.
  assert.equal((await httpsRequest('/api/auth/login', {
    method: 'POST',
    body: { username: 'HttpsFixtureA', password: 'Wrong-Password!99' },
  })).status, 403)
  // Health check unaffected by auth rate limit.
  assert.equal((await httpsRequest('/api/health/ready')).status, 200)
  console.log(`PASS HTTPS login rate limit enforced (429, Retry-After=${retryAfter}s) despite spoofed forwarding headers.`)
} finally {
  await proxy.close()
}
