import assert from 'node:assert/strict'
import { execFile } from 'node:child_process'
import { existsSync } from 'node:fs'
import { mkdtemp, rm } from 'node:fs/promises'
import { createServer } from 'node:http'
import { tmpdir } from 'node:os'
import { dirname, extname, join, resolve } from 'node:path'
import { fileURLToPath } from 'node:url'
import { promisify } from 'node:util'
import { build } from 'vite'
import config from '../../vite.config.js'

const runBrowser = promisify(execFile)
export const chrome = [
  process.env.CHROME_BIN,
  'C:/Program Files/Google/Chrome/Application/chrome.exe',
  'C:/Program Files (x86)/Microsoft/Edge/Application/msedge.exe',
  '/usr/bin/chromium',
  '/usr/bin/chromium-browser',
  '/usr/bin/google-chrome',
  '/Applications/Google Chrome.app/Contents/MacOS/Google Chrome',
].find(path => path && existsSync(path))

let bundle

async function reportScenario(scenario, argument) {
  try {
    await scenario(argument)
    document.documentElement.dataset.browserTest = 'pass'
  } catch (error) {
    document.documentElement.dataset.browserTest = 'fail'
    const report = document.createElement('pre')
    report.id = 'browser-test-error'
    report.textContent = error.stack
    document.body.append(report)
  }
}

export async function runBrowserScenario(scenario, argument = null, { colorScheme = 'dark' } = {}) {
  bundle ??= build({
    ...config({ command: 'build' }), configFile: false, logLevel: 'silent',
    root: fileURLToPath(new URL('../../', import.meta.url)),
    build: { write: false, emptyOutDir: false, copyPublicDir: false },
  })
  const output = await bundle
  const assets = new Map(output.output.map(asset => [asset.fileName, asset.code ?? asset.source]))
  const script = '<script>(' + reportScenario.toString() + ')(' + scenario.toString() +
    ',' + JSON.stringify(argument) + ')</script>'
  const mimeTypes = { '.html': 'text/html', '.js': 'text/javascript', '.css': 'text/css', '.png': 'image/png', '.jpg': 'image/jpeg', '.jpeg': 'image/jpeg' }
  const server = createServer((request, response) => {
    const filename = request.url === '/' ? 'index.html' : request.url.slice(1)
    const resource = assets.get(filename)
    if (!resource) return response.writeHead(404).end()
    const body = filename === 'index.html' ? resource.replace('<head>', '<head>' + script) : resource
    response.writeHead(200, { 'Content-Type': mimeTypes[extname(filename)] }).end(body)
  })

  const temp = resolve(tmpdir())
  const profile = await mkdtemp(join(temp, 'gym-progress-browser-'))
  assert.equal(dirname(resolve(profile)), temp)
  try {
    await new Promise((resolve, reject) => {
      server.once('error', reject)
      server.listen(0, '127.0.0.1', resolve)
    })
    const args = [
      '--headless', '--disable-background-networking', '--no-first-run', '--disable-gpu',
      '--user-data-dir=' + profile, '--window-size=1100,1000',
      ...(colorScheme === 'dark' ? ['--force-dark-mode'] : ['--blink-settings=preferredColorScheme=1']),
      '--virtual-time-budget=15000', '--dump-dom',
      'http://127.0.0.1:' + server.address().port + '/',
    ]
    if (process.env.GYM_PROGRESS_CHROME_NO_SANDBOX === '1' ||
        (process.platform === 'linux' && process.getuid?.() === 0)) args.unshift('--no-sandbox')
    const { stdout, stderr } = await runBrowser(chrome, args, { timeout: 40_000, maxBuffer: 2_000_000 })
    const failure = stdout.match(/<pre id="browser-test-error">([\s\S]*?)<\/pre>/)?.[1]
    assert.ok(stdout.includes('data-browser-test="pass"'), failure ?? stderr)
  } finally {
    server.close()
    await rm(profile, { recursive: true, force: true, maxRetries: 4 })
  }
}
