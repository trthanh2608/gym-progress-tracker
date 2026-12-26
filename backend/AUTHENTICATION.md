# Backend Authentication and Security Architecture

This document describes the current backend authentication, session, CSRF, authorization, ownership, rate-limiting, proxy-trust, header, and security audit controls implemented in the Spring Boot application.

For client-side handling, see [Frontend Authentication Architecture](../frontend/AUTHENTICATION.md). For profile-specific deployment settings, see [Configuration Profiles and Secret Hardening](../deploy/CONFIGURATION_AND_PROFILES.md).

---

## 1. Architecture Overview

Authentication uses **stateful server-side HTTP sessions** (`HttpSession`) backed by Spring Security (`6.5.11`) and cookie-based `JSESSIONID` tracking. **JWT tokens are not used.** Spring Security's default form login (`formLogin`), HTTP Basic (`httpBasic`), and request caching (`requestCache`) are disabled.

```mermaid
flowchart LR
    Req["HTTP Request"] --> TPF["TrustedProxyFilter\n(Host / X-Proxy-Secret / X-Forwarded-*)"]
    TPF --> CORS["CorsFilter"]
    CORS --> CSRF["CsrfFilter\n(HttpSessionCsrfTokenRepository)"]
    CSRF --> RL["AuthRateLimitFilter\n(InMemoryAuthRateLimiter)"]
    RL --> AuthZ["Authorization Rules\n(SecurityFilterChain)"]
    AuthZ --> Ctrl["REST Controllers & Services\n(SessionUser Ownership Enforcement)"]
    TPF -. "rejection events" .-> Audit["SecurityAuditLogger\n(Event-Driven JSON Audit Log)"]
    CSRF -. "CSRF / access / logout events" .-> Audit
    RL -. "429 rate-limit events" .-> Audit
    Ctrl -. "auth lifecycle events" .-> Audit
```

Filter order enforced in `src/main/java/com/gymtracker/config/SecurityConfig.java`:
1. `TrustedProxyFilter` runs before `WebAsyncManagerIntegrationFilter` so Host validation and verified forwarded client IPs are resolved before downstream filters execute.
2. `CsrfFilter` runs before `AuthRateLimitFilter` so forged cross-site requests without a valid CSRF token receive `403` before consuming a client's login or registration rate-limit budget.
3. Unmatched requests and disabled endpoints fail closed with `denyAll()`.
4. `SecurityAuditLogger` is **not** a request-chain servlet filter; it is invoked only for defined security/auth events (ordinary CRUD requests do not emit audit log entries).

---

## 2. Session-Based Authentication

Configured with fail-safe defaults in `src/main/resources/application.yml` (local development overrides live in `src/main/resources/application-dev.yml`, activated via `--spring.profiles.active=dev`) and enforced fail-closed in `private-prod` (`src/main/resources/application-private-prod.yml` + `PrivateProdConfig`) and `demo` (`src/main/resources/application-demo.yml` + `DemoDatabaseConfig`):

- **Tracking mode**: `server.servlet.session.tracking-modes: cookie` (URL `;jsessionid=` rewriting is disabled).
- **Cookie settings**:
  - Name: `JSESSIONID`
  - Path: `/`
  - `HttpOnly: true` (inaccessible to browser JavaScript)
  - `Secure: true` (requires HTTPS outside browsers' `localhost` development exception)
  - `SameSite: lax`
- **Session timeout**: Defaults to `30m` of inactivity (`private-prod` binds `GYM_SESSION_TIMEOUT`, validated between `5m` and `120m`).
- **Environment/profile differences**: In local development only, cookie/session properties can be overridden via runtime arguments (such as loopback-only `--server.servlet.session.cookie.secure=false` for HTTP clients that reject `Secure` cookies); in both `private-prod` and `demo`, any weakening of cookie hardening (`JSESSIONID`, `Path=/`, `HttpOnly`, `Secure`, `SameSite=Lax`), session timeout, or cookie-only tracking mode fails application startup immediately.
- **Session principal**: Successful login stores a `SessionUser(id, username, email)` principal with authority `ROLE_USER`. Raw passwords and JPA `User` entities are never persisted in the session.

---

## 3. Registration and Login Flow

Handled by `src/main/java/com/gymtracker/controller/AuthController.java`, `RegistrationService`, and `LoginAuthenticationProvider`:

### Registration (`POST /api/auth/register`)
- Public endpoint requiring a valid CSRF token.
- Trims surrounding whitespace on `username` and `email`, preserves `username` casing for display, and lowercases stored `email`.
- Enforces BCrypt password constraints (minimum 8 Unicode code points and maximum 72 UTF-8 bytes) and hashes passwords with `BCryptPasswordEncoder`.
- Rejects duplicate accounts with controlled `409 Conflict` (`Username is already in use` or `Email is already in use`) backed by repository checks and unique database constraints.
- Returns `201 Created` (`RegistrationResponse`). Registration does **not** authenticate the caller or create a signed-in session.

### Login (`POST /api/auth/login`)
- Public endpoint requiring a valid CSRF token (`LoginRequest`: `username`, `password`).
- Trims surrounding whitespace on `username` without modifying `password`; performs case-insensitive lookup (`findByUsernameIgnoreCase`).
- `LoginAuthenticationProvider` validates stored passwords strictly against BCrypt (`$2a$`/`$2b$`/`$2y$` prefix). Legacy accounts lacking a valid BCrypt hash cannot authenticate; no plaintext fallback exists.
- Performs a dummy BCrypt verification check when the username is missing or lacks a BCrypt hash so invalid-user and wrong-password paths both execute BCrypt work before returning a uniform `401 Unauthorized` (`Invalid username or password`).
- Erases in-memory credential fields (`credentials.eraseCredentials()`, `request.setPassword(null)`) in a `finally` block.
- Emits `AUTH_LOGIN_SUCCESS`, `AUTH_LOGIN_FAILURE`, or `AUTH_LOGIN_UNEXPECTED_FAILURE` audit events.

### Current User (`GET /api/auth/me`)
- Requires an authenticated session; returns `200 OK` with `CurrentUserResponse` (`id`, `username`, `email`) from the `SessionUser` principal without accepting user IDs from query or body parameters, or `401 Unauthorized` if unauthenticated.

---

## 4. Logout Behavior

- Handled by Spring Security's `LogoutFilter` at `POST /api/auth/logout`.
- Requires a valid CSRF token (`403` if missing or invalid).
- Invalidates the server `HttpSession`, clears the `SecurityContext` and authentication, deletes the `JSESSIONID` cookie, emits `AUTH_LOGOUT_SUCCESS`, and returns `204 No Content`.
- Also safe to call for an anonymous session when accompanied by a valid CSRF token. Replaying an invalidated session cookie afterwards fails with `401`.

---

## 5. Session Lifecycle and Fixation Protection

- `SecurityConfig` configures `requireExplicitSave(true)` on `HttpSessionSecurityContextRepository` and wires a `CompositeSessionAuthenticationStrategy` combining:
  - `ChangeSessionIdAuthenticationStrategy` (rotates the session ID on login to prevent session fixation).
  - `CsrfAuthenticationStrategy` (clears the pre-login CSRF token on authentication).
- Inside `AuthController.login`, after `AuthenticationManager.authenticate` succeeds, the controller invokes `sessionAuthenticationStrategy.onAuthentication(...)`, creates a fresh `SecurityContext`, and explicitly saves it via `securityContextRepository.saveContext(...)`.
- Because `JSESSIONID` lives in servlet container memory, active sessions are per JVM instance and do not survive application restarts.

---

## 6. CSRF Token Acquisition and Validation

- `HttpSessionCsrfTokenRepository` enforces CSRF validation on all state-changing HTTP methods (`POST`, `PUT`, `DELETE`), **including** anonymous `POST /api/auth/login`, `POST /api/auth/register`, and `POST /api/auth/logout`.
- Clients obtain a token from `GET /api/auth/csrf`, which returns `200 OK` with `{ "headerName": "X-CSRF-TOKEN", "token": "..." }` (Spring Security masked BREACH-protected token) and creates an anonymous session if one does not yet exist. Responses carry cache-prevention headers.
- Clients must fetch a fresh CSRF token after login (because session rotation clears the pre-login token), after logout, and after session expiration.
- Missing or invalid CSRF tokens return JSON `403` (`Access denied or invalid CSRF token`) and log `CSRF_REJECTED` before reaching controller logic.

---

## 7. Authorization Rules and Protected API Endpoints

Authorization rules in `SecurityConfig.securityFilterChain` are evaluated top-to-bottom (first match wins):

| Method / Path Matcher | Access Rule | Notes |
| --- | --- | --- |
| `GET /api/health/live`, `GET /api/health/ready` | `permitAll()` | Minimal health probes (`Cache-Control: no-store`) |
| `GET /api/auth/csrf` | `permitAll()` | Subject to CSRF endpoint rate limit |
| `POST /api/auth/register`, `POST /api/auth/login`, `POST /api/auth/logout` | `permitAll()` | Valid CSRF token required; login/register rate-limited |
| `/api/users`, `/api/users/**` | `denyAll()` | User directory browsing and account mutations disabled |
| `GET /api/exercises/{id}/progress` | `authenticated()` | Matched before catalog reads; owner-scoped |
| `GET /api/exercises`, `GET /api/exercises/{id}` | `permitAll()` | Public single-segment read-only exercise catalog |
| `/api/exercises/**` | `denyAll()` | Catalog modifications and extra subpaths denied |
| `GET /api/auth/me` | `authenticated()` | Returns `SessionUser` profile |
| `/api/workout-logs`, `/api/workout-logs/**` | `authenticated()` | Owner-scoped CRUD and workout history |
| `/api/exercise-sets`, `/api/exercise-sets/**` | `authenticated()` | Owner-scoped via parent workout log |
| `/api/nutrition-logs`, `/api/nutrition-logs/**` | `authenticated()` | Owner-scoped CRUD |
| `/api/body-weight-logs`, `/api/body-weight-logs/**` | `authenticated()` | Owner-scoped CRUD |
| `anyRequest()` | `denyAll()` | Fail closed |

Unauthenticated requests to protected routes return JSON `401` (`Authentication required`). Forbidden or CSRF-rejected requests return JSON `403` (`Access denied or invalid CSRF token`).

---

## 8. User Ownership Enforcement

All domain services resolve the authenticated owner exclusively from `SecurityUtils.requireCurrentUserId()` (`SecurityContextHolder` / `SessionUser.id()`), rejecting unauthenticated, missing, or unexpected principals. Client JSON fields (`userId`, `user`, or submitted record `id` on create) are ignored or rejected so callers cannot access or reassign another user's records. All tracker and exercise catalog endpoints return explicit DTOs (`WorkoutLogResponse`, `WorkoutResponse`, `ExerciseSetResponse`, `NutritionLogResponse`, `BodyWeightLogResponse`, `ExerciseResponse`) without nested `User` entities or PII:

- **`BodyWeightLogService`**: Uses `findOwnedFiltered` (bounded date range & limit) and `findByIdAndUser_Id`. Null-owner, missing, and foreign-owned records all yield uniform `404` (`Body weight log not found`).
- **`NutritionLogService`**: Uses `findOwnedFiltered` (bounded date range & limit) and `findByIdAndUser_Id`, returning uniform `404` (`Nutrition log not found`).
- **`WorkoutLogService`**: Uses `findOwnedFiltered`, `findByIdAndUser_Id`, and `findOwnedForUpdate`. Rejects client ownership overrides (`400`) and prevents modifying/deleting a parent workout while child sets exist (`409 Conflict`).
- **`ExerciseSetService`**: Enforces parent-workout ownership across **every** set and progress operation:
  - `getAllExerciseSets(limit)` -> `findByWorkoutLog_User_IdOrderByIdDesc(userId, pageable)`
  - `getExerciseSetById(id)` -> `findByIdAndWorkoutLog_User_Id(id, userId)`
  - `createExerciseSet(...)` -> locks parent via `workoutLogRepository.findOwnedForUpdate(workoutId, userId)`
  - `updateExerciseSet(...)` / `deleteExerciseSet(...)` -> resolves scalar parent ID via `findOwnedWorkoutLogId(id, userId)` before acquiring `FOR UPDATE` locks (parent -> child) so Hibernate does not serve stale pre-lock cache state
  - `getProgressByExerciseId(exerciseId, from, to, limit)` -> `findProgressByExerciseIdAndUserId(...)` JPQL projection

---

## 9. Authentication Rate Limiting

Configured via `AuthRateLimitProperties` (`gym.security.rate-limit.*`) and enforced by `AuthRateLimitFilter` + `InMemoryAuthRateLimiter`:

- **Filter placement**: Runs **after** `CsrfFilter`, preventing unauthenticated cross-site `POST` floods without CSRF from locking out legitimate clients while still limiting `GET /api/auth/csrf` before session bloat.
- **Client key**: Uses `request.getRemoteAddr()` exclusively (only populated from `X-Forwarded-For` when `TrustedProxyFilter` verifies an authorized proxy hop).
- **Storage**: Thread-safe, bounded-memory sliding window (`max-entries-per-endpoint`, default `10000` entries per endpoint).
- **Default limits (`application.yml`)**:

| Endpoint | Limit | Window |
| --- | --- | --- |
| `POST /api/auth/login` | `10` requests | `60s` (`1m`) |
| `POST /api/auth/register` | `5` requests | `15m` |
| `GET /api/auth/csrf` | `60` requests | `60s` (`1m`) |

When exceeded, `AuthRateLimitFilter` logs `RATE_LIMIT_EXCEEDED`, sets `Retry-After` (in whole seconds, plus `retryAfterSeconds` JSON field), and returns HTTP `429 Too Many Requests` (`{"status":429,"error":"Too many requests. Please try again later.","message":"Too many requests. Please try again later.","retryAfterSeconds":...}`).

---

## 10. `TrustedProxyFilter` and Proxy Trust Policy

Configured via `TrustedProxyProperties` (`gym.security.proxy.*`) and validated at startup by `SecurityConfig.trustedProxyConfig`:

- **Generic forwarded-header guards**: Startup fails closed if `server.forward-headers-strategy` is anything other than `none` or if any `server.tomcat.remoteip.*` properties are defined.
- **`direct` mode (default local dev)**: Rejects invalid/duplicate `Host` headers if `allowed-hosts` is configured and **ignores all `X-Forwarded-*` and `Forwarded` headers**.
- **`trusted-proxy` mode (`private-prod` profile and local `--https-rehearsal`)**:
  - Verifies the direct peer IP matches `gym.security.proxy.trusted-proxies` (explicit loopback, RFC1918 `/24`–`/32`, or RFC4193 `/64`–`/128` CIDRs), and verifies `X-Proxy-Secret` in constant time (`MessageDigest.isEqual`) whenever `gym.security.proxy.shared-secret` is non-empty (`PrivateProdConfig` makes a strong `>= 32`-character `GYM_PROXY_SHARED_SECRET` and `require-trusted-proxy=true` mandatory in `private-prod`).
  - When `require-trusted-proxy=true`, direct callers failing peer or secret verification are rejected with `403 Direct backend access is not allowed`; when `false`, untrusted direct callers have forwarding headers ignored.
  - Validates single `X-Forwarded-Proto` against `trusted-proto` (`https`), single `X-Forwarded-Host` against `allowed-hosts` (explicit allowlist, no wildcards), single `X-Forwarded-Port` (`1`–`65535` if supplied), and parses `X-Forwarded-For` right-to-left (up to `16` entries) skipping configured trusted proxies.
  - Rejections emit `TRUSTED_PROXY_REJECTED` audit events and sanitized JSON `400`/`403` errors.
- **`private-prod` restrictions**: Fails closed on non-private/loopback `server.address`, `show-sql=true`, `ddl-auto != validate`, non-empty `cors.allowed-origins`, `rate-limit.enabled=false`, weakened `JSESSIONID` cookie flags, custom `logging.config`, `--debug`/`--trace`, or invalid/relative/UNC `GYM_LOG_DIR` (`PrivateProdLoggingEnvironmentPostProcessor` validates paths before Logback writes files). See [Configuration Profiles and Secret Hardening](../deploy/CONFIGURATION_AND_PROFILES.md) and [Reverse Proxy Blueprint](../deploy/reverse-proxy/README.md).

---

## 11. Security Headers

`SecurityConfig` emits the following headers on Spring Boot API responses:

| Header | Value |
| --- | --- |
| `Content-Security-Policy` | `default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'` |
| `X-Content-Type-Options` | `nosniff` |
| `X-Frame-Options` | `DENY` |
| `Referrer-Policy` | `no-referrer` |
| `Permissions-Policy` | `camera=(), microphone=(), geolocation=(), payment=(), usb=()` |
| `Strict-Transport-Security` | `max-age=31536000; includeSubDomains` (applied by Spring Security on HTTPS requests) |

Strict SPA CSP (`script-src 'self'; style-src 'self'`) for static `frontend/dist` assets is enforced by the reverse proxy layer (see [Reverse Proxy Blueprint](../deploy/reverse-proxy/README.md)).

---

## 12. Security Audit Logging

`SecurityAuditLogger` (`com.gymtracker.security.audit`) writes structured single-line JSON events covering:
- `AUTH_LOGIN_SUCCESS`, `AUTH_LOGIN_FAILURE`, `AUTH_LOGIN_UNEXPECTED_FAILURE`
- `AUTH_REGISTRATION_SUCCESS`, `AUTH_REGISTRATION_FAILURE`
- `AUTH_LOGOUT_SUCCESS`
- `RATE_LIMIT_EXCEEDED`
- `CSRF_REJECTED`, `ACCESS_DENIED`, `SESSION_EXPIRED`
- `TRUSTED_PROXY_REJECTED`

Logs emit salted opaque user/client references (`userRef`, `clientRef`) and sanitized error tokens, never recording raw passwords, password hashes, session IDs, CSRF tokens, cookies, emails, or database URLs. See [Monitoring and Alerting Blueprint](../deploy/monitoring/README.md).

---

## 13. Public Health Endpoints

Implemented in `src/main/java/com/gymtracker/controller/HealthController.java` (Spring Boot Actuator is **not** exposed):
- `GET /api/health/live`: Always returns `200 OK` `{"status":"UP"}` with `Cache-Control: no-store`.
- `GET /api/health/ready`: Returns `200 OK` `{"status":"UP"}` when `acceptingTraffic` is true and `SELECT 1` succeeds within 2 seconds; otherwise returns `503 Service Unavailable` `{"status":"DOWN"}` without exposing JDBC URLs, driver details, or SQL errors.

---

## 14. Local Development and Testing

- **Local HTTP cookie note**: `JSESSIONID` defaults to `secure: true`. Modern browsers treat `http://localhost` as trustworthy, whereas HTTP tools on `127.0.0.1` or non-localhost HTTP clients may withhold `Secure` cookies unless you use `--https-rehearsal` or supply an explicit loopback-only runtime override (`--server.address=127.0.0.1 --server.servlet.session.cookie.secure=false`). Never commit `secure: false`.
- **Verification commands** (isolated from any existing MySQL `gym_tracker` database):

```powershell
# Unit, controller, MockMvc, security, rate-limit, proxy, header, and HTTP session tests
Set-Location backend
mvn test

# Isolated embedded H2 persistence, constraint, rollback, and ownership integration suite
mvn -Pdatabase-it verify
```

Security-focused test suites reside under `backend/src/test/java/com/gymtracker/security/`, `backend/src/test/java/com/gymtracker/controller/`, `backend/src/test/java/com/gymtracker/config/`, `backend/src/test/java/com/gymtracker/service/`, and `backend/src/test/java/com/gymtracker/integration/`. See [Database Testing Guide](DATABASE_TESTING.md) for H2 isolation details.

---

## 15. Current Limitations

- **Single-JVM state**: `HttpSession` and `InMemoryAuthRateLimiter` store state in local JVM memory and reset on process restart; horizontal scaling requires externalized session storage and distributed rate limiting.
- **No self-service recovery**: Email verification and password-reset flows are not implemented.
- **Legacy plaintext accounts**: Accounts without valid BCrypt hashes are intentionally blocked from signing in.
- **Deployment boundary**: Public Internet deployment remains `NO-GO` without CA-managed TLS automation, distributed rate/session controls, WAF, and operational log aggregation (see [Root README](../README.md)).
