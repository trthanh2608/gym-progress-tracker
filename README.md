# Gym Progress Tracker

A full-stack personal fitness and nutrition tracking application built with a **React + Vite** single-page application and a **Java 17 + Spring Boot 3.5.16** REST API backed by **MySQL 8.0**. Users sign in via stateful HTTP sessions to record workouts and exercise sets, inspect per-exercise strength progression, log daily macronutrients, and monitor body-weight trends.

![React](https://img.shields.io/badge/React-%5E19.2.8-20232A?logo=react&logoColor=61DAFB)
![Vite](https://img.shields.io/badge/Vite-%5E8.3.0-646CFF?logo=vite&logoColor=white)
![Java](https://img.shields.io/badge/Java-17-ED8B00?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.5.16-6DB33F?logo=springboot&logoColor=white)
![Spring Security](https://img.shields.io/badge/Spring%20Security-6.5.11-6DB33F?logo=springsecurity&logoColor=white)
![MySQL](https://img.shields.io/badge/MySQL-8.0-4479A1?logo=mysql&logoColor=white)

> **Project Status:** Under active portfolio development for **local development** and **isolated demo/rehearsal verification**. No live hosted deployment exists, and public production deployment and real-database cutover remain **`NO-GO`** (see [Deployment Status and Limitations](#deployment-status-and-limitations)).

---

## Features

- **User Registration and Login**: Account registration (`POST /api/auth/register`) and session sign-in (`POST /api/auth/login`) using BCrypt hashing, `HttpOnly` `JSESSIONID` cookies, `X-CSRF-TOKEN` validation, session/CSRF rotation on login, and automatic `401` expiry handling that preserves the active section hash across re-authentication.
- **Overview Dashboard**: KPI summary cards paired with [Body Weight Trend Chart](frontend/src/components/BodyWeightTrendChart.jsx), [Daily Nutrition Summary](frontend/src/components/DailyNutritionSummary.jsx), and [Workout Insights](frontend/src/components/WorkoutInsights.jsx), computed client-side from shared user collections.
- **Workout Logging and History**: Create workouts with an initial weighted or bodyweight set (`weight >= 0`, whole-number `reps >= 1`), manage nested sets via modal Add/Edit/Delete dialogs (`/api/exercise-sets`), and remove dependency-free workouts (`/api/workout-logs/{id}`).
- **Exercise Catalog and Progress Tracking**: Browse the seeded exercise catalog (`GET /api/exercises`) with bundled same-origin anatomical muscle-target illustrations (`frontend/src/assets/exercises/`), live preview in `WorkoutForm`, compact thumbnails in `WorkoutHistory`, and per-exercise heaviest-set strength progression charts (`GET /api/exercises/{id}/progress`) across `7 Days`, `30 Days`, `90 Days`, and `All Time` filters.
- **Nutrition Logging and Daily Insights**: Log, edit, and delete meals (calories, protein, carbs, fat, and date), distinguishing genuine numeric `0` values from missing macros, with a date-selectable `DailyNutritionSummary` (`Today`/`Latest` shortcuts) and chronologically grouped `NutritionHistory`.
- **Body-Weight Tracking**: Log, edit, and delete decimal/sub-1 kg weights (`BodyWeightForm`, `BodyWeightSummary`, `BodyWeightHistory`) with duplicate-date awareness and daily latest indicators.
- **Responsive and Accessible UI**: Kinetic Athletic dark/light design tokens with an **Auto / Dark / Light** `ThemeToggle` (persisting only the non-sensitive `gym-theme` UI preference), keyboard navigation with `:focus-visible`, native `<dialog>` focus restoration, request cancellation, and single live-region Retry recovery.

---

## Screenshots and Demo

No hosted demo URL or repository screenshots are currently included. The application runs locally via standard development setup or through the isolated loopback demo launcher (`python -B backend/demo/run_demo.py --mysql-bin ... --serve`).

---

## Technology Stack

### Frontend
- **React (`^19.2.8`) & React DOM (`^19.2.8`)**: Pure JavaScript/JSX SPA (`"type": "module"`) with zero third-party routing, global state, or charting dependencies.
- **Vite (`^8.3.0`) & `@vitejs/plugin-react` (`^6.1.1`)**: Local development server with `/api` proxy and static `dist/` production bundling.
- **CSS**: Co-located component stylesheets with light/dark semantic tokens in [`frontend/src/index.css`](frontend/src/index.css).

### Backend
- **Java `17` & Spring Boot `3.5.16`**: REST controllers, Bean Validation, Spring Data JPA/Hibernate, and health probes (`/api/health/live`, `/api/health/ready`).
- **Spring Security `6.5.11`**: Stateful `HttpSession` + CSRF token repository, BCrypt password hashing, custom `AuthRateLimitFilter`, `TrustedProxyFilter`, security headers, and JSON `SecurityAuditLogger`.

### Database
- **MySQL `8.0`**: Local development, isolated disposable demo, and rehearsed schemas (`mysql-connector-j`; `ddl-auto: validate` in `demo`, `private-prod`, and `cutover` profiles).
- **H2 (`com.h2database:h2`)**: Test-scoped embedded in-memory database used exclusively by the isolated `database-it` Maven integration profile.

### Development, Testing, and CI Tools
- **Frontend**: Node.js `24` (CI target), ESLint `^10.10.0` (`eslint.config.js`), built-in `node:test` runner, and headless Chrome/Edge browser tests.
- **Backend**: Apache Maven (`mvn` CLI; see [`backend/pom.xml`](backend/pom.xml)), JUnit 5, Spring MockMvc, and Failsafe `*IT` integration tests.
- **CI / Maintenance**: GitHub Actions ([`.github/workflows/ci.yml`](.github/workflows/ci.yml)) and Dependabot ([`.github/dependabot.yml`](.github/dependabot.yml)).

---

## Architecture

- **Local Development Topology**: Vite (`http://localhost:5173`) serves the React app and proxies `^/api(?:/|$)` requests to `http://127.0.0.1:${GYM_API_PORT:-8080}`, keeping cookies same-origin.
- **Deployment / Rehearsal Topology**: A TLS-terminating reverse proxy serves the static `frontend/dist/` bundle with strict CSP and forwards `/api/**` over a trusted-proxy boundary (`X-Proxy-Secret`, `X-Forwarded-*`) to Spring Boot bound on loopback/private IP (`trusted-proxy` mode).

```mermaid
flowchart LR
    Browser["Browser / React 19 SPA"] -->|"Local Dev (http://localhost:5173)"| Vite["Vite Dev Proxy (/api -> 127.0.0.1:8080)"]
    Browser -->|"Rehearsal / Deployment (HTTPS)"| Proxy["HTTPS Reverse Proxy (Static dist/ + /api proxy)"]
    Vite -->|"HTTP /api/**"| TPF
    Proxy -->|"Trusted Proxy + X-Proxy-Secret"| TPF

    subgraph API["Spring Boot 3.5.16 Backend (Java 17)"]
        TPF["TrustedProxyFilter"] --> CSRF["CsrfFilter + AuthRateLimitFilter"]
        CSRF --> Auth["SecurityFilterChain\n(HttpSession JSESSIONID + Ownership)"]
        Auth --> Domain["Controllers / Services / JPA"]
        TPF -. "security events" .-> Audit["SecurityAuditLogger"]
        CSRF -. "auth / rate-limit events" .-> Audit
    end

    Domain -->|"JDBC"| DB[("MySQL 8.0")]
```

---

## Repository Structure

```text
gym-progress-tracker/
├── .github/
│   ├── workflows/ci.yml               # Independent frontend and backend CI jobs
│   └── dependabot.yml                 # Weekly grouped npm, Maven, and Actions updates
├── backend/
│   ├── demo/                          # Isolated disposable MySQL demo & HTTPS proxy rehearsal
│   ├── migration-review/              # Schema review, backup guides, & Strategy B Flyway artifacts
│   ├── src/
│   │   ├── main/java/com/gymtracker/  # Config, security filters, controllers, DTOs, services, models, repositories
│   │   ├── main/resources/            # application.yml, dev, demo, private-prod, cutover profiles & logback-spring.xml
│   │   └── test/                      # Unit, MockMvc, HTTP session, H2 *IT, & MySQL rehearsal tests
│   ├── AUTHENTICATION.md              # Backend auth, session, CSRF, proxy, & header reference
│   ├── DATABASE_CONSTRAINTS.md        # Schema & constraint audit
│   ├── DATABASE_TESTING.md            # Isolated H2 integration test guide
│   └── pom.xml
├── deploy/
│   ├── monitoring/                    # Audit logging & health probe monitoring blueprint
│   ├── reverse-proxy/                 # Nginx & Caddy reference blueprints + SPA CSP docs
│   ├── CONFIGURATION_AND_PROFILES.md  # Profile separation & fail-closed env-var contract
│   └── STRATEGY_B_CUTOVER_CHECKLIST.md# Migration & backup readiness checklist (NO-GO)
├── frontend/
│   ├── public/                        # Static SVG icons
│   ├── src/                           # React components, hooks, api.js, CSS, & pure helpers
│   ├── tests/                         # Unit, mocked-API, & headless browser tests
│   ├── AUTHENTICATION.md              # Frontend auth, CSRF, 401 expiry, & 429 client reference
│   ├── README.md                      # Frontend-specific setup & script guide
│   ├── eslint.config.js
│   ├── package.json
│   └── vite.config.js
├── .gitattributes                     # LF default line endings (CRLF for .bat/.cmd)
├── .gitignore
└── README.md
```

---

## Getting Started

### Prerequisites

- **JDK 17+** (`JAVA_HOME` configured) and **Apache Maven** (`mvn` / `mvn.cmd`)
- **Node.js 24** and **npm** (satisfies `vite` and `eslint` requirements)
- **MySQL 8.0**
- **Google Chrome** or **Microsoft Edge** (only needed if running frontend headless browser tests locally)
- **Python 3** and **OpenSSL** (only needed for the optional disposable demo / `--https-rehearsal` scripts)

### Option A — Standard Local Development

> **Safer Alternative for Trying the App:** If you want to explore the application without using an existing local MySQL `gym_tracker` database, use **Option B (Isolated Disposable Demo)** below instead.

1. **Ensure a dedicated local MySQL development schema exists**:

```sql
CREATE DATABASE IF NOT EXISTS gym_tracker;
```

`CREATE DATABASE IF NOT EXISTS` does **not** reset or clear an existing `gym_tracker` database; treat any pre-existing `gym_tracker` database as containing potentially valuable data rather than disposable or empty state. The base [`backend/src/main/resources/application.yml`](backend/src/main/resources/application.yml) is fail-safe by default (`ddl-auto: validate`, `sql.init.mode: never`, empty CORS allowlist). Local development uses the explicit `dev` profile ([`backend/src/main/resources/application-dev.yml`](backend/src/main/resources/application-dev.yml)), which connects to `jdbc:mysql://localhost:3306/gym_tracker` using `DB_USERNAME` (default `root`) and `DB_PASSWORD`, allows CORS from `http://localhost:5173`, and idempotently seeds 9 catalog exercises from [`backend/src/main/resources/db/dev-exercises.sql`](backend/src/main/resources/db/dev-exercises.sql).

2. **Set the database password and start the backend with the `dev` profile** (`http://localhost:8080`):

> **Database Startup Safety Warning:** The `dev` profile in `application-dev.yml` configures `spring.jpa.hibernate.ddl-auto: update` and `spring.sql.init.mode: always` (with `defer-datasource-initialization: true` and `data-locations: classpath:db/dev-exercises.sql`). Starting Spring Boot with `dev` can **alter an existing schema** via Hibernate and execute the seed script on startup. Do **not** run the `dev` profile against an existing database containing important data without first reviewing startup/initialization configuration and scripts, verifying schema compatibility, and creating and verifying an independent backup. Never point automated tests at an existing `gym_tracker` database.

```powershell
# PowerShell
$env:DB_PASSWORD = '<your-local-dev-mysql-password>'
Set-Location backend
mvn.cmd spring-boot:run "-Dspring-boot.run.profiles=dev"
```

*(macOS/Linux: `export DB_PASSWORD='<your-local-dev-mysql-password>' && cd backend && mvn spring-boot:run -Dspring-boot.run.profiles=dev`.)*

3. **Install dependencies and start the frontend** (`http://localhost:5173`) in a second terminal:

```powershell
# PowerShell
Set-Location frontend
npm.cmd ci
npm.cmd run dev
```

*(macOS/Linux: `cd frontend && npm ci && npm run dev`.)*

Open `http://localhost:5173`. Keep using `localhost` consistently (do not mix `localhost` and `127.0.0.1`) so session cookies match the origin.

### Option B — Isolated Disposable Demo (Windows, Safer Route for Trying the App)

For trying or demonstrating the application without touching any existing development `gym_tracker` database, [`backend/demo/README.md`](backend/demo/README.md) provides a separate launcher that initializes an ephemeral MySQL 8.0 instance inside `backend/target/` with generated credentials and synthetic data (`ddl-auto: validate`, `sql.init.mode: never`):

```powershell
Set-Location frontend; npm.cmd ci; Set-Location ..
python -B backend/demo/run_demo.py --mysql-bin '<path-to-mysql-8.0-bin>' --serve
```

---

## Environment Configuration

Local development and tooling environment variables read directly by the codebase:

| Variable | Component | Default | Purpose |
| --- | --- | --- | --- |
| `DB_USERNAME` | `backend` (`application-dev.yml`) | `root` | MySQL username for the `dev` profile (empty by default in base `application.yml`). |
| `DB_PASSWORD` | `backend` (`application-dev.yml`) | Empty string | MySQL password for the `dev` profile. Never commit secrets. |
| `GYM_API_PORT` | `frontend/vite.config.js` | `8080` | Backend port (`1024`–`65535`) for Vite's dev `/api` proxy. |
| `CHROME_BIN` | `frontend/tests/support/browser.mjs` | Auto-detected | Optional Chrome/Chromium/Edge binary path for frontend browser tests. |
| `GYM_PROGRESS_CHROME_NO_SANDBOX` | `frontend/tests/support/browser.mjs` | Unset | Set to `1` on Linux environments needing `--no-sandbox` for `runBrowserScenario` suites (`tests/csp.browser.test.mjs` only passes `--no-sandbox` when UID is `0`). |

For `private-prod` (`GYM_PROD_DB_*`, `GYM_PROXY_*`, `GYM_LOG_DIR`, `GYM_SESSION_TIMEOUT`) and `demo` variables, see [`deploy/CONFIGURATION_AND_PROFILES.md`](deploy/CONFIGURATION_AND_PROFILES.md) and [`backend/demo/README.md`](backend/demo/README.md).

---

## Testing and Quality Checks

All automated checks below run strictly against mocks, isolated temporary browser profiles, or ephemeral in-memory H2 databases — **never** against a developer's MySQL `gym_tracker` database.

```powershell
# Frontend (from frontend/) — run test and build sequentially, not concurrently
Set-Location frontend
npm.cmd run lint    # ESLint flat config
npm.cmd test        # node --test: unit, validation, mocked-API, and headless browser suites
npm.cmd run build   # Static production bundle to frontend/dist/

# Backend (from backend/)
Set-Location ..\backend
mvn.cmd -B test                   # Unit, MockMvc, security, & HTTP session tests (excludes mysqlrehearsal)
mvn.cmd -B -Pdatabase-it verify   # Isolated embedded H2 persistence & constraint integration tests (*IT)
```

- **Unit vs. Browser vs. Integration tests**: Frontend `npm test` runs pure Node unit tests alongside headless Chrome/Edge browser scenarios (skipped cleanly via `{ skip: !chrome }` if no browser executable is installed). Backend `mvn -B test` runs unit/MockMvc suites without MySQL, while `mvn -B -Pdatabase-it verify` creates uniquely named `jdbc:h2:mem:` databases via [`IsolatedDatabaseConfig.java`](backend/src/test/java/com/gymtracker/integration/IsolatedDatabaseConfig.java) without loading `application.yml`.
- **CI checks**: [`.github/workflows/ci.yml`](.github/workflows/ci.yml) runs `npm audit --audit-level=high`, `npm run lint`, `npm test`, and `npm run build` on `ubuntu-24.04` with Node `24` + Chrome, and `mvn -B -C -f backend/pom.xml test` + `mvn -B -C -f backend/pom.xml -Pdatabase-it verify` on `ubuntu-24.04` with Temurin JDK `17`.

---

## Security

Key implemented controls (for full implementation contracts and test coverage, see [`backend/AUTHENTICATION.md`](backend/AUTHENTICATION.md) and [`frontend/AUTHENTICATION.md`](frontend/AUTHENTICATION.md)):

- **Session-Based Authentication (Not JWT)**: Uses server-side `HttpSession` + `JSESSIONID` with cookie-only tracking (`server.servlet.session.tracking-modes: cookie`) and session ID rotation on login (`ChangeSessionIdAuthenticationStrategy`). Default local development (`application.yml`) configures `HttpOnly=true`, `Secure=true`, `SameSite=Lax`, `Path=/`, and a `30m` timeout, though local runtime overrides (such as loopback-only `--server.servlet.session.cookie.secure=false` for HTTP clients that reject `Secure` cookies) can disable `Secure` in local dev. By contrast, `demo` (`DemoDatabaseConfig`) rejects weakened `Secure`, `HttpOnly`, or `SameSite=Lax` cookie settings at startup, and `private-prod` (`PrivateProdConfig`) enforces `cookie`-only tracking, `JSESSIONID`, `Path=/`, `HttpOnly`, `Secure`, `SameSite=Lax`, and `GYM_SESSION_TIMEOUT` (`5m`–`120m`) fail-closed.
- **CSRF Protection**: `HttpSessionCsrfTokenRepository` enforces `X-CSRF-TOKEN` on state-changing routes (including `/api/auth/login`, `/api/auth/register`, `/api/auth/logout`); the frontend retrieves a fresh uncached token before each non-`GET`/`HEAD`/`OPTIONS` request.
- **Authorization & User Ownership**: Protected endpoints require authentication (`denyAll()` fallback); all domain services (`WorkoutLogService`, `ExerciseSetService`, `NutritionLogService`, `BodyWeightLogService`) derive ownership solely from `SecurityContextHolder` (`SessionUser.id()`), including all `ExerciseSet` CRUD and progress queries.
- **Password Hashing**: `BCryptPasswordEncoder` enforcing `8+` Unicode code points and `<= 72` UTF-8 bytes on registration, with dummy BCrypt checks on unknown/non-BCrypt accounts.
- **Rate Limiting**: `AuthRateLimitFilter` + `InMemoryAuthRateLimiter` running after `CsrfFilter` (defaults: `10/60s` login, `5/15m` register, `60/60s` CSRF), returning `429` + `Retry-After`.
- **Security Headers**: Backend sets strict API headers (`Content-Security-Policy: default-src 'none'...`, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, `Permissions-Policy`, conditional HSTS); strict SPA CSP (`script-src 'self'; style-src 'self'`) is enforced at the reverse proxy layer.
- **Trusted Proxy & Audit Logging**: `TrustedProxyFilter` ignores forwarding headers in `direct` mode (default local dev) and enforces CIDR, `allowed-hosts`, `X-Forwarded-Proto`/`Port`/`For`, and constant-time `X-Proxy-Secret` checks in `trusted-proxy` mode; `SecurityAuditLogger` emits redacted JSON security events.

Default `application.yml` is fail-safe (`ddl-auto: validate`, `show-sql: false`, `sql.init.mode: never`, empty CORS allowlist). Activate the local development profile explicitly with `--spring.profiles.active=dev` (`application-dev.yml`) when developing against a local MySQL instance; `private-prod` (`PrivateProdConfig`) enforces additional fail-closed secret, TLS, logging, and proxy hardening.

---

## Deployment Status and Limitations

- **Current Scope**: Local development and isolated loopback rehearsal (`backend/demo/README.md`) only. Deployment blueprints exist under [`deploy/`](deploy/CONFIGURATION_AND_PROFILES.md), and no public deployment is running.
- **Public Deployment Status — `NO-GO`**: Requires external CA-managed TLS automation, distributed rate limiting and externalized session storage beyond single-JVM state, email verification/password reset flows, WAF/DDoS protection, external secret management, and log aggregation/alerting.
- **Database Cutover Status — `NO-GO`**: Real `gym_tracker` Strategy B migration remains strictly unapproved until every backup/restore and preflight requirement in [`deploy/STRATEGY_B_CUTOVER_CHECKLIST.md`](deploy/STRATEGY_B_CUTOVER_CHECKLIST.md) is independently verified and signed off.
- **Implemented Functional Boundaries**: Single-JVM in-memory sessions and rate limits (reset on restart), legacy non-BCrypt accounts blocked without plaintext fallback, and no self-service password reset, email verification, or data export.

---

## CI and Dependency Maintenance

- **Continuous Integration ([`.github/workflows/ci.yml`](.github/workflows/ci.yml))**: Triggers on `push` to `main`, `pull_request` to `main`, and `workflow_dispatch` with minimal `permissions: { contents: read }`. Runs two independent jobs on `ubuntu-24.04` (`frontend` and `backend`) using isolated unit, mocked-API browser, and H2 tests with zero MySQL connection or secrets.
- **Dependabot ([`.github/dependabot.yml`](.github/dependabot.yml))**: Weekly Monday checks across `npm` (`/frontend`), `maven` (`/backend`), and `github-actions` (`/`), grouping compatible minor/patch updates while keeping major updates separate.

---

## Author and License

- **Author**: `trthanh2608` — [https://github.com/trthanh2608/gym-progress-tracker](https://github.com/trthanh2608/gym-progress-tracker)
- **License**: No license is granted for this repository. All rights remain reserved; no permission is granted for reuse, redistribution, or modification.

---

## Documentation

- [Frontend Overview & Scripts](frontend/README.md)
- [Frontend Authentication Architecture](frontend/AUTHENTICATION.md)
- [Backend Authentication & Security Architecture](backend/AUTHENTICATION.md)
- [Database Integration Testing Guide](backend/DATABASE_TESTING.md)
- [Database Constraint Audit](backend/DATABASE_CONSTRAINTS.md)
- [Disposable Demo & Local HTTPS Rehearsal](backend/demo/README.md)
- [Configuration Profiles & Secret Hardening](deploy/CONFIGURATION_AND_PROFILES.md)
- [Reverse Proxy, Security Headers & CSP Blueprint](deploy/reverse-proxy/README.md)
- [Monitoring & Alerting Blueprint](deploy/monitoring/README.md)
- [Strategy B Cutover Checklist (`NO-GO`)](deploy/STRATEGY_B_CUTOVER_CHECKLIST.md)
