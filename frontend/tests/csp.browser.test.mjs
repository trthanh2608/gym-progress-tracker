import assert from 'node:assert/strict'
import { execFile } from 'node:child_process'
import { mkdtemp, rm } from 'node:fs/promises'
import { createServer } from 'node:http'
import { tmpdir } from 'node:os'
import { dirname, extname, join, resolve } from 'node:path'
import test from 'node:test'
import { fileURLToPath } from 'node:url'
import { promisify } from 'node:util'
import { build } from 'vite'
import config from '../vite.config.js'
import { chrome } from './support/browser.mjs'
import { PERMISSIONS_POLICY, SPA_CONTENT_SECURITY_POLICY } from '../../backend/demo/private_https_proxy.mjs'

const runBrowser = promisify(execFile)

// Runs inside Chrome as an external 'self' script under strict CSP (no 'unsafe-inline', no 'unsafe-eval').
async function cspScenario() {
  const violations = []
  const errors = []
  document.addEventListener('securitypolicyviolation', (event) => {
    violations.push(`${event.violatedDirective}:${event.blockedURI || event.sample || 'inline'}`)
  })
  window.addEventListener('error', (event) => errors.push(event.message || 'window-error'))
  window.addEventListener('unhandledrejection', (event) => errors.push(String(event.reason)))

  const json = (data, status = 200) => new Response(JSON.stringify(data), {
    status,
    headers: { 'Content-Type': 'application/json' },
  })
  const exercises = [{ id: 1, name: 'Barbell Back Squat', muscleGroup: 'Legs' }]
  const workouts = [{ id: 10, exercise: exercises[0], workoutDate: '2026-11-16' }]
  const sets = [{ id: 100, workoutLogId: 10, setNumber: 1, weight: 60.5, reps: 8 }]

  window.fetch = async (url, options = {}) => {
    const path = new URL(url, window.location.href).pathname
    const method = options.method ?? 'GET'
    if (path === '/api/auth/me') return json({ id: 7, username: 'cspuser', email: 'csp@example.test' })
    if (path === '/api/auth/csrf') return json({ headerName: 'X-CSRF-TOKEN', token: 'csp-csrf-token' })
    if (path === '/api/exercises') return json(exercises)
    if (path === '/api/workout-logs' && method === 'GET') return json(workouts)
    if (path === '/api/workout-logs/history') {
      return json(workouts.map((w) => ({
        ...w,
        sets: sets.filter((s) => s.workoutLogId === w.id),
      })))
    }
    if (path === '/api/body-weight-logs') return json([{ id: 1, logDate: '2026-11-16', weight: 71.5 }])
    if (path === '/api/nutrition-logs') {
      return json([{ id: 1, logDate: '2026-11-16', calories: 2100, protein: 140, carbs: 210, fat: 65 }])
    }
    if (path === '/api/exercises/1/progress') {
      return json(sets.map((s) => ({ date: '2026-11-16', weight: s.weight, reps: s.reps })))
    }
    if (path === '/api/exercise-sets' && method === 'POST') {
      const body = JSON.parse(options.body)
      const created = { id: 101, workoutLogId: body.workoutLogId, setNumber: 2, weight: body.weight, reps: body.reps }
      sets.push(created)
      return json(created)
    }
    throw new Error(`Unexpected API call in CSP scenario: ${method} ${path}`)
  }

  const waitFor = async (predicate, description) => {
    for (let attempt = 0; attempt < 150; attempt++) {
      if (predicate()) return
      await new Promise((r) => setTimeout(r, 20))
    }
    throw new Error('Timed out waiting for ' + description)
  }

  try {
    const nav = async (sectionId, readySelector) => {
      document.querySelector(`.app-nav a[data-section="${sectionId}"]`).click()
      await waitFor(() => document.querySelector(readySelector), `${sectionId} section`)
    }

    await waitFor(() => document.querySelector('.dashboard-section'), 'authenticated overview dashboard')
    await nav('workouts', '.workout-set-row')

    // Confirm bundled CSS stylesheet loaded and styled cards properly without inline <style>.
    const formCard = document.querySelector('.workout-form-card')
    if (!formCard || getComputedStyle(formCard).textAlign !== 'left') {
      throw new Error('Bundled component CSS styles were not applied under strict CSP')
    }
    if (document.querySelectorAll('style').length > 0) {
      throw new Error('Unexpected inline <style> elements present in production DOM')
    }

    // Exercise dialog + chart (including CSSOM dynamic point coordinates) under strict CSP.
    document.querySelector('.workout-item-header button').click()
    await waitFor(() => document.querySelector('.workout-set-dialog'), 'add set dialog')
    const weightInput = document.querySelector('.workout-set-dialog input[name="weight"]')
    const repsInput = document.querySelector('.workout-set-dialog input[name="reps"]')
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(weightInput, '65')
    weightInput.dispatchEvent(new Event('input', { bubbles: true }))
    Object.getOwnPropertyDescriptor(HTMLInputElement.prototype, 'value').set.call(repsInput, '6')
    repsInput.dispatchEvent(new Event('input', { bubbles: true }))
    document.querySelector('.workout-set-dialog .log-action--save').click()
    await waitFor(() => document.querySelectorAll('.workout-set-row').length === 2, '2nd set rendered')

    await nav('progress', '.exercise-item .progress-button')
    document.querySelector('.exercise-item .progress-button').click()
    await waitFor(() => document.querySelector('.exercise-progress__point'), 'progress chart point')

    await nav('nutrition', '.nutrition-form-card')
    await nav('body-weight', '.body-weight-form-card')

    // Yield one frame so any async securitypolicyviolation events flush.
    await new Promise((r) => setTimeout(r, 60))
    if (violations.length > 0) {
      throw new Error('CSP violations observed: ' + violations.join('; '))
    }
    if (errors.length > 0) {
      throw new Error('Runtime errors observed: ' + errors.join('; '))
    }
    document.documentElement.dataset.cspTest = 'pass'
  } catch (err) {
    document.documentElement.dataset.cspTest = 'fail'
    const pre = document.createElement('pre')
    pre.id = 'csp-test-error'
    pre.textContent = err.stack || String(err)
    document.body.append(pre)
  }
}

test('production Vite build runs in Chrome under strict CSP with zero unsafe-inline or unsafe-eval violations',
  { skip: !chrome }, async () => {
    const output = await build({
      ...config({ command: 'build' }),
      configFile: false,
      logLevel: 'silent',
      root: fileURLToPath(new URL('..', import.meta.url)),
      build: { write: false, emptyOutDir: false, copyPublicDir: false },
    })

    const assets = new Map(output.output.map((asset) => [asset.fileName, asset.code ?? asset.source]))
    const mimeTypes = { '.html': 'text/html; charset=utf-8', '.js': 'text/javascript; charset=utf-8', '.css': 'text/css; charset=utf-8', '.png': 'image/png', '.jpg': 'image/jpeg', '.jpeg': 'image/jpeg' }
    const harnessJs = `(${cspScenario.toString()})();`

    const server = createServer((request, response) => {
      const headers = {
        'Content-Security-Policy': SPA_CONTENT_SECURITY_POLICY,
        'Permissions-Policy': PERMISSIONS_POLICY,
        'Referrer-Policy': 'no-referrer',
        'X-Content-Type-Options': 'nosniff',
        'X-Frame-Options': 'DENY',
      }
      if (request.url === '/csp-test-harness.js') {
        response.writeHead(200, { ...headers, 'Content-Type': 'text/javascript; charset=utf-8' })
        response.end(harnessJs)
        return
      }
      const filename = request.url === '/' ? 'index.html' : request.url.slice(1)
      const resource = assets.get(filename)
      if (!resource) {
        response.writeHead(404, headers).end()
        return
      }
      // Inject external 'self' script tag (no inline script!) so strict script-src 'self' is genuinely tested.
      const body = filename === 'index.html'
        ? resource.replace('</body>', '<script type="module" src="/csp-test-harness.js"></script></body>')
        : resource
      response.writeHead(200, { ...headers, 'Content-Type': mimeTypes[extname(filename)] || 'application/octet-stream' })
      response.end(body)
    })

    const temp = resolve(tmpdir())
    const profile = await mkdtemp(join(temp, 'gym-csp-browser-'))
    assert.equal(dirname(resolve(profile)), temp)
    try {
      await new Promise((resolveListen, rejectListen) => {
        server.once('error', rejectListen)
        server.listen(0, '127.0.0.1', resolveListen)
      })
      const args = [
        '--headless', '--disable-background-networking', '--no-first-run', '--disable-gpu',
        '--user-data-dir=' + profile, '--window-size=1100,1000', '--force-dark-mode',
        '--virtual-time-budget=15000', '--dump-dom',
        'http://127.0.0.1:' + server.address().port + '/',
      ]
      if (process.platform === 'linux' && process.getuid?.() === 0) args.unshift('--no-sandbox')
      const { stdout, stderr } = await runBrowser(chrome, args, { timeout: 40_000, maxBuffer: 2_000_000 })
      const failure = stdout.match(/<pre id="csp-test-error">([\s\S]*?)<\/pre>/)?.[1]
      assert.ok(stdout.includes('data-csp-test="pass"'), failure ?? stderr)
    } finally {
      server.close()
      await rm(profile, { recursive: true, force: true, maxRetries: 4 })
    }
  })
