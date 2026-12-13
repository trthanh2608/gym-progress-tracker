# Run the disposable Gym Progress Tracker demo

The launcher provisions a fresh MySQL 8.0 instance and schema for synthetic data, runs the schema and startup tests, and verifies the application either through the loopback Vite/Chrome smoke test or through the local-only private HTTPS reverse proxy rehearsal. It uses a new data directory under `backend/target`, a random loopback port, random credentials and a newly generated MySQL server UUID. It requires Windows, `JAVA_HOME` pointing to JDK 17 or newer, Maven, Python 3, Node.js 24, MySQL 8.0 binaries, OpenSSL (e.g., Git for Windows) for `--https-rehearsal`, and Chrome or Edge for the default browser smoke test. Set `CHROME_BIN` when the browser is installed in a nonstandard location.

From the repository root in PowerShell:

```powershell
Push-Location frontend
npm.cmd ci
Pop-Location
# Loopback Vite + headless Chrome smoke test (HTTP loopback):
python -B backend/demo/run_demo.py --mysql-bin 'C:\Program Files\MySQL\MySQL Server 8.0\bin'

# Local-only verified-TLS HTTPS reverse proxy rehearsal (Node strict-TLS client):
python -B backend/demo/run_demo.py --mysql-bin 'C:\Program Files\MySQL\MySQL Server 8.0\bin' --https-rehearsal
```

Add `--offline` when all Maven dependencies are cached. Add `--serve` (without `--https-rehearsal`) to keep the verified demo available for manual use at the loopback URL printed by Vite after the smoke test. The checks create only synthetic accounts and workouts. Press Ctrl+C to shut down the launcher. On exit it stops its own backend and MySQL processes and removes the disposable directory (including any ephemeral TLS keys/certificates). Each run starts with a new empty instance.

## What the launcher verifies

1. Initialize MySQL with a private Windows shared-memory name and TCP disabled. Check the new process, MySQL version, UUID and data directory before creating credentials. Restart the same instance on a random loopback-only port and verify its identity again.
2. Create one new schema named `gym_demo_<random hex>`. Give the migration account schema-scoped setup privileges and the application account only `SELECT`, `INSERT`, `UPDATE` and `DELETE` on that schema.
3. Verify the schema is empty. Stage the reviewed [V1](../migration-review/drafts/V1__legacy_schema.sql.draft) and [Strategy B V2](../migration-review/strategy-b/V2__enforce_legacy_account_uniqueness.sql), normalize line endings and verify the staged SHA-256 digests against the pinned values in the test. Run Flyway `migrate` through V1 and then V2. The setup checks that Flyway records two successful SQL migrations with checksums, passes `validate`, and has zero pending migrations.
4. After V1, demonstrate that the app rejects missing Strategy B indexes. After V2, run [exercises.sql](exercises.sql) twice through a verified migration connection and check that the second run adds zero rows and preserves the catalog IDs.
5. Start the `demo` profile with Hibernate validation. The app checks the generated Strategy B columns and both named full-length unique indexes. Flyway and SQL init remain off at startup. `DemoDatabaseConfig` also fails closed if `server.address != 127.0.0.1`, `server.forward-headers-strategy != none`, `gym.security.rate-limit.enabled != true`, or session cookie hardening is weakened.

## Demo runtime settings

The launcher supplies the following environment variables to the demo backend. Keep them out of frontend variables and source control.

| Variable | Value |
| --- | --- |
| `GYM_DEMO_DB_SCHEMA` | Launcher-created `gym_demo_<16 hex digits>`. |
| `GYM_DEMO_DB_PORT` | Verified loopback MySQL port. The default MySQL port is refused. |
| `GYM_DEMO_DB_UUID` | UUID of the disposable MySQL process. |
| `GYM_DEMO_DB_DATADIR` | Absolute path of the MySQL instance's new data directory. |
| `GYM_DEMO_DB_USER` | Separate, schema-scoped runtime account. |
| `GYM_DEMO_DB_PASSWORD` | Random runtime password passed to the process environment. |
| `GYM_API_PORT` | Local Spring port read by Vite or the local HTTPS reverse proxy only. Defaults to `8080` for ordinary development. |
| `GYM_SECURITY_PROXY_*` | Ephemeral trusted-proxy boundary settings passed only during `--https-rehearsal` (including a random 64-hex-char `GYM_SECURITY_PROXY_SHARED_SECRET`). |

The backend profile must be explicitly selected with `--spring.profiles.active=demo`. It builds its JDBC URL using the verified loopback settings. MySQL uses encrypted loopback connections with `sslMode=REQUIRED`.

## Authentication rate limiting

Server-side sliding-window rate limiting (`AuthRateLimitFilter` + `InMemoryAuthRateLimiter`) runs inside `SecurityFilterChain` after `CsrfFilter`, so forged cross-site `POST` requests without a valid CSRF token are rejected with `403` before consuming a client's login or registration budget, while `GET /api/auth/csrf` is limited before an anonymous `HttpSession` can be allocated.

### Default configuration (`application.yml`)

| Property | Default | Protected endpoint |
| --- | --- | --- |
| `gym.security.rate-limit.enabled` | `true` | Master toggle (cannot be disabled in `demo` profile). |
| `gym.security.rate-limit.max-entries-per-endpoint` | `10000` | Per-endpoint bounded LRU capacity (independent per endpoint). |
| `gym.security.rate-limit.login.max-requests` / `window` | `10` / `60s` | `POST /api/auth/login` |
| `gym.security.rate-limit.register.max-requests` / `window` | `5` / `15m` | `POST /api/auth/register` |
| `gym.security.rate-limit.csrf.max-requests` / `window` | `60` / `60s` | `GET /api/auth/csrf` |

### HTTP 429 behavior

- Exceeding an endpoint's sliding-window quota returns `429 Too Many Requests` with:
  - `Retry-After: <seconds>` (whole seconds `>= 1`, also exposed via CORS `Access-Control-Expose-Headers`)
  - `Cache-Control: no-store`
  - Generic JSON body: `{"status":429,"message":"Too many requests. Please try again later.","error":"Too many requests. Please try again later.","retryAfterSeconds":<seconds>}`
- Rate-limit keys use only the verified client IP (`request.getRemoteAddr()` after `TrustedProxyFilter`) — never passwords, usernames, or raw untrusted headers.
- Unknown usernames and valid usernames share the same client-IP bucket and receive identical `401` / `429` bodies, preventing per-username lockouts and login account-existence leaks.
- The React client (`frontend/src/services/api.js`) formats `Retry-After` (or integer `retryAfterSeconds` fallback) into a clear user message, clears password inputs, never echoes untrusted server strings, and never enters automatic retry loops.

### Registration `409` account-enumeration note

`POST /api/auth/register` intentionally preserves its existing `409 Conflict` contract (`Username is already in use` / `Email is already in use`) for compatibility with the current frontend and API tests. This carries a residual account-enumeration risk for individual probes. The strict registration rate limit (`5` attempts per `15m` per client IP) mitigates automated bulk enumeration, but public deployment will require further review (e.g., email verification, generic registration responses, and bot protection).

### Known single-instance limitations

`InMemoryAuthRateLimiter` keeps bounded, thread-safe sliding-window counters inside each JVM process:
- State is per-instance only and resets on application restart.
- Memory is bounded by `max-entries-per-endpoint` per endpoint with automatic expiration and deterministic LRU eviction, so a burst of distinct IPs on one endpoint cannot exhaust heap or evict another endpoint's buckets.
- In a multi-instance or horizontally scaled deployment, an in-memory limiter is **not** sufficient on its own; add edge/WAF rate limiting or a shared distributed store (e.g., Redis) before running multiple replicas.

## Trusted reverse proxy boundary

Spring's generic `server.forward-headers-strategy` must remain `none` (startup fails closed if set to `framework` or anything else). Client identity and scheme are controlled explicitly by `TrustedProxyFilter` (`gym.security.proxy.*`):

| Property | Default | Behavior |
| --- | --- | --- |
| `gym.security.proxy.mode` | `direct` | `direct` ignores all `X-Forwarded-*`, `Forwarded`, and `X-Real-IP` headers. `trusted-proxy` enables verified proxy processing. |
| `gym.security.proxy.trusted-proxies` | `[]` | Required in `trusted-proxy` mode. Single loopback/private IPv4 or IPv6 literals, or narrow canonical private/loopback CIDRs: IPv4 loopback/RFC1918 `/24`–`/32`, IPv6 loopback `::1/128`, and RFC4193 `/64`–`/128` (no wildcards, `0.0.0.0`, `::`, or broad/public ranges). |
| `gym.security.proxy.allowed-hosts` | `[]` | Required in `trusted-proxy` mode. Explicit allowed hostnames (no wildcards). Mismatched `Host` or `X-Forwarded-Host` returns `400`. |
| `gym.security.proxy.trusted-proto` | `https` | Verified `X-Forwarded-Proto` value required from the proxy (`http` is rejected when `https` is required). |
| `gym.security.proxy.require-trusted-proxy` | `false` | When `true`, direct requests bypassing the verified proxy fail closed with `403`. |
| `gym.security.proxy.shared-secret` | `""` | Optional (>= 16 chars) shared secret validated in constant time via `X-Proxy-Secret` to authenticate loopback/private proxy hops. |

When a request arrives from a verified proxy, `TrustedProxyFilter` validates `Host`, `X-Forwarded-Host`, `X-Forwarded-Proto`, `X-Forwarded-Port`, and parses `X-Forwarded-For` strictly right-to-left skipping known trusted proxies so prepended client-spoofed addresses cannot bypass rate limits. Any reverse proxy placed in front of Spring must strip incoming untrusted `X-Forwarded-*`, `Forwarded`, `X-Real-IP`, and `X-Proxy-Secret` headers before inserting its own verified headers.

## Local private HTTPS rehearsal

`run_demo.py --https-rehearsal` runs an end-to-end local-only HTTPS rehearsal without installing software, modifying the Windows trust store, or disabling TLS verification:

1. Generates a temporary local CA and leaf certificate (`SAN: DNS:localhost, IP:127.0.0.1`) inside `backend/target/mysql-demo-.../tls` using existing local OpenSSL.
2. Starts the `demo` Spring backend on `127.0.0.1:<random>` with `gym.security.proxy.mode=trusted-proxy`, `require-trusted-proxy=true`, and a random ephemeral `GYM_SECURITY_PROXY_SHARED_SECRET`.
3. Builds `frontend/dist` and launches [private_https_proxy.mjs](private_https_proxy.mjs) on `https://127.0.0.1:<random>` (TLS 1.2+ only), serving the React SPA and reverse-proxying `/api` under one HTTPS origin while stripping untrusted client forwarding headers and blocking `/actuator/*`.
4. Runs [https-proxy-rehearsal.mjs](../../frontend/tests/https-proxy-rehearsal.mjs) with Node's strict TLS verification (`rejectUnauthorized: true`, explicit ephemeral `ca` cert):
   - Verifies that omitting the ephemeral CA fails TLS validation (confirming TLS verification is never suppressed).
   - Verifies that direct HTTP access to Spring bypassing the proxy is rejected (`403`).
   - Verifies the React SPA, `/api/health/live`, `/api/health/ready`, `/api/exercises`, and `Host` / `X-Forwarded-Host` protections over HTTPS.
   - Verifies `JSESSIONID` carries `Secure`, `HttpOnly`, and `SameSite=Lax`, rotates on login, emits `Strict-Transport-Security`, enforces CSRF on writes and logout, preserves A/B data ownership, and enforces login `429` + `Retry-After` even when rotating spoofed forwarding headers.

**Browser HTTPS limitation:** Headless Chrome on Windows relies on the Windows OS certificate trust store. Because this project forbids modifying the system trust store or suppressing TLS verification (`--ignore-certificate-errors`), browser-level HTTPS trust was not claimed; browser rendering/interaction was verified over loopback HTTP (`demo-smoke.mjs`), and TLS/HTTPS proxy behavior was verified with strict CA validation via Node `https` (`https-proxy-rehearsal.mjs`).

## Health checking

Minimal read-only health endpoints are exposed without adding Spring Boot Actuator:
- `GET /api/health/live`: liveness probe returning `200 {"status":"UP"}` with `Cache-Control: no-store` without querying the database.
- `GET /api/health/ready`: readiness probe gating on both Spring `ApplicationReadyEvent` (`acceptingTraffic`) and `SELECT 1` with a 2-second query timeout, returning `200 {"status":"UP"}` or `503 {"status":"DOWN"}` with `Cache-Control: no-store`.
- Neither endpoint exposes JDBC URLs, credentials, SQL exceptions, stack traces, profiles, or server metadata. Non-`GET` methods, `/api/health/*` subpaths, and `/actuator/**` remain denied.

## Security headers, audit logging, and reverse proxy blueprints

- Spring Security sets `Content-Security-Policy` (`default-src 'none'; frame-ancestors 'none'; base-uri 'none'; form-action 'none'`), `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, `Permissions-Policy`, and `Strict-Transport-Security` (only when `request.isSecure()` is true).
- [private_https_proxy.mjs](private_https_proxy.mjs) sets the strict production SPA CSP (`script-src 'self'; style-src 'self'` with zero `'unsafe-inline'` or `'unsafe-eval'`) on built frontend assets and limits proxied `/api` request bodies to 64 KB.
- `SecurityAuditLogger` (`com.gymtracker.security.audit`) logs single-line JSON security events without passwords, hashes, raw usernames/emails, session IDs, CSRF tokens, or proxy secrets.
- Full Nginx/Caddy sample blueprints and production documentation are in [deploy/reverse-proxy/README.md](../../deploy/reverse-proxy/README.md).

## Remaining public deployment risks (NO-GO)

Keep the demo private (`NO-GO` for public Internet deployment). Before any public deployment, address:
- CA-signed production TLS certificate management, renewal automation, and real browser HTTPS verification on a dedicated domain.
- Production-grade reverse proxy (e.g., Nginx/Caddy/ALB) with strict TLS ciphers, connection/request size limits, security headers (including CSP), and network-level isolation (private subnet/firewall) so the backend and MySQL are unreachable from untrusted networks.
- Distributed/edge rate limiting and bot/abuse protection if scaling beyond one backend instance, plus externalized session storage if multi-instance sticky sessions are not used.
- Registration `409` account-enumeration review, email verification, and password reset/recovery flows.
- Remote database certificate hostname verification (`VERIFY_IDENTITY`), secrets management, structured audit logging/monitoring, alerting, and backup/restore drills.

This workflow never accesses `gym_tracker` or its backup.
