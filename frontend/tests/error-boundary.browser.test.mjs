import test from 'node:test'
import { chrome, runBrowserScenario } from './support/browser.mjs'

async function normalRenderScenario() {
  const check = (condition, message) => { if (!condition) throw new Error(message) }
  const waitFor = async (predicate, description) => {
    for (let attempt = 0; attempt < 150; attempt++) {
      if (predicate()) return
      await new Promise((resolve) => setTimeout(resolve, 20))
    }
    throw new Error('Timed out waiting for ' + description)
  }

  window.fetch = async (url) => {
    const path = new URL(url, window.location.href).pathname
    if (path === '/api/auth/me') {
      return new Response(JSON.stringify({}), {
        status: 401,
        headers: { 'Content-Type': 'application/json' },
      })
    }
    throw new Error('Unexpected fetch: ' + path)
  }

  await waitFor(() => document.querySelector('#login-title'), 'login title')
  check(!document.querySelector('.error-boundary-card'), 'ErrorBoundary fallback must not render on normal load')
}

async function errorCatchAndReloadScenario() {
  const check = (condition, message) => { if (!condition) throw new Error(message) }
  const waitFor = async (predicate, description) => {
    for (let attempt = 0; attempt < 150; attempt++) {
      if (predicate()) return
      await new Promise((resolve) => setTimeout(resolve, 20))
    }
    throw new Error('Timed out waiting for ' + description)
  }

  if (window.sessionStorage.getItem('eb_reloaded') === '1') {
    window.sessionStorage.removeItem('eb_reloaded')
    window.fetch = async (url) => {
      const path = new URL(url, window.location.href).pathname
      if (path === '/api/auth/me') {
        return new Response(JSON.stringify({}), {
          status: 401,
          headers: { 'Content-Type': 'application/json' },
        })
      }
      throw new Error('Unexpected fetch after reload: ' + path)
    }

    await waitFor(() => document.querySelector('#login-title'), 'recovered login title after reload')
    check(!document.querySelector('.error-boundary-card'), 'Fallback must clear after clean reload')
    return
  }

  const loggedErrors = []
  const originalConsoleError = console.error
  console.error = (...args) => {
    loggedErrors.push(args.map(String).join(' '))
  }

  try {
    let idReads = 0
    window.fetch = async (url) => {
      const path = new URL(url, window.location.href).pathname
      if (path === '/api/auth/me') {
        return {
          ok: true,
          status: 200,
          async json() {
            return {
              // Return a valid ID for /me contract validation, then throw during <Tracker> render.
              get id() {
                if (++idReads === 1) return 11
                throw new Error('Sensitive token xyz-secret-987')
              },
              username: 'alice',
            }
          },
        }
      }
      throw new Error('Unexpected fetch: ' + path)
    }

    await waitFor(() => document.querySelector('.error-boundary-card[role="alert"]'), 'ErrorBoundary fallback card')

    const title = document.querySelector('#error-boundary-title')
    const button = document.querySelector('.error-boundary-action')
    check(title?.textContent?.trim() === 'Something went wrong', 'Expected sanitized ErrorBoundary heading')
    check(button?.textContent?.trim() === 'Reload page', 'Expected Reload page button')
    check(button.getBoundingClientRect().height >= 44, 'Reload button must meet 44px touch target height')

    const bodyText = document.body.textContent ?? ''
    check(!bodyText.includes('Sensitive token'), 'Fallback UI must not expose error message')
    check(!bodyText.includes('xyz-secret-987'), 'Fallback UI must not expose secret values')

    const root = document.querySelector('#root')
    root.style.width = '320px'
    await new Promise((resolve) => setTimeout(resolve, 40))
    check(root.scrollWidth <= root.clientWidth, 'Fallback card must not overflow 320px viewport')

    check(
      loggedErrors.some((entry) => entry.includes('Application render error:') && !entry.includes('xyz-secret-987')),
      'ErrorBoundary should log sanitized error name without message details',
    )

    // Trigger genuine browser reload and hold completion on this pre-reload document.
    window.sessionStorage.setItem('eb_reloaded', '1')
    button.click()
    await new Promise((resolve) => setTimeout(resolve, 10_000))
    throw new Error('Reload did not navigate before timeout')
  } finally {
    console.error = originalConsoleError
  }
}

test('browser ErrorBoundary leaves normal rendering unaffected', { skip: !chrome }, async () => {
  await runBrowserScenario(normalRenderScenario)
})

test('browser ErrorBoundary catches render error, hides details, and recovers via reload', { skip: !chrome }, async () => {
  await runBrowserScenario(errorCatchAndReloadScenario)
})
