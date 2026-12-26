# Gym Progress Tracker — Frontend

The React and Vite single-page application (SPA) for Gym Progress Tracker.

---

## Project Overview

This frontend provides a session-gated tracker interface with five hash-routed views (`#overview`, `#workouts`, `#nutrition`, `#body-weight`, and `#progress`). After signing in, `Tracker` inside `src/App.jsx` loads shared user collections (`exercises`, `workouts`, `workoutHistory`, `bodyWeights`, and `nutrition`) through `src/hooks/useTrackerCollection.js` and derives KPI cards, trend charts, and daily summaries on the client without redundant API fetches during tab switching.

All API communication goes through `src/services/api.js` against relative `/api` endpoints backed by the Spring Boot application using `HttpSession` cookies (`JSESSIONID`) and `X-CSRF-TOKEN` headers.

```text
frontend/
├── public/                 # Static SVG icon assets
├── src/
│   ├── components/         # UI forms, histories, dialogs, charts, and co-located CSS
│   ├── hooks/              # Shared collection fetch and refresh hook (useTrackerCollection.js)
│   ├── services/           # Fetch, cookie/CSRF, 401 expiry, and 429 retry-after client (api.js)
│   ├── utils/              # Date, validation, aggregation, chart, and navigation helpers
│   ├── App.jsx             # Session gate and main Tracker shell
│   ├── index.css           # Global design tokens (light/dark) and base styles
│   └── main.jsx            # Application entry point
├── tests/                  # Unit, validation, mocked-API, and headless browser tests
├── eslint.config.js        # ESLint 10 flat configuration
├── index.html              # HTML shell
├── package.json            # Dependencies and npm scripts
└── vite.config.js          # Vite config and local /api dev proxy
```

---

## Technology Stack

- **UI Library**: React `^19.2.8` and React DOM `^19.2.8`
- **Build Tool**: Vite `^8.3.0` with `@vitejs/plugin-react` `^6.1.1`
- **Language**: JavaScript / JSX (`"type": "module"` ES modules; TypeScript is not used, and there are zero external routing, global state, or chart library dependencies)
- **Styling & Assets**: Co-located plain CSS stylesheets built on Kinetic Athletic dark/light CSS custom properties in `src/index.css` (`prefers-color-scheme` + `ThemeToggle` **Auto / Dark / Light** preference), plus 9 bundled same-origin anatomical exercise illustrations in `src/assets/exercises/`
- **Linting**: ESLint `^10.10.0` using flat config (`eslint.config.js` with `@eslint/js`, `eslint-plugin-react-hooks`, `eslint-plugin-react-refresh`, and `globals`)
- **Testing**: Node.js built-in test runner (`node --test`) for unit/mocked-API tests and headless Chrome/Edge browser scenarios (`tests/support/browser.mjs`)

---

## Prerequisites

- **Node.js**: Version `24` (matches [`.github/workflows/ci.yml`](../.github/workflows/ci.yml) and satisfies `vite` and `eslint` engine requirements)
- **npm**: Bundled with Node.js (uses `package-lock.json`)
- **Backend API**: Running Spring Boot server (default port `8080`) for interactive `npm run dev` usage (**not** required for `npm run lint`, `npm test`, or `npm run build`)
- **Browser (for headless UI tests)**: Google Chrome or Microsoft Edge installed locally (or pointed to via `CHROME_BIN`); without a detected browser executable, headless browser tests are skipped by `node:test`

---

## Installation

From the repository root in **Windows PowerShell**:

```powershell
Set-Location frontend
npm.cmd ci
```

*(On macOS/Linux shells: `cd frontend && npm ci`.)*

---

## Environment Configuration

The frontend source does **not** use `VITE_*` build-time environment variables and makes all API requests to relative `API_BASE_URL = '/api'` (`src/services/api.js`). Only the following tooling/test variables are read:

| Variable | Where Read | Default | Purpose |
| --- | --- | --- | --- |
| `GYM_API_PORT` | `vite.config.js` | `8080` | Local backend port (`1024`–`65535`) targeted by Vite's dev `/api` proxy. Ignored during `vite build`. |
| `CHROME_BIN` | `tests/support/browser.mjs` | Auto-detected | Optional explicit path to Chrome, Chromium, or Edge for headless browser tests. |
| `GYM_PROGRESS_CHROME_NO_SANDBOX` | `tests/support/browser.mjs` | Unset | Must equal `1` to add `--no-sandbox` for suites using `runBrowserScenario` in `tests/support/browser.mjs`. Does **not** affect `tests/csp.browser.test.mjs` (which adds `--no-sandbox` only when running as Linux root, `process.getuid?.() === 0`). |

---

## Development

Start the Vite development server from `frontend/`:

```powershell
Set-Location frontend
npm.cmd run dev
```

- **Default local URL**: `http://localhost:5173`
- **API proxying**: During `npm run dev`, [`vite.config.js`](vite.config.js) proxies every request matching `^/api(?:/|$)` to `http://127.0.0.1:${GYM_API_PORT:-8080}`. Keep the browser on `http://localhost:5173` rather than mixing `localhost` and `127.0.0.1` so `JSESSIONID` session cookies remain same-origin.

---

## Available Scripts

Defined in [`package.json`](package.json) (run from `frontend/`):

| Script | Command (`npm.cmd ...`) | Purpose |
| --- | --- | --- |
| `dev` | `npm.cmd run dev` | Starts Vite dev server with HMR and the local `/api` proxy. |
| `build` | `npm.cmd run build` | Builds the static production bundle into `frontend/dist/`. |
| `lint` | `npm.cmd run lint` | Runs ESLint across all `.js`/`.jsx` files (ignoring `dist/`). |
| `test` | `npm.cmd test` | Runs `node --test tests/*.test.mjs` (unit + headless browser suites). |
| `preview` | `npm.cmd run preview` | Serves the built `frontend/dist/` bundle locally without the dev `/api` proxy. |

---

## Testing

The test suite uses Node's built-in `node:test` runner and runs completely standalone against mocked `fetch` handlers and temporary browser profiles (no running backend or MySQL database is required):

```powershell
Set-Location frontend
npm.cmd run lint
npm.cmd test
npm.cmd run build
```

- Run `npm test` and `npm run build` **sequentially** (not concurrently).
- Browser tests (`*.browser.test.mjs`) launch headless Chrome/Edge and automatically skip via `{ skip: !chrome }` if no compatible browser binary is found. Fullstack smoke scripts (`tests/demo-smoke.mjs`, `tests/https-proxy-rehearsal.mjs`) are invoked separately by [`backend/demo/run_demo.py`](../backend/demo/run_demo.py).

---

## Production Build

Running `npm.cmd run build` (`vite build`) writes static HTML, hashed JS/CSS bundles, and `public/` assets to `frontend/dist/`:

- **Included**: Static HTML, external ES modules, bundled CSS stylesheets, and `public/` assets with no inline `<script>` or `<style>` elements (dynamic chart coordinates use React CSSOM style properties). Verified against the reverse-proxy `script-src 'self'; style-src 'self'` CSP by `tests/csp.browser.test.mjs`.
- **Not included**: No backend server, no `/api` reverse proxy, no secrets, and no HTTP security response headers. In deployed or rehearsed topologies, a reverse proxy serves `frontend/dist/` and forwards `/api/**` to Spring Boot (see [Reverse Proxy Blueprint](../deploy/reverse-proxy/README.md)).

---

## Authentication and Security

- Session state uses server-issued `HttpOnly` `JSESSIONID` cookies via `/api`; no passwords, session IDs, or CSRF tokens are written to `localStorage` or `sessionStorage`.
- Non-read requests (`!['GET', 'HEAD', 'OPTIONS'].includes(method)`) fetch a fresh uncached `GET /api/auth/csrf` token and send `X-CSRF-TOKEN` before each mutation.
- Private API `401` responses abort active tracker requests, unmount `Tracker`, and return to Login while preserving the current section hash; `429` responses display `Retry-After`-based wait messages without auto-retrying.

For complete details, see [Frontend Authentication Architecture](AUTHENTICATION.md) and [Backend Authentication and Security Architecture](../backend/AUTHENTICATION.md).

---

## Browser Compatibility

- **Actually tested**: Headless Google Chrome on `ubuntu-24.04` in GitHub Actions CI (`.github/workflows/ci.yml`), and headless Google Chrome locally on Windows during development (Windows is not part of automated CI).
- **Supported by executable discovery (not tested in CI)**: Microsoft Edge (Windows), Linux `chromium` / `chromium-browser`, and macOS Google Chrome via `tests/support/browser.mjs`, plus any compatible Chromium-based binary supplied via `CHROME_BIN`.
- **Not verified**: Firefox, Safari, and mobile native browsers have not been verified by automated tests; the UI uses standard modern Web APIs including ES modules, native `<dialog>`, CSS `@container` queries, and `AbortSignal.any`.

---

## Related Documentation

- [Root Project README](../README.md)
- [Frontend Authentication Architecture](AUTHENTICATION.md)
- [Backend Authentication and Security Architecture](../backend/AUTHENTICATION.md)
- [Configuration Profiles and Secret Hardening](../deploy/CONFIGURATION_AND_PROFILES.md)
- [Reverse Proxy and CSP Blueprint](../deploy/reverse-proxy/README.md)
