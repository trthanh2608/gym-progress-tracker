# Configuration Profiles, Secret Hardening, and Log Pipeline Blueprint

> **Operational Status:**
> - **Local Development & Disposable Demo / Private HTTPS Rehearsal:** Ready on loopback / isolated disposable MySQL (`NO` touch to `gym_tracker` or DPAPI backups).
> - **Real `gym_tracker` Migration (Strategy B):** **NO-GO** until every item in [STRATEGY_B_CUTOVER_CHECKLIST.md](STRATEGY_B_CUTOVER_CHECKLIST.md) is independently verified and approved.
> - **Public Internet Deployment:** **NO-GO** (see blockers in [reverse-proxy/README.md](reverse-proxy/README.md)).

## 1. Environment Profile Separation

Gym Progress Tracker enforces strict profile separation so production templates never inherit insecure local development defaults:

| Aspect | Default (Fail-Safe) | `dev` (Local Dev) | `demo` | `private-prod` (Template) | `cutover` |
| --- | --- | --- | --- | --- | --- |
| Primary config | `application.yml` | `application-dev.yml` (`--spring.profiles.active=dev`) | `application-demo.yml` + `DemoDatabaseConfig` | `application-private-prod.yml` + `PrivateProdConfig` | `application-cutover.yml` (untouched) |
| Datasource guard | `localhost:3306/gym_tracker` (`useSSL=true`, empty user/pass) | Local `localhost:3306/gym_tracker` (`DB_USERNAME`/`DB_PASSWORD`, default `root`) | Loopback ephemeral `gym_demo_*` verified by UUID/datadir/grants/indexes | Validated private/loopback target via `GYM_PROD_DB_*` + `SELECT 1, DATABASE()` | Explicit `GYM_CUTOVER_DB_*` + `VERIFY_IDENTITY` |
| `ddl-auto` | `validate` | `update` | `validate` (enforced fail-closed) | `validate` (enforced fail-closed) | `validate` |
| `sql.init.mode` | `never` | `always` (`db/dev-exercises.sql`) | `never` (enforced fail-closed) | `never` (enforced fail-closed) | `never` |
| `spring.flyway.enabled` | `false` | `false` | `false` (enforced fail-closed) | `false` (enforced fail-closed) | `false` |
| `show-sql` / bind logging | `false` / `OFF` | `true` / dev debug | `false` / `OFF` | `false` / `OFF` (enforced fail-closed) | `false` / `OFF` |
| `server.address` | Default | Default | `127.0.0.1` | Loopback or RFC1918/RFC4193 IP only (default `127.0.0.1`) | Managed externally |
| `gym.security.proxy.mode` | `direct` | `direct` | `direct` (or `trusted-proxy` in `--https-rehearsal`) | `trusted-proxy` + `require-trusted-proxy=true` + secret >= 32 chars | Default unless configured |
| `gym.security.cors.allowed-origins` | `[]` | `["http://localhost:5173"]` | Inherited or overridden | `[]` (enforced empty — same-origin `/api` required) | Inherited |
| Rate limiting | Enabled (`true`) | Enabled (`true`) | Enabled (`true`, enforced fail-closed) | Enabled (`true`, enforced fail-closed) | Enabled |
| Logback output | Console (`CONSOLE` + JSON `AUDIT_CONSOLE`) | Console (`CONSOLE` + JSON `AUDIT_CONSOLE`) | Console (`CONSOLE` + JSON `AUDIT_CONSOLE`) | Console + rotated files (`gym-tracker-app.log` & `gym-tracker-security-audit.log`) | Standard |

---

## 2. `private-prod` Environment Variables

> Never print, commit, or log secret values. Keep all secrets in an external secret store or restricted service environment file (`0600` / restricted ACLs), outside Git and outside `frontend/` build variables.

### Mandatory Environment Variables

| Variable | Purpose | Fail-Closed Validation Rule |
| --- | --- | --- |
| `GYM_PROD_DB_HOST` | Private MySQL hostname or IP literal | Must be non-blank and a valid hostname/IP literal (no wildcards or whitespace). |
| `GYM_PROD_DB_PORT` | MySQL TCP port | Integer `1..65535`. |
| `GYM_PROD_DB_SCHEMA` | Target database schema name | Matches `^[a-zA-Z0-9_]{1,64}$`. |
| `GYM_PROD_DB_USER` | Least-privilege application DB user | Matches `^[a-zA-Z0-9_.-]{1,64}$` and **cannot** be `root`. |
| `GYM_PROD_DB_PASSWORD` | Application DB user password | Non-blank, >= 16 characters, no whitespace, and no placeholder/weak markers. Never logged or included in errors. |
| `GYM_PROXY_TRUSTED_PROXIES` | Comma-separated proxy IPs / CIDRs | Non-empty; every item must be loopback (`127.0.0.1`, `::1`, or loopback IPv4 `/24`–`/32`), RFC1918 IPv4 (`/24`–`/32`), or RFC4193 IPv6 ULA (`/64`–`/128`) in canonical form. Rejects public CIDRs (`128.0.0.0/1`, `2000::/3`), broad subnets (`/0`–`/23` IPv4, `/0`–`/63` IPv6), and host-bit CIDRs (`10.0.0.5/24`). |
| `GYM_PROXY_ALLOWED_HOSTS` | Comma-separated accepted HTTPS hostnames | Non-empty explicit hostnames (no `*` wildcards). |
| `GYM_PROXY_SHARED_SECRET` | Shared boundary secret (`X-Proxy-Secret`) | Non-blank, >= 32 characters, no whitespace, no placeholder markers. Verified in constant time. |
| `GYM_LOG_DIR` | Explicit absolute directory for rotated logs | Mandatory in `private-prod`. Validated before Logback initializes (`PrivateProdLoggingEnvironmentPostProcessor`): must be an explicit absolute path (non-root) with zero `..` traversal or control characters. |

### Optional Environment Variables

| Variable | Default | Purpose & Validation |
| --- | --- | --- |
| `GYM_PROD_DB_SSL_MODE` | `VERIFY_IDENTITY` | Only `VERIFY_IDENTITY` or `VERIFY_CA` allowed. Rejects `DISABLED`, `PREFERRED`, `REQUIRED`. |
| `GYM_SERVER_ADDRESS` | `127.0.0.1` | Bind address; must be loopback (`127.0.0.1`/`::1`) or RFC1918/RFC4193 private IP. Rejects `0.0.0.0` and `::`. |
| `GYM_SERVER_PORT` | `8080` | Bind port; integer `1024..65535`. |
| `GYM_SESSION_TIMEOUT` | `30m` | Session idle timeout; must be between `5m` and `120m`. |
| `GYM_LOG_APP_MAX_FILE_SIZE` | `10MB` | Max size per application log segment before rotation. |
| `GYM_LOG_APP_MAX_HISTORY` | `30` | Maximum rotated application log history count. |
| `GYM_LOG_APP_TOTAL_SIZE_CAP` | `500MB` | Total disk budget for application log archives. |
| `GYM_LOG_AUDIT_MAX_FILE_SIZE` | `10MB` | Max size per security audit JSON log segment. |
| `GYM_LOG_AUDIT_MAX_HISTORY` | `90` | Maximum rotated security audit log history count. |
| `GYM_LOG_AUDIT_TOTAL_SIZE_CAP` | `1GB` | Total disk budget for security audit archives. |

### Forbidden Overrides in `private-prod`

Startup fails closed immediately if any of the following are supplied:
- `SPRING_DATASOURCE_URL`, `SPRING_DATASOURCE_USERNAME`, `SPRING_DATASOURCE_PASSWORD`, `SPRING_DATASOURCE_JNDI_NAME` overrides (only the validated JDBC URL assembled by `PrivateProdConfig` is permitted).
- `SPRING_JPA_HIBERNATE_DDL_AUTO` != `validate`, `SPRING_JPA_GENERATE_DDL=true`, `SPRING_JPA_SHOW_SQL=true`, `SPRING_SQL_INIT_MODE` != `never`, `SPRING_FLYWAY_ENABLED=true`, `SPRING_FLYWAY_BASELINE_ON_MIGRATE=true`, `SPRING_FLYWAY_CLEAN_DISABLED=false`.
- `SERVER_FORWARD_HEADERS_STRATEGY` != `none` (Spring's generic forward header filter is rejected; only `TrustedProxyFilter` is trusted).
- `GYM_SECURITY_RATE_LIMIT_ENABLED=false`.
- Non-empty `GYM_SECURITY_CORS_ALLOWED_ORIGINS`.
- Cookie weakening (`secure=false`, `http-only=false`, `same-site` != `lax`, `tracking-modes` != `cookie`, cookie `name` != `JSESSIONID`, cookie `path` != `/`).
- SQL/bind logging enabled (`logging.level.org.hibernate.SQL` or `org.hibernate.orm.jdbc.bind` != `OFF`).
- Combining `private-prod` with `demo` or `cutover`.

---

## 3. Session, Cookie, and CSRF Hardening

Session-based stateful authentication is intentionally preserved (no JWT migration):
- **Session Tracking**: `server.servlet.session.tracking-modes: cookie` forbids URL-rewritten `;jsessionid=` session identifiers.
- **Cookie Scope & Attributes**: Explicit `JSESSIONID`, `Path=/`, `HttpOnly=true`, `Secure=true`, `SameSite=Lax`.
  - Why `SameSite=Lax`? Same-origin `/api` requests over HTTPS carry `JSESSIONID` cleanly while blocking cross-site `POST/PUT/DELETE` cookie transmission and allowing top-level navigation. Paired with Spring Security's `HttpSessionCsrfTokenRepository` (`X-CSRF-TOKEN` header), state-changing requests remain strictly protected against CSRF.
- **Session Fixation & Logout**: `CompositeSessionAuthenticationStrategy` runs `ChangeSessionIdAuthenticationStrategy` + `CsrfAuthenticationStrategy` on login; logout invalidates the HTTP session, clears the `SecurityContext`, deletes `JSESSIONID` (`Max-Age=0`), and preserves anonymous CSRF enforcement.
- **Session Timeout**: Explicitly bounded (`30m` default; `5m..120m` enforced in `private-prod`).
- **Log Redaction**: Session IDs, CSRF tokens, cookies, passwords, BCrypt hashes, raw usernames, and raw emails are never emitted to application or audit logs.

---

## 4. Trusted Proxy IP & CIDR Configuration

`TrustedProxyProperties` and `TrustedProxyFilter` enforce a narrow, fail-closed proxy boundary:
- **Permitted proxy addresses/ranges:** Single loopback or RFC1918/RFC4193 private host IPs, or narrow canonical subnets: IPv4 loopback/RFC1918 `/24`–`/32`, `::1/128`, and RFC4193 Unique Local IPv6 `/64`–`/128`.
- **Why broad/public ranges are rejected:** Public CIDRs (`128.0.0.0/1`, `2000::/3`, `203.0.113.0/24`) and overly broad private subnets (`10.0.0.0/8`, `172.16.0.0/12`, `192.168.0.0/16`, `fd00::/8`) can contain ordinary client devices rather than dedicated reverse proxies. Because right-to-left `X-Forwarded-For` walking skips any trusted-proxy hop, trusting a client's subnet as a proxy would allow clients to spoof `X-Forwarded-For` and bypass rate limits.
- Supports single IPv4 literals (`127.0.0.1`), compressed/expanded IPv6 (`::1`), and IPv4-mapped IPv6 literals (`::ffff:127.0.0.1`, `::ffff:7f00:1`, normalized consistently to IPv4). Uniformly rejects `%` IPv6 zone IDs, DNS hostnames (zero DNS lookups), wildcards (`0.0.0.0`, `::`, `*.example.com`), and host-bit CIDRs (`10.0.0.5/24`).
- `private-prod` fails closed unless `mode=trusted-proxy`, `require-trusted-proxy=true`, `trusted-proto=https`, valid `trusted-proxies` + `allowed-hosts` are present, and `shared-secret` has >= 32 characters without placeholder markers.
- `TrustedProxyFilter` prevents direct backend calls (`403`), strips spoofed client `X-Forwarded-For` prefixes via right-to-left hop walking against trusted proxy networks, and exposes only the verified client IP to `AuthRateLimitFilter`.
- `PrivateProdConfig` and `SecurityConfig` bind configuration through Spring Boot `Binder` so relaxed-binding variants (camelCase, kebab-case, indexed lists, environment variables) cannot bypass startup guards.

---

## 5. Logback & Audit Log Pipeline

Configured in [logback-spring.xml](../backend/src/main/resources/logback-spring.xml) using the existing `logback-classic` runtime included by `spring-boot-starter-web` (**zero new Maven dependencies added**):
- **Pre-Logback validation (`M-4`):** `PrivateProdLoggingEnvironmentPostProcessor` validates `GYM_LOG_DIR` right after config loading and **before** `LoggingApplicationListener` initializes Logback, preventing relative or `..` traversal log paths from creating files on disk during a failing boot.
- **Non-`private-prod` (`!private-prod`)**: Writes standard console output and pure single-line JSON from `com.gymtracker.security.audit` to stdout (`AUDIT_CONSOLE`, `additivity="false"`), keeping dev/test/demo fast without creating untracked log files in the workspace.
- **`private-prod`**:
  - Application logs (`APP_FILE` + `APP_CONSOLE`) write to `${LOG_DIR}/gym-tracker-app.log` with gzipped `SizeAndTimeBasedRollingPolicy` (`10MB` max file size, `30` history, `500MB` cap).
  - Security audit logs (`AUDIT_FILE` + `AUDIT_CONSOLE`) write pure single-line JSON (`%msg%n`) to `${LOG_DIR}/gym-tracker-security-audit.log` (`additivity="false"`, `10MB` max file size, `90` history, `1GB` cap).
- **Resilience & failure visibility:** `SecurityAuditLogger` isolates appender runtime exceptions so authentication never breaks, while incrementing `getDroppedEventCount()` and emitting a rate-limited, secret-free diagnostic (`{"event":"AUDIT_LOG_WRITE_FAILURE","droppedEvents":...}`) to `stderr` rather than silently losing security visibility or recursing into the failing logger.

---

## 6. Implemented Functionality vs Blueprints

| Component | Status |
| --- | --- |
| Session/cookie attributes, fixation rotation, logout invalidation, CSRF | **Implemented & tested** |
| Configurable `CorsProperties`, `PrivateProdConfig`, `application-private-prod.yml` | **Implemented & unit/context-tested** (no real prod deployment run) |
| Trusted proxy IP & CIDR validation + header/direct-access defense | **Implemented & tested** |
| `SecurityAuditLogger` + `logback-spring.xml` separation/rotation | **Implemented & tested** (with temp-dir file tests) |
| `/api/health/live` and `/api/health/ready` | **Implemented & tested** |
| Nginx / Caddy configs (`deploy/reverse-proxy/*.example`) | **Reference templates** (local Node HTTPS proxy rehearsal tested via `--https-rehearsal`) |
| SIEM / Prometheus / Alertmanager / Loki log shipping & alerting | **Documentation blueprint only** — no external collector or SaaS account integrated or tested |
| Strategy B real `gym_tracker` migration & private/public deployment | **NO-GO** (checklist documented in [STRATEGY_B_CUTOVER_CHECKLIST.md](STRATEGY_B_CUTOVER_CHECKLIST.md)) |
