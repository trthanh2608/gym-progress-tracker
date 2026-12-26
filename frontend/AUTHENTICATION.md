# Frontend Authentication Architecture

This document describes how the React/Vite single-page application handles session authentication, CSRF tokens, API proxying, `401` expiration recovery, and `429` rate-limit responses.

For server-side security controls, see [Backend Authentication and Security Architecture](../backend/AUTHENTICATION.md). For general project setup, see the [Root README](../README.md).

---

## 1. Architecture Overview

The application gates all tracker views behind confirmed server session state inside `src/App.jsx`:

- **Session state machine**: `App` tracks `session.status` (`checking`, `authenticated`, `guest`, `error`) using React state and the browser's `HttpOnly` `JSESSIONID` cookie jar.
- **No client secret storage**: Passwords, session IDs, and CSRF tokens are **never** stored in `localStorage` or `sessionStorage`.
- **Account isolation on mount/unmount**: When authenticated, `App` renders `<Tracker key={session.user.id} ... />`, which mounts five shared `useTrackerCollection` stores (`exercises`, `workouts`, `workoutHistory`, `bodyWeights`, `nutrition`). Signing out or expiring unmounts `Tracker` completely so cached records cannot leak to a subsequent account.
- **UI & validation modules**:
  - `src/components/Login.jsx` & `src/components/Register.jsx` (shared inputs via `src/components/AuthField.jsx`, sign-out action via `src/components/AppShell.jsx`)
  - `src/utils/authValidation.js` (client input validation matching backend limits)
  - `src/services/api.js` (cookie/CSRF transport, request scoping, error normalization)

---

## 2. API Base URL and Vite `/api` Proxy

`src/services/api.js` targets the relative prefix:

```javascript
const API_BASE_URL = '/api'
```

- **Local development (`npm run dev`)**: [`vite.config.js`](vite.config.js) proxies `^/api(?:/|$)` requests to `http://127.0.0.1:${GYM_API_PORT:-8080}` (`GYM_API_PORT` accepts integer ports `1024`–`65535`). Keep browser origins consistent (`http://localhost:5173`) so cookies match the same origin.
- **Production / HTTPS rehearsal builds (`npm run build`)**: The reverse proxy serves the static `dist/` bundle and routes `/api/**` to Spring Boot on the same origin.

---

## 3. CSRF Token Acquisition and Request Headers

Every request sent through `apiFetch` in `src/services/api.js` sets `credentials: 'include'` so the browser sends and accepts session cookies (`JSESSIONID`).

For every HTTP method other than `GET`, `HEAD`, and `OPTIONS` (`!['GET', 'HEAD', 'OPTIONS'].includes(method)`) — covering `POST`, `PUT`, and `DELETE` across login, registration, logout, and all data mutations (the application has no `PATCH` endpoints, though `apiFetch` would also acquire a CSRF token if `PATCH` were used) — `apiFetch`:
1. Calls `GET /api/auth/csrf` with `credentials: 'include'` and `cache: 'no-store'`.
2. Validates that the JSON payload includes both `headerName` (`X-CSRF-TOKEN`) and `token` (converting `429` or missing/malformed payloads into user-facing errors without issuing the mutation).
3. Attaches `headers.set(csrf.headerName, csrf.token)` to the write request.

Tokens are **never cached across writes**. Because login rotates the session ID and clears the pre-login CSRF token—and logout invalidates the session—fetching a fresh token per write prevents stale-token failures. Failed writes are never automatically replayed.

---

## 4. Login and Registration Request Flow

```mermaid
sequenceDiagram
    participant App as React App / Login
    participant API as src/services/api.js
    participant BE as Spring Boot (/api)

    App->>API: getCurrentUser() [startup]
    API->>BE: GET /api/auth/me (no-store)
    BE-->>API: 401 (no session) -> show Login

    App->>API: login({ username, password })
    API->>BE: GET /api/auth/csrf (no-store)
    BE-->>API: 200 { headerName, token } + JSESSIONID
    API->>BE: POST /api/auth/login (X-CSRF-TOKEN + JSESSIONID)
    BE-->>API: 200 User DTO + rotated JSESSIONID

    App->>API: getCurrentUser() [confirm cookie retained]
    API->>BE: GET /api/auth/me
    BE-->>API: 200 { id, username, email }
    App-->>App: startTrackerSession() + mount <Tracker key={user.id} />

    App->>API: logout()
    API->>BE: GET /api/auth/csrf
    BE-->>API: 200 { headerName, token }
    API->>BE: POST /api/auth/logout (X-CSRF-TOKEN + JSESSIONID)
    BE-->>API: 204 No Content
```

### Login (`src/components/Login.jsx`)
- Validates non-blank `username` (<= 255 chars after trim) and `password` (<= 72 UTF-8 bytes via `TextEncoder`).
- Guards against double-submit via an `inFlight` ref and disabled `<fieldset disabled={submitting}>`.
- Sends `POST /api/auth/login` with trimmed `username` and exact `password`, then immediately verifies cookie retention via `GET /api/auth/me`. If `/me` returns `null`, surfaces a cookie-retention error instead of entering the tracker.
- Clears the `password` field on failure while keeping it masked.

### Registration (`src/components/Register.jsx`)
- Validates `username` (<= 255 chars), `email` (<= 254 chars, format check), `password` (>= 8 Unicode code points via `Array.from` and <= 72 UTF-8 bytes via `TextEncoder`), and `confirmPassword` match. `confirmPassword` stays client-side and is never sent to `/api/auth/register`.
- Uses an `inFlight` ref guard and disables inputs while submitting.
- On `201`, clears all fields and switches to the Login view with a confirmation notice without automatically signing the user in.

---

## 5. Session Persistence Behavior

- On initial load and manual retry (`Try again`), `App` runs `getCurrentUser({ signal: controller.signal })` (`GET /api/auth/me`, `cache: 'no-store'`), aborting stale checks on unmount or re-trigger.
- HTTP `200` calls `handleAuthenticated(user)` and mounts `Tracker`.
- HTTP `401` transitions cleanly to `guest` (`Login`) with zero automatic retry loops.
- Network errors (`TypeError`) or `5xx` responses move to `session.status = 'error'` (`Connection unavailable`) with a manual `Try again` button rather than misleadingly claiming the user is logged out.

---

## 6. Logout Flow

- `AppShell` triggers `handleLogout` in `src/App.jsx`, guarded by `logoutInFlight` ref.
- `logout()` retrieves a fresh CSRF token, sends `POST /api/auth/logout`, and expects `204 No Content` without attempting JSON parsing.
- Only after `logout()` succeeds:
  - Clears any section hash (`window.history.replaceState(...)`) so a subsequent user on the same browser opens `#overview` rather than the previous user's active tab.
  - Calls `showGuest({ message: 'You have been logged out.' })`, stopping `trackerSession` and unmounting `Tracker`.
- If `POST /api/auth/logout` fails, `Tracker` stays mounted with a visible `logoutError` so the user can retry instead of falsely assuming they were signed out.

---

## 7. HTTP `401` Handling and Session Expiration

When a user is authenticated, `handleAuthenticated` starts a scoped `trackerSession` via `startTrackerSession(onExpired)` (aborting any prior scope's `AbortController`):

- All private tracker reads and mutations (`getWorkoutLogs`, `getWorkoutHistory`, `getExerciseProgress`, `getNutritionLogs`, `getBodyWeightLogs`, and their create/update/delete calls) run through `runPrivateRequest({ signal: callerSignal, timeoutMs, fallbackTimeoutMs, timeoutMessage }, runner)`:
  1. `runPrivateRequest` captures the current `trackerSession` reference once when the request starts, combines that session's `AbortController` signal with `callerSignal` using `AbortSignal.any` when both are present, and wraps it with `createRequestScope(...)` enforcing `DEFAULT_READ_TIMEOUT_MS` (`15_000` ms) for reads and `DEFAULT_MUTATION_TIMEOUT_MS` (`20_000` ms) for mutations.
  2. In `request.fetch`, `apiFetch` calls `scope.checkCancelled()` in a `finally` block (preserving timeout vs. caller/session abort precedence); if the response is HTTP `401`, it verifies `session && trackerSession === session` before clearing `trackerSession`, aborting `session.controller`, calling `session.onExpired()`, and calling `scope.checkCancelled()`.
  3. In `request.json`, `parseJsonSafely` calls `scope.checkCancelled()` again after `response.json()` settles before returning parsed data to callers.
  4. Because `startTrackerSession`, logout, and expiration abort the captured session's signal—and `401` handling verifies `trackerSession === session`—stale responses or delayed JSON reads are discarded even if an underlying `fetch` call does not stop immediately upon abort.
  5. HTTP `504` on mutations throws the same ambiguous `TimeoutError` guidance as a client-side mutation timeout, and HTTP `429` throws a tagged `RateLimitError` preserved by startup session checks.
- When `onExpired()` runs, `App` unmounts `Tracker` and returns to `Login` with `"Your session has expired. Please sign in again."` **while preserving the current URL hash** (`#workouts`, `#nutrition`, etc.) so re-authentication returns the user to the same section.
- Failures on `/api/auth/me`, `/api/auth/login`, `/api/auth/register`, or public `/api/exercises` reads do **not** trigger `onExpired()`. Temporary CSRF fetch failures and offline network errors also keep the active tracker session mounted.

---

## 8. HTTP `429` Handling and `Retry-After` Messaging

`buildRateLimitMessage` in `src/services/api.js` handles rate-limited responses (`429 Too Many Requests`) across `/api/auth/csrf`, `/api/auth/login`, `/api/auth/register`, and tracker endpoints without automatically retrying:

- Reads the `Retry-After` response header (supporting integer seconds or HTTP-date timestamps), falling back to JSON `retryAfterSeconds` if absent, clamped to `86,400` seconds (`24` hours).
- Formats safe, endpoint-specific countdown guidance (`Please wait 1 second`, `Please wait N seconds`, `Please wait about N minute(s)`, or `Please wait a moment and try again.`).
- Never echoes arbitrary server text.

---

## 9. Error Handling

- **`checkAuthResponse`**:
  - `400`: generic validation prompt (`Please check your details and try again.`)
  - `401` on login: `Invalid username or password.`
  - `403`: `Your session could not be verified. Please try again.`
  - `409` on registration: displays only allowlisted messages (`Username is already in use` or `Email is already in use`) or a generic fallback
  - `429`: normalized `Retry-After` wait message
- **Offline / network errors (`TypeError`)**: Normalized across login, registration, logout, create forms, and history/chart collections without leaking raw error stacks.

---

## 10. Relevant Tests and Commands

Authentication, CSRF, session expiration, rate-limit UI, hash navigation, and strict CSP compliance are covered by:
- Unit & mocked-API suites: `tests/auth-validation.test.mjs`, `tests/auth-api.test.mjs`, `tests/navigation.test.mjs`
- Headless browser suites: `tests/session-expiration.browser.test.mjs`, `tests/navigation.browser.test.mjs`, `tests/csp.browser.test.mjs`, plus mutation `401`/CSRF scenarios in `tests/workout-workflow.browser.test.mjs`, `tests/nutrition-edit.browser.test.mjs`, and `tests/body-weight-edit.browser.test.mjs`

Run sequentially from `frontend/` (do not run `npm test` and `npm run build` concurrently):

```powershell
Set-Location frontend
npm run lint
npm test
npm run build
```

Browser tests require Chrome or Edge (`CHROME_BIN` if installed in a nonstandard path); if no browser binary is detected, browser scenarios skip cleanly under `node:test`. On Linux containers/runners where Chrome sandboxing is blocked, set `GYM_PROGRESS_CHROME_NO_SANDBOX=1`.
