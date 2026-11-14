# Task 2.2.3: React login and registration

This change adds session authentication screens around the existing tracker. It preserves the dashboard, workouts, history, exercise-set edit/delete, charts, nutrition, and body-weight components. Backend code and security configuration are unchanged.

## Files created or modified

Created:

- `src/components/Login.jsx`: reusable sign-in form, loading/error states, and `/me` verification after login.
- `src/components/Register.jsx`: reusable registration form, confirmation and validation, and registration success handling.
- `src/components/AuthField.jsx`: shared accessible label/input/hint/error markup.
- `src/utils/authValidation.js`: required fields, username/email limits, password confirmation, and Unicode-aware password validation.
- `tests/auth-api.test.mjs`: session/CSRF request behavior and existing API compatibility tests with mocked fetch.
- `tests/auth-validation.test.mjs`: input validation and BCrypt byte-boundary tests.
- `AUTHENTICATION.md`: this guide.

Modified:

- `src/App.jsx`: initial session check, login/register selection, current-user state, logout handling, and conditional mounting of the existing tracker.
- `src/components/Header.jsx`: current username, logout button, and logout errors.
- `src/App.css`: scoped dark authentication cards/forms, purple buttons, responsive layout, and focus/error styles. Existing tracker styles remain in place.
- `src/services/api.js`: adds `getCurrentUser`, `login`, `register`, and `logout` using the existing cookie/CSRF helper. Existing API function signatures and payloads remain unchanged.
- `package.json`: adds `npm test` using Node's built-in test runner; no dependencies were added.

## How the UI works

**Startup and refresh:** `App` starts in a checking state and requests `GET /api/auth/me`. A user response mounts the existing tracker and displays the username in the header. A normal `401` shows Login without redirect/retry loops. Network or server errors show a connection message and a manual retry button, rather than pretending the user is signed out. The effect cancels obsolete requests and ignores stale results. In Vite development, React StrictMode may start/cancel an extra session check; this is expected [React development behavior](https://react.dev/reference/react/StrictMode).

**Login:** validates required username/password fields, sends `POST /api/auth/login`, then requests `/me` to verify the browser retained the session. Only that confirmed user updates application state. Wrong credentials show a generic error. If login succeeds but `/me` is still `401`, a cookie-related error is shown and tracker data is not loaded. Password inputs are masked and cleared after failed requests. Buttons/fields are disabled while submitting, and an immediate ref guard prevents duplicate submissions.

**Register:** validates required fields, email format, username/email lengths, at least eight password Unicode code points, the 72-byte UTF-8 BCrypt limit, and matching confirmation. `TextEncoder` counts bytes so multibyte characters cannot bypass the limit. The password itself is never trimmed or changed. Confirmation stays in the form and is not sent to the API. Known duplicate username/email `409` errors are displayed; arbitrary server messages are not echoed. On success, the form clears and Login appears with a success message. Registration does not sign the user in.

**Logout:** sends `POST /api/auth/logout`, including cookies and CSRF. Only success clears the current user and unmounts the entire tracker, discarding loaded component state and returning to Login. Errors keep the current view with a visible retryable error, so the UI does not falsely report successful logout. A later login mounts fresh tracker state.

**Cookies and CSRF:** every API call includes `credentials: 'include'`, which allows the browser to send and accept cross-origin session cookies. Before every write, the existing helper fetches `/api/auth/csrf` with the same cookie jar and sends the returned header/token. Tokens are never cached, so the next write after login/session rotation or logout obtains a fresh token. Failed writes are not automatically replayed. A `401` from a data endpoint does not globally trigger logout; `/me` and login interpret their own response status. See [credentialed fetch behavior](https://developer.mozilla.org/en-US/docs/Web/API/Request/credentials).

Authentication lives in React state and the server session. No password, session ID, CSRF token, or authentication credential is placed in localStorage or sessionStorage. The app does not read the HttpOnly cookie directly.

## Verification results

- `npm.cmd run lint`: passed.
- `npm.cmd run build`: passed.
- `npm.cmd test`: **21 passed**, zero failures.
- `git diff --check`: passed.
- Headless Chrome on the production frontend bundle: passed with a synthetic in-memory session API. Checks included startup failure/manual retry, a normal `401` without loops, no tracker requests before login, input validation/focus, invalid credentials, password masking/clearing, duplicate account feedback, registration without automatic login, cookie/session rotation, duplicate submission guards, `/me` verification, refresh recovery, logout error/success, removal of tracker data after logout, empty web storage, labeled inputs, and mobile layout.
- Desktop (1440 px) and mobile (390 px) screenshots were visually reviewed. No browser runtime exceptions occurred.

The backend and MySQL were not listening during verification. The browser checks used mock APIs on dynamically assigned loopback ports; the bundle's API URL was substituted only in the test server's in-memory response. Source still uses `http://localhost:8080/api`. These checks verify frontend behavior, **not** a live React/Spring/MySQL integration. No real database records were created or changed. Backend tests were not rerun because no backend files changed.

## Manual browser testing

1. Start your existing backend/MySQL setup and, from `frontend`, run `npm.cmd run dev -- --port 5173 --strictPort`. Open `http://localhost:5173`. Keep the frontend and backend on `localhost`, not a mixture of localhost and IP addresses.
2. If your browser rejects Secure cookies over HTTP localhost, follow the explicitly local-only override in [the backend authentication guide](../backend/AUTHENTICATION.md#postman-cookie-compatibility):

   ```powershell
   # From backend, for local HTTP development only:
   mvn spring-boot:run '-Dspring-boot.run.arguments=--server.address=127.0.0.1 --server.servlet.session.cookie.secure=false'
   ```

   This is a runtime override bound to loopback. Checked-in backend cookies still default to Secure/HttpOnly, and production should use HTTPS. This frontend task did not apply the override or change any backend setting.

3. In a fresh browser session, check that Login appears after `/me` returns `401`, with no repeated requests or tracker content. Try empty fields and an incorrect password. Verify passwords remain masked and the error is clear.
4. Sign in using an existing BCrypt account. Verify `/csrf` then `/login` then `/me` in Network, the current username in the header, and the original tracker screens. Reload: the server cookie should restore the user without resubmitting credentials.
5. Exercise workout logging/history, set edits/deletes, charts, nutrition, and body weight **only in a disposable database or with permission to modify the selected data**. Writes should obtain a CSRF token first. This task intentionally keeps existing backend ownership behavior.
6. Check registration validation, including short passwords, mismatched confirmation, invalid email, and multibyte passwords over 72 UTF-8 bytes. To test successful registration, use an approved disposable database/account: it creates a real database record. Verify success returns to Login and does not open the tracker automatically. Duplicate username/email should display `409` feedback.
7. Log out. Verify `/csrf` then `/logout`, the return to Login, removal of tracker content, and `/me` returning `401` on refresh. Test with a narrow viewport and keyboard Tab navigation; focus rings and labels should remain visible.
8. Stop the backend and reload to check the connection-error/manual-retry state. Restart it and choose Try again. A failed logout should display an error and allow retry.

## Remaining security limitations

This is a frontend visibility gate, not backend authorization. Existing `/api/users/**`, workouts, exercises, exercise sets, nutrition, and body-weight APIs remain publicly accessible as documented in Task 2.2.2. Some services still select the existing demo user. Signing in as another user does not make those services account-specific yet.

Task 2.3 must derive ownership from the authenticated principal, require authentication where appropriate, restrict user directory access, and reject access to another user's data. This task does not add session polling or cross-tab logout synchronization; the server is checked on startup/refresh and after login. Rate limiting, account reset/verification, and deployment hardening remain future work. Legacy plaintext accounts continue to be rejected by the backend.

No database/schema changes, commits, pushes, or deployment were performed.
