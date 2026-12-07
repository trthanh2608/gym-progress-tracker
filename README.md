# Gym Progress Tracker

A full-stack personal fitness and nutrition tracking web application built with React, Vite, Java 17, Spring Boot, Spring Security, and MySQL 8.0. Users authenticate via stateful sessions to log resistance-training workouts and sets, inspect per-exercise strength progression, record daily macronutrients, and monitor body-weight trends.

![React](https://img.shields.io/badge/React-%5E19.2.8-20232A?logo=react&logoColor=61DAFB)
![Vite](https://img.shields.io/badge/Vite-%5E8.3.0-646CFF?logo=vite&logoColor=white)
![Java](https://img.shields.io/badge/Java-17-ED8B00?logo=openjdk&logoColor=white)
![Spring Boot](https://img.shields.io/badge/Spring%20Boot-3.3.0-6DB33F?logo=springboot&logoColor=white)
![Spring Security](https://img.shields.io/badge/Spring%20Security-6.5.11-6DB33F?logo=springsecurity&logoColor=white)
![MySQL](https://img.shields.io/badge/MySQL-8.0-4479A1?logo=mysql&logoColor=white)

> **Project Status:** Personal full-stack developer portfolio project configured for local development and isolated loopback demo/rehearsal verification. Public Internet deployment and live database cutover are currently **not** approved (see [Deployment Status and Limitations](#deployment-status-and-limitations)).

---

## Screenshots

Screenshots and walkthrough demo media are intentionally omitted for now and will be added once captured using synthetic accounts and workout data from the isolated disposable demo (`--serve`).

---

## Features

### Authentication and Session Management
- User registration (`POST /api/auth/register`) and sign-in (`POST /api/auth/login`) with client and server validation, BCrypt hashing, and 72 UTF-8 byte boundary enforcement.
- Stateful server-side `HttpSession` persistence via `JSESSIONID` cookies, current-user restoration (`GET /api/auth/me`), and explicit logout (`POST /api/auth/logout`).
- Synchronized session and CSRF token rotation on login (`ChangeSessionIdAuthenticationStrategy` + `CsrfAuthenticationStrategy`).
- Automatic client handling of `401` session expiration while preserving the active section hash for re-authentication.

### Overview Dashboard
- Top-level KPI cards summarizing total workouts (with weekly log count), latest valid daily body weight, and latest dated nutrition record.
- Integrated [Body Weight Trend Chart](frontend/src/components/BodyWeightTrendChart.jsx), [Daily Nutrition Summary](frontend/src/components/DailyNutritionSummary.jsx), and [Workout Insights](frontend/src/components/WorkoutInsights.jsx) panels derived cleanly from shared session collections without redundant API calls.

### Workout and Exercise-Set Tracking
- Create workout sessions paired with an initial weighted or bodyweight set (`weight >= 0`, positive whole-number reps).
- Grouped workout history displaying nested exercise sets with modal Add, Edit, and Delete set dialogs (`POST`/`PUT`/`DELETE /api/exercise-sets`).
- Empty workout cleanup (`DELETE /api/workout-logs/{id}`), preventing accidental deletion (`409 Conflict`) while child sets exist.

### Exercise Progress Charts
- Browse the seeded exercise catalog (`GET /api/exercises`) and inspect private per-exercise strength progression (`GET /api/exercises/{id}/progress`).
- Custom responsive SVG chart plotting the heaviest set per workout date with `7 Days`, `30 Days`, `90 Days`, and `All Time` time-range filters and keyboard-accessible data points.

### Nutrition Tracking and Daily Insights
- Log, edit, and delete daily meal records (calories, protein, carbs, fat, and calendar date), preserving genuine numeric `0` values distinctly from missing nutrients.
- In-section `DailyNutritionSummary` defaulting to local today with a date picker plus `Today` and `Latest` shortcuts backed strictly by cached client state.
- Date-grouped `NutritionHistory` sorted chronologically descending with a `Today` badge, rendered vs. deduplicated entry counts, incomplete-macro indicators, per-day totals, and a trailing `Date unavailable` group for undated or malformed records.

### Body Weight Tracking and Trend Insights
- Log, edit, and delete decimal and sub-1 kg body-weight measurements with shared validation rules across create and edit flows.
- `BodyWeightSummary` panel displaying the latest valid daily representative measurement, previous valid day comparison, formatted change, and neutral direction indicator (`Increased`, `Decreased`, `Stable`, or `Unavailable`) matching Dashboard KPI calculations.
- Duplicate-date awareness without hiding or merging records: neutral summary notices, non-blocking duplicate-date hints in `BodyWeightForm`, and history card badges identifying multiple same-day records and the daily representative (`Daily latest`).

### Reliability, Accessibility, and Responsive UI
- Shared `useTrackerCollection` hooks across all sections to avoid redundant fetches during tab switching.
- Double-submit request locks, AbortController cancellation, Retry recovery buttons with single live-region ownership, and safe HTTP `400`/`403`/`404`/`409`/`429`/`5xx`/offline error normalization.
- Keyboard navigation with visible `:focus-visible` indicators, focus management in native `<dialog>` modals, semantic heading hierarchy, and light/dark `prefers-color-scheme` CSS tokens tested at desktop, tablet (`768px`), and mobile (`375px`, `320px`) viewports.

---

## Technology Stack

| Layer | Technology | Declared / Target Version | Notes |
| --- | --- | --- | --- |
| Frontend UI | React (`react`, `react-dom`) | `^19.2.8` *(declared)* | Pure JavaScript/JSX SPA; zero external routing, state, or chart dependencies |
| Frontend Build | Vite + `@vitejs/plugin-react` | `^8.3.0` / `^6.1.1` *(declared)* | Local `/api` dev proxy + static production bundle (`dist/`) |
| Frontend Linting | ESLint + React Hooks / Refresh plugins | `^10.10.0` *(declared)* | Flat config in `frontend/eslint.config.js` |
| Frontend Testing | Node.js built-in `node:test` + headless Chrome/Edge | Node.js `24` runtime *(demo/CI target)* | Pure unit tests plus mocked-API browser UI tests |
| Backend Runtime | Java + Spring Boot | Java `17` / Spring Boot `3.3.0` | `spring-boot-starter-web`, `validation`, `data-jpa`, `security` |
| Backend Security | Spring Security + BCrypt | `6.5.11` *(pinned in `pom.xml`)* | Stateful `HttpSession`, CSRF repository, custom rate-limit & proxy filters |
| Database & ORM | MySQL 8.0 + Spring Data JPA / Hibernate | `mysql-connector-j` *(Boot-managed)* | Production/demo schemas validated via `ddl-auto: validate` |
| Build Automation | Apache Maven | Wrapper targets Maven `3.9.6` | Uses installed `mvn` CLI (`database-it` H2 and `mysql-rehearsal` Flyway profiles) |
| Demo / Rehearsal Tooling | Python 3 + Node.js HTTPS script + OpenSSL | Local loopback tooling | Isolated ephemeral MySQL 8.0 provisioning and strict-TLS reverse-proxy check |

> Declared semver ranges in `frontend/package.json` reflect compatible dependency ranges, whereas `backend/pom.xml` pins Spring Boot `3.3.0`, Java `17`, and Spring Security `6.5.11`. Verify installed `java`, `mvn`, `node`, and `mysql` runtime versions in your local shell before starting.

---

## Architecture

### System Architecture

In local development (`npm run dev`), Vite proxies `/api/**` requests from the React dev server to the local Spring Boot backend. In deployed or rehearsed topologies, a dedicated HTTPS reverse proxy serves the static `frontend/dist` bundle and forwards `/api/**` over a trusted-proxy boundary to Spring Boot.

```mermaid
flowchart LR
    Client["Browser / React 19 SPA"] --> DevProxy["Vite Dev Proxy (Local Dev Only)"]
    Client --> ReverseProxy["Reverse Proxy / HTTPS Termination (Separate Deployment or Rehearsal)"]
    DevProxy -->|"HTTP /api/**"| SecurityChain
    ReverseProxy -->|"Trusted Proxy /api/**"| SecurityChain
    subgraph Backend["Spring Boot 3.3 Application (Java 17)"]
        SecurityChain["Spring Security Filter Chain\n(TrustedProxyFilter -> CsrfFilter -> AuthRateLimitFilter)"]
        Controllers["REST Controllers (/api/**)"]
        Services["Domain Services & Ownership Checks"]
        JPA["Spring Data JPA / Hibernate"]
        SecurityChain --> Controllers --> Services --> JPA
    end
    JPA -->|"JDBC"| DB[("MySQL 8.0")]
```

### Authentication and CSRF Flow

Every state-changing request (`POST`, `PUT`, `DELETE`) — including login, registration, and logout — requires a server-issued CSRF token matching the active session cookie:

```mermaid
sequenceDiagram
    participant B as Browser (React SPA)
    participant API as Spring Security / AuthController
    participant Auth as LoginAuthenticationProvider & BCrypt

    B->>API: GET /api/auth/csrf
    API-->>B: 200 OK { headerName: "X-CSRF-TOKEN", token } + JSESSIONID
    B->>API: POST /api/auth/login (Credentials + X-CSRF-TOKEN + JSESSIONID)
    API->>Auth: Verify username & BCrypt password hash
    Auth-->>API: Authenticated SessionUser principal
    Note over API: Rotate session ID, clear old CSRF token, and persist SecurityContext to HttpSession
    API-->>B: 200 OK (User DTO) + Set-Cookie JSESSIONID (HttpOnly; Secure; SameSite=Lax)

    B->>API: GET /api/auth/csrf (refresh token after session rotation)
    API-->>B: 200 OK (New CSRF token)
    B->>API: POST /api/workout-logs (Payload + X-CSRF-TOKEN + JSESSIONID)
    API-->>B: 201 Created (Owned resource persisted)

    B->>API: GET /api/auth/csrf
    API-->>B: 200 OK (CSRF token)
    B->>API: POST /api/auth/logout (X-CSRF-TOKEN + JSESSIONID)
    API-->>B: 204 No Content (Invalidate HttpSession & clear JSESSIONID)
```

### Database Entity Relationships

Verified from the JPA entity models in `backend/src/main/java/com/gymtracker/model/`:

```mermaid
erDiagram
    users ||--o{ workout_logs : logs
    exercises ||--o{ workout_logs : categorizes
    workout_logs ||--o{ exercise_sets : contains
    users ||--o{ nutrition_logs : records
    users ||--o{ body_weight_logs : tracks

    users {
        BIGINT id PK
        VARCHAR username
        VARCHAR email
        VARCHAR password
    }
    exercises {
        BIGINT id PK
        VARCHAR name
        VARCHAR muscle_group
    }
    workout_logs {
        BIGINT id PK
        BIGINT user_id FK
        BIGINT exercise_id FK
        DATE workout_date
    }
    exercise_sets {
        BIGINT id PK
        BIGINT workout_log_id FK
        INT set_number
        DOUBLE weight
        INT reps
    }
    nutrition_logs {
        BIGINT id PK
        BIGINT user_id FK
        DATE log_date
        DOUBLE calories
        DOUBLE protein
        DOUBLE carbs
        DOUBLE fat
    }
    body_weight_logs {
        BIGINT id PK
        BIGINT user_id FK
        DATE log_date
        DOUBLE weight
    }
```

### Shared Frontend Data Design

When authenticated, `Tracker` inside [`frontend/src/App.jsx`](frontend/src/App.jsx) mounts five shared `useTrackerCollection` stores (`exercises`, `workouts`, `workoutHistory`, `bodyWeights`, `nutrition`) that load on session start and refresh on successful mutations. All section switching (`#overview`, `#workouts`, `#nutrition`, `#body-weight`, `#progress`) reads from this shared client state via pure memoized helpers (`dashboardMetrics.js`, `sectionInsights.js`, `workoutHistory.js`, `exerciseProgress.js`), unmounting cleanly on logout or `401` expiration.

---

## Project Structure

```text
gym-progress-tracker/
├── backend/
│   ├── demo/                          # Disposable Windows/MySQL demo & local HTTPS proxy launcher
│   ├── migration-review/              # Reviewed legacy schema and Strategy B migration scripts
│   ├── src/
│   │   ├── main/
│   │   │   ├── java/com/gymtracker/   # Config, security filters, controllers, DTOs, services, models, repositories
│   │   │   └── resources/             # Profiles (application.yml, demo, private-prod, cutover) & Logback config
│   │   └── test/                      # Unit, MVC, HTTP session, H2 integration (*IT), & MySQL rehearsal tests
│   ├── AUTHENTICATION.md
│   ├── DATABASE_CONSTRAINTS.md
│   ├── DATABASE_TESTING.md
│   └── pom.xml
├── deploy/
│   ├── monitoring/                    # Observability & SIEM blueprint docs
│   ├── reverse-proxy/                 # Example Nginx & Caddy blueprints + header/CSP docs
│   ├── CONFIGURATION_AND_PROFILES.md
│   └── STRATEGY_B_CUTOVER_CHECKLIST.md
└── frontend/
    ├── public/                        # Static SVG favicon and icons
    ├── src/
    │   ├── components/                # React components and co-located CSS stylesheets
    │   ├── hooks/                     # Shared collection fetch/refresh hook
    │   ├── services/                  # Cookie/CSRF API client (api.js)
    │   └── utils/                     # Pure date, validation, aggregation, chart, & insight helpers
    ├── tests/                         # Unit tests & headless Chromium/Edge browser test suites
    ├── eslint.config.js
    ├── package.json
    └── vite.config.js
```

---

## Getting Started

### Option A — Isolated Disposable Demo (Preferred for Demonstration)

The automated demo runner in [`backend/demo/README.md`](backend/demo/README.md) provisions a fresh, disposable loopback MySQL 8.0 instance inside `backend/target` with newly generated credentials and synthetic data. **It does not touch any existing local `gym_tracker` database.**

**Prerequisites:** Windows, `JAVA_HOME` pointing to JDK 17+, Maven (`mvn`), Python 3, Node.js 24, MySQL 8.0 binaries, Chrome or Edge (`CHROME_BIN` if installed in a nonstandard path), and OpenSSL (for `--https-rehearsal`).

From the repository root in PowerShell:

```powershell
Push-Location frontend
npm.cmd ci
Pop-Location

# Run the isolated loopback demo smoke verification (synthetic accounts & data):
python -B backend/demo/run_demo.py --mysql-bin '<path-to-mysql-8.0-bin>'

# Keep the verified isolated demo running for manual browser exploration:
python -B backend/demo/run_demo.py --mysql-bin '<path-to-mysql-8.0-bin>' --serve

# Run the local strict-TLS HTTPS reverse-proxy rehearsal (requires OpenSSL):
python -B backend/demo/run_demo.py --mysql-bin '<path-to-mysql-8.0-bin>' --https-rehearsal
```

Press `Ctrl+C` to stop `--serve`; the launcher terminates its child processes and deletes its temporary data directory and ephemeral TLS keys on exit.

### Option B — Standard Local Development

**Prerequisites:** JDK 17+, Apache Maven (`mvn`), Node.js & npm, and MySQL 8.0.

> **Database Safety Warning:** The default development profile in [`backend/src/main/resources/application.yml`](backend/src/main/resources/application.yml) sets `spring.jpa.hibernate.ddl-auto: update` and `spring.sql.init.mode: always`. **Never** point the default development profile at a production database or any database without a verified backup, and do not use an existing `gym_tracker` dataset for automated demos or ad-hoc testing.

1. Configure your dedicated local MySQL 8.0 development database (`gym_tracker` on `localhost:3306` by default) and set the database password environment variable in your shell:

```powershell
# PowerShell example (use a local-only dev credential; never commit secrets)
$env:DB_PASSWORD = '<your-local-dev-mysql-password>'
```

2. Start the Spring Boot backend (listens on port `8080` by default):

```powershell
Set-Location backend
mvn spring-boot:run
```

3. Install frontend dependencies and start the Vite development server in a second terminal (`http://localhost:5173`):

```powershell
Set-Location frontend
npm ci
npm run dev
```

In development mode (`vite`), [`frontend/vite.config.js`](frontend/vite.config.js) automatically proxies all `^/api(?:/|$)` requests to `http://127.0.0.1:${GYM_API_PORT:-8080}` (`GYM_API_PORT` accepts valid local ports `1024`–`65535`).

---

## Testing and Quality Checks

Frontend tests use mocked `fetch` handlers and isolated temporary browser profiles (`npm test` does not require a running backend or MySQL instance). Backend `mvn test` and `mvn -Pdatabase-it verify` run against Spring MockMvc mocks and an isolated embedded in-memory H2 database.

```powershell
# Frontend quality checks & unit + headless browser suites (from frontend/)
npm ci
npm test
npm run lint
npm run build

# Backend unit, MockMvc, security, & HTTP session suite (from backend/)
mvn test

# Backend isolated embedded H2 persistence & constraint integration suite (from backend/)
mvn -Pdatabase-it verify
```

---

## Security

Implemented security controls focus on safe session handling, explicit trust boundaries, and secret hygiene:

- **Authentication & Passwords:** `BCryptPasswordEncoder` with a 72 UTF-8 byte boundary and 8+ Unicode code-point minimum on registration, `@JsonProperty(WRITE_ONLY)` password handling, dummy BCrypt check on unknown logins, and minimal `SessionUser` principals stored in session.
- **Session & Cookie Hardening:** Stateful `HttpSession` tracking (`cookie`-only, zero URL rewriting), session ID and CSRF rotation on login, `JSESSIONID` configured with `HttpOnly`, `Secure`, and `SameSite=Lax` (`Secure` cookies require HTTPS outside browsers' `localhost` development exception), and full session invalidation on logout.
- **CSRF & Authorization:** `HttpSessionCsrfTokenRepository` required on every state-changing endpoint (including anonymous auth routes); strict authenticated `SessionUser` ownership checks on workouts, sets, nutrition logs, body weights, and progress reads, with unused user/catalog mutation routes denied (`denyAll()`).
- **Rate Limiting:** Bounded per-endpoint sliding-window `InMemoryAuthRateLimiter` behind `CsrfFilter` protecting `POST /api/auth/login`, `POST /api/auth/register`, and `GET /api/auth/csrf` with `429 Too Many Requests` and `Retry-After`.
- **Headers & SPA CSP:** Spring Security sets API security headers (`Content-Security-Policy: default-src 'none'`, `X-Content-Type-Options: nosniff`, `X-Frame-Options: DENY`, `Referrer-Policy: no-referrer`, `Permissions-Policy`, conditional HSTS), while strict `script-src 'self'; style-src 'self'` CSP for built `frontend/dist` SPA assets is enforced by the reverse-proxy reference templates (`deploy/reverse-proxy/*.example`) and the local `--https-rehearsal` proxy (local Vite `npm run dev` does not enforce this built-SPA CSP).
- **Trusted Proxy & Audit Logging:** `TrustedProxyFilter` rejects generic forwarded-header handling (`server.forward-headers-strategy != none`) and distinguishes runtime modes: default development uses `gym.security.proxy.mode=direct` (forwarding headers are ignored), whereas `trusted-proxy` mode (enabled in `private-prod` and `--https-rehearsal`) enforces `Host`/`X-Forwarded-Host` allowlisting, constant-time `X-Proxy-Secret` verification, direct-access `403` rejection when `require-trusted-proxy=true`, and right-to-left `X-Forwarded-For` parsing. Events emit as redacted single-line JSON via `SecurityAuditLogger`.

Detailed technical references: [`backend/AUTHENTICATION.md`](backend/AUTHENTICATION.md), [`deploy/CONFIGURATION_AND_PROFILES.md`](deploy/CONFIGURATION_AND_PROFILES.md), and [`deploy/reverse-proxy/README.md`](deploy/reverse-proxy/README.md).

---

## Deployment Status and Limitations

- Intended strictly for **local development** and **isolated demo / HTTPS rehearsal verification**.
- **Public Internet production deployment is currently `NO-GO`** (requires automated CA-signed TLS lifecycle, distributed/edge rate limiting and shared session storage beyond single-JVM state, registration `409` enumeration/verification/password-reset flows, WAF/DDoS protection, external secrets management, and operational log aggregation/alerting).
- **Real `gym_tracker` Strategy B database cutover is currently `NO-GO`** until all migration, backup, and preflight checks in [`deploy/STRATEGY_B_CUTOVER_CHECKLIST.md`](deploy/STRATEGY_B_CUTOVER_CHECKLIST.md) are independently executed and approved.

---

## Planned / Out of Scope

The following items are **not implemented** in the current codebase:

- Email verification and self-service password reset / account recovery flows
- Distributed rate limiting and externalized multi-instance session storage (e.g., Redis)
- Active external monitoring, metrics shipping, and alerting integrations (Prometheus/Loki/Alertmanager docs are reference blueprints only)
- Nutrition calorie/macronutrient targets, body-weight goal targets, BMI, or health scoring
- Data export (CSV/JSON/PDF), user-created exercises, or administrative user management
- Public cloud/production deployment

---

## Documentation

- [Authentication and Session Architecture](backend/AUTHENTICATION.md)
- [Database Testing Guide (H2 Integration Suite)](backend/DATABASE_TESTING.md)
- [Database Constraints Audit](backend/DATABASE_CONSTRAINTS.md)
- [Disposable Demo and Local HTTPS Rehearsal Guide](backend/demo/README.md)
- [Configuration Profiles and Secret Hardening](deploy/CONFIGURATION_AND_PROFILES.md)
- [Reverse Proxy, Security Headers, and CSP Blueprint](deploy/reverse-proxy/README.md)
- [Monitoring and Alerting Blueprint](deploy/monitoring/README.md)
- [Strategy B Migration Cutover Checklist](deploy/STRATEGY_B_CUTOVER_CHECKLIST.md)

---

## Author and License

- **Author:** `trthanh2608` — [https://github.com/trthanh2608/gym-progress-tracker](https://github.com/trthanh2608/gym-progress-tracker)
- **License:** No license is currently provided for this repository. All rights remain reserved; no permission is granted for reuse, redistribution, or modification.
