# Task 2.2.2: session authentication

Login is implemented with Spring Security and server-side HTTP sessions. No JWT, database migration, ownership enforcement, or login/register forms were added. Existing registration still hashes new passwords with BCrypt.

## Endpoints

| Method and path | Result | Authentication / CSRF |
| --- | --- | --- |
| `GET /api/auth/csrf` | `200`, `{ "headerName": "X-CSRF-TOKEN", "token": "..." }` | Public; creates a session when needed |
| `POST /api/auth/register` | Existing `201` registration response | Public; CSRF required |
| `POST /api/auth/login` | `200`, `{ "id": 42, "username": "gymstudent", "email": "student@example.com" }` | Public; CSRF required |
| `GET /api/auth/me` | `200`, same public user fields, or `401` | Authenticated session required |
| `POST /api/auth/logout` | `204`, empty body | CSRF required; also safe to call for an anonymous session |

Login accepts:

```json
{
  "username": "gymstudent",
  "password": "DemoPassphrase!2026"
}
```

With a valid CSRF token, invalid/missing fields or malformed JSON return `400`. A missing username in the database or a wrong password both return `401` with `Invalid username or password`. Missing/invalid CSRF returns `403` before input validation or password verification. DTOs and error responses never contain passwords or hashes.

## How authentication works

1. The login DTO strips spaces around the username, just like registration. `findByUsernameIgnoreCase` preserves registration's case-insensitive username policy. Passwords are never trimmed or converted to lowercase. Login enforces the same BCrypt 72 UTF-8 byte limit.
2. `AuthenticationManager` calls `LoginAuthenticationProvider`, which loads the user and calls `PasswordEncoder.matches(rawPassword, storedHash)`. No plaintext fallback exists. A dummy BCrypt check is performed for missing users and unsupported legacy password values, reducing obvious timing differences. This is not a guarantee against all timing-based account discovery.
3. Successful verification creates a Spring Security authentication token with a `SessionUser` principal containing only ID, username, and email. Credentials are erased; the JPA `User` and its hash are never stored in the session.
4. The controller calls the session authentication strategy to change the session ID (fixation protection) and clear the pre-login CSRF token. It then explicitly saves a fresh `SecurityContext` through `HttpSessionSecurityContextRepository`.
5. The servlet container issues a `JSESSIONID` cookie. The browser sends it on later requests; Spring Security loads the saved context from the server's session. Knowing a user ID in a JSON body does not establish authentication. `/me` reads the session principal without accepting a user ID from the caller. Its details are a snapshot taken at login.
6. Spring Security's `LogoutFilter` handles `/api/auth/logout`, invalidates the session, clears authentication and CSRF state, and deletes the cookie. Replaying the old cookie can no longer authenticate.

Sessions expire after 30 minutes of inactivity. They live in this application's server memory and disappear on restart. Multiple server instances would need a shared session store in a future deployment task.

This follows Spring Security's requirements for [explicit context persistence and session strategies](https://docs.spring.io/spring-security/reference/6.5/servlet/authentication/session-management.html).

## Cookies, CSRF, and localhost

The session cookie defaults to `Secure; HttpOnly; SameSite=Lax`. Cookie tracking is enabled; session IDs are not put into URLs. `HttpOnly` prevents JavaScript from reading the session cookie. `Secure` requires HTTPS except for supported browsers' localhost development exception. Outside local development, use HTTPS for both frontend and backend. See [browser cookie behavior](https://developer.mozilla.org/en-US/docs/Web/HTTP/Reference/Headers/Set-Cookie).

CSRF stops another site from using a browser's automatically attached cookies to perform unwanted writes. It is enabled for **all** unsafe methods, including anonymous registration/login and the existing data APIs. The client must first request `/csrf`, keep the matching session cookie, and submit the returned token in the returned header. The token is stored server-side in the session; the endpoint exposes Spring Security's masked token with its default BREACH protection. Responses have cache prevention headers. Tokens should be kept only in memory.

Request a fresh token after login and logout. Login changes the session ID and clears the old token; logout destroys the session. An expired session also requires a new token. The frontend API helper obtains a token before every write so it does not retain stale tokens. See [Spring Security CSRF guidance](https://docs.spring.io/spring-security/reference/6.5/servlet/exploits/csrf.html).

CORS permits credentials only from `http://localhost:5173`, with explicit methods and headers including `X-CSRF-TOKEN`. Keep both applications on `localhost`; do not mix it with `127.0.0.1`. Never store passwords or session IDs in localStorage. CORS controls browser access; it is not authorization.

### Postman cookie compatibility

Postman's cookie jar [sends Secure cookies only over HTTPS](https://learning.postman.com/docs/use/send-requests/response-data/cookies/). Its behavior differs from browsers that permit Secure cookies on HTTP localhost. Use an HTTPS backend when testing the default Secure configuration in Postman.

For **local HTTP development only**, you can temporarily override the cookie flag when starting the backend (PowerShell, from `backend`):

```powershell
mvn spring-boot:run '-Dspring-boot.run.arguments=--server.address=127.0.0.1 --server.servlet.session.cookie.secure=false'
```

This binds the backend to loopback and permits Postman's cookie jar at `http://localhost:8080`. `HttpOnly`, `SameSite=Lax`, session rotation, and CSRF remain enabled. Stop this process to end the override. Do not use this override on a shared or deployed server. A browser that rejects Secure cookies on HTTP localhost needs the same local override or local HTTPS. The checked-in configuration always defaults to Secure cookies.

## Postman walkthrough

Use the desktop app or desktop agent for localhost requests. Set Authorization to **No Auth**, enable the cookie jar, and use one host throughout. Let Postman manage `JSESSIONID`; do not hand-copy a fixed cookie across requests, since login rotates it.

1. Set a local collection variable `baseUrl` to `http://localhost:8080` for the local override above (or your HTTPS backend URL). Send `GET {{baseUrl}}/api/auth/csrf`. Expect `200` and a cookie. In the request's **Scripts → Post-response** tab, save the token:

   ```javascript
   const csrf = pm.response.json();
   pm.collectionVariables.set("csrfHeader", csrf.headerName);
   pm.collectionVariables.set("csrfToken", csrf.token);
   ```

2. If you need a BCrypt test account, send `POST {{baseUrl}}/api/auth/register`, with Body → raw → JSON:

   ```json
   {
     "username": "gymstudent",
     "email": "gymstudent@example.com",
     "password": "DemoPassphrase!2026"
   }
   ```

   Set `Content-Type: application/json` and `X-CSRF-TOKEN: {{csrfToken}}` (or use the returned `{{csrfHeader}}` as the header name). Expect `201`. Use an already registered BCrypt account if this username exists. Registration does not log you in. This manual registration intentionally adds an account to the database you are running; automated tests do not.

3. Send `POST {{baseUrl}}/api/auth/login`, with those same headers and the login JSON shown above. Expect `200` with only ID, username, and email. Check Cookies: Postman should have replaced the previous `JSESSIONID`. Do not print credentials in Postman scripts or share saved requests containing real passwords.
4. Send `GET {{baseUrl}}/api/auth/me` with the same cookie jar. Expect `200` and the logged-in user's details; no CSRF header is needed for GET.
5. Repeat step 1 **after login** to save a new CSRF token. Send `POST {{baseUrl}}/api/auth/logout` with `X-CSRF-TOKEN: {{csrfToken}}`, the same cookie jar, and no body. Expect `204`.
6. Repeat `GET /api/auth/me`. Expect `401`. The previous session is invalid even if an old cookie is replayed.
7. To test errors, get a fresh CSRF token and try a wrong password and an unknown username: both give the same `401`. `{}` or malformed JSON with valid CSRF gives `400`. Omitting/changing the CSRF header on login, registration, logout, or another write gives `403`.

If every POST returns `403`, first check that the request actually includes the session cookie, then fetch a new CSRF token in that same cookie jar. A token from another session will not work.

## React request examples (no forms added)

The existing `frontend/src/services/api.js` now sends `credentials: 'include'` on reads/writes and retrieves CSRF before writes. All existing workout, exercise set, nutrition, and body-weight functions retain their signatures and payloads.

For future login UI code, the same browser flow is:

```javascript
const base = 'http://localhost:8080/api/auth';

async function authPost(path, body) {
  const tokenResponse = await fetch(`${base}/csrf`, {
    credentials: 'include', cache: 'no-store',
  });
  if (!tokenResponse.ok) throw new Error('Could not retrieve CSRF token');
  const csrf = await tokenResponse.json();
  return fetch(`${base}${path}`, {
    method: 'POST',
    credentials: 'include',
    headers: {
      [csrf.headerName]: csrf.token,
      ...(body === undefined ? {} : { 'Content-Type': 'application/json' }),
    },
    body: body === undefined ? undefined : JSON.stringify(body),
  });
}

// Obtain username/password from a future form; do not persist them.
const loginResponse = await authPost('/login', { username, password });
if (!loginResponse.ok) throw new Error('Login failed');
const meResponse = await fetch(`${base}/me`, { credentials: 'include' });
if (!meResponse.ok) throw new Error('Session is not authenticated');
const logoutResponse = await authPost('/logout'); // fetches a fresh token
if (!logoutResponse.ok) throw new Error('Logout failed');
```

## Files and dependencies

Created:

- `config/SecurityConfig.java`: security filters, authentication manager, session context storage/rotation, CSRF, JSON 401/403, logout.
- `security/LoginAuthenticationProvider.java`: BCrypt credential verification and generic failures.
- `security/SessionUser.java`: credential-free session principal.
- `dto/LoginRequest.java`, `dto/CurrentUserResponse.java`, `dto/CsrfResponse.java`: validated inputs and explicit public outputs.
- `controller/SessionAuthenticationTest.java`, `controller/HttpSessionIntegrationTest.java` under `src/test/java/com/gymtracker`: MockMvc session/CSRF coverage and real HTTP cookie/replay coverage.
- This guide.

Modified:

- `pom.xml`: replaces the crypto-only dependency with `spring-boot-starter-security`, adds `spring-security-test`, and sets `spring-security.version=6.5.11` so **all** Security modules match the already pinned patched crypto version. No mixed 6.3/6.5 Security modules; Java 17 and Spring Boot 3.3.0 remain unchanged. This uses Spring's documented [Boot dependency override](https://docs.spring.io/spring-security/reference/6.5/getting-spring-security.html) and is verified by compilation, MVC tests, and a real embedded server test.
- `config/CorsConfig.java`: credentialed CORS runs in the security filter chain, including preflight requests.
- `controller/AuthController.java`: adds login, `/me`, and CSRF; retains registration.
- `repository/UserRepository.java`: case-insensitive username lookup.
- `exception/GlobalExceptionHandler.java`: generic 401 credentials errors and validation errors without rejected values.
- `src/main/resources/application.yml`: secure session cookie defaults, timeout, cookie-only tracking, and web logging restricted to ERROR so validation/parser messages cannot log rejected credentials. Do not enable request-body or parameter logging for authentication endpoints.
- Existing `AuthControllerTest`, `WorkoutLogControllerTest`, `ExerciseSetControllerTest`, `BodyWeightLogControllerTest`, `UserPasswordExposureTest`: run with the security chain and send CSRF on writes.
- `frontend/src/services/api.js`: credentialed fetches and CSRF requests for existing API calls; no UI changes.

`User`, `RegistrationService`, `RegistrationRequest`, `RegistrationResponse`, and `PasswordConfig` were reviewed and retain their existing behavior. No schema or database records were changed during implementation or verification.

## Tests and verification

From `backend`:

```powershell
mvn '-Dtest=AuthControllerTest,SessionAuthenticationTest,HttpSessionIntegrationTest' test
mvn test
mvn -DskipTests compile
```

From the repository root:

```powershell
git diff --check
```

From `frontend`, run `npm run build` and `npm run lint` after API helper changes.

All automated tests use mocked repositories/services or in-memory objects. The real HTTP test explicitly excludes datasource/JPA auto-configuration, so it cannot connect to MySQL. It verifies actual `Secure`, `HttpOnly`, and `SameSite` cookie flags, session rotation, rejection of the old CSRF token, and rejection of a logged-out cookie. MockMvc tests cover BCrypt login, generic credential errors, legacy rejection without writes, malformed/missing/oversized input, credential-free responses and session principals, safe logs, `/me`, logout, CSRF, credentialed CORS, and registration-to-login compatibility. As of Task 2.3.2.1, private API regression tests authenticate with a `SessionUser` principal and retain CSRF on writes.

Verification results for this implementation:

- Focused authentication/registration tests: **37 passed**.
- Full backend suite: **147 passed**, zero failures/errors/skips.
- Maven compile: passed, targeting Java 17. The available Maven runtime was Microsoft JDK 21.0.9; a Java 17 runtime was not used for these tests.
- Frontend production build and ESLint: passed.
- `git diff --check`: passed.

In this sandbox Maven used `-Dmaven.repo.local=D:\gym-progress-tracker\backend\target\maven-repository` to keep its writable dependency cache inside the ignored build directory. This does not change project dependencies or your normal Maven setup.

## Task 2.3.2.1: API authorization boundary

The authentication endpoints in the table above retain their behavior. Other API permissions are now:

| API family | Current authorization |
| --- | --- |
| `/api/users` and `/api/users/**` | Denied; ordinary users cannot browse the directory |
| `/api/workout-logs` and descendants | Authenticated session required, including history |
| `GET /api/exercises` and `GET /api/exercises/{id}` | Public catalog reads; the item matcher covers one path segment |
| `GET /api/exercises/{id}/progress` | Authenticated session required |
| Other `/api/exercises/**` requests | Denied, including catalog writes; no administrator role introduced |
| `/api/exercise-sets`, `/api/nutrition-logs`, `/api/body-weight-logs` and descendants | Authenticated session required |
| Unmatched requests | Denied by default |

Spring Security uses the first matching authorization rule. Progress is checked before catalog reads and the catalog-wide denial; public catalog reads use `/{id}`, never `/**`. CORS processes valid preflight requests before authorization. Public writes still require CSRF. An anonymous private request with valid CSRF receives JSON `401`; missing or invalid CSRF receives JSON `403` because the CSRF filter runs before authorization. Authenticated users receive JSON `403` for forbidden operations.

`EndpointAuthorizationTest` covers public/private reads, anonymous writes, CSRF, catalog and directory denial, unmatched paths/methods, authenticated deletes, and CORS preflight. `TestSessionUsers` supplies a credential-free `SessionUser` with `ROLE_USER`. The real HTTP session test also verifies private workout access before login, after login, and after logout. Anonymous logout remains supported with valid CSRF.

Verification for Task 2.3.2.1:

- Focused `EndpointAuthorizationTest`, `AuthControllerTest`, `SessionAuthenticationTest`, and `HttpSessionIntegrationTest`: **81 passed**.
- Complete backend test suite: **191 passed**, zero failures/errors/skips.
- Maven compile and `git diff --check`: passed.
- Frontend files were unchanged, so frontend lint/build were not required.

## Task 2.3.2.2: body-weight ownership

Every public `BodyWeightLogService` operation now obtains the authenticated `SessionUser.id()` from Spring Security's `SecurityContextHolder`. Missing, unauthenticated, or unexpected principals are rejected even when the service is called directly. There is no owner-ID argument that an HTTP client can supply, and the demo-user fallback was removed.

- Listing uses `findByUser_IdOrderByLogDateDesc`, retaining newest-first ordering and returning `[]` when there are no owned records.
- GET by ID, PUT, and DELETE use `findByIdAndUser_Id`. Missing, foreign-owned, and null-owner records produce the same JSON `404` with `Body weight log not found`.
- POST and PUT accept `BodyWeightLogRequest`, containing only weight and date. JSON `id`, `userId`, and `user` are ignored. POST constructs a new entity with no ID and assigns the session user on the server. PUT changes only weight and date on the owned entity; it preserves the ID and owner. DELETE deletes the entity returned by the ownership-scoped query.
- Both writes require a finite, positive weight and a non-null valid date. Validation occurs in the service before changing entity fields; malformed JSON/calendar dates return the existing safe `400` response. Decimal weights are preserved. Write operations are transactional.
- React's `{weight, logDate}` payload and successful responses remain compatible. `measurementDate` and `date` remain accepted date aliases; response `id`, `weight`, `logDate`, `measurementDate`, and `user` fields remain available. A missing GET now returns `404` instead of `200` with `null`; PUT/DELETE failures now return useful JSON error bodies.

The controller tests exercise real filters, controllers, and the service against mocked repositories with two synthetic users and a null-owner record. Service tests verify the scoped repository calls and rejection of direct unauthenticated calls. Automated tests never connect to MySQL. No entity mapping, schema, or existing records were changed or transferred.

Verification for Task 2.3.2.2: **59 body-weight tests passed**; the focused run including password-exposure regression tests passed **79 tests**. The complete backend suite passed **238 tests**, with zero failures/errors/skips. Maven compile and `git diff --check` passed. Frontend files were unchanged, so frontend lint/build were not required.

### Manual check with two accounts

Use separate browser profiles (or a normal window and an incognito window) for disposable accounts A and B, so their session cookies are separate. Use only records created for this check.

1. Register and sign in as A in the first profile and B in the second. Confirm each account through `/api/auth/me`. Create a weight entry in each using the existing form, and note each new record's ID from the browser Network panel.
2. Refresh each history. Each account should see only its own records; a new account should see an empty history. Verify a decimal such as `59.5` and the selected date.
3. In A's browser console, define the following helper. It sends A's cookie and retrieves a fresh CSRF token for every write:

   ```javascript
   async function weightRequest(method, suffix = '', body) {
     const base = 'http://localhost:8080/api';
     const headers = {};
     if (method !== 'GET') {
       const csrf = await fetch(`${base}/auth/csrf`, {credentials: 'include', cache: 'no-store'})
         .then(response => response.json());
       headers[csrf.headerName] = csrf.token;
     }
     if (body !== undefined) headers['Content-Type'] = 'application/json';
     const response = await fetch(`${base}/body-weight-logs${suffix}`, {
       method, headers, credentials: 'include',
       body: body === undefined ? undefined : JSON.stringify(body),
     });
     return {status: response.status, body: await response.text()};
   }
   ```

4. Replace `B_RECORD_ID` with B's newly created record ID. As A, call `weightRequest('GET', '/B_RECORD_ID')`, `weightRequest('PUT', '/B_RECORD_ID', {weight: 59.5, logDate: '2026-11-16'})`, and `weightRequest('DELETE', '/B_RECORD_ID')`. All should return the same generic `404`. Refresh B's history to confirm its entry is unchanged. Repeat with an unused record ID.
5. Substitute B's numeric record and user IDs, then as A, POST `{weight: 59.5, logDate: '2026-11-16', id: B_RECORD_ID, userId: B_USER_ID, user: {id: B_USER_ID}}`. Expect `201` with a new record ID and A as owner. PUT that new A-owned record with B's user fields included; it must remain A-owned. GET and DELETE that A-owned test record should succeed (`200` and `204`). Never use a pre-existing real record for these checks.
6. Try zero/negative weight or an invalid date; expect `400`. Log out and repeat a GET; expect `401`. An anonymous write with a fresh CSRF token should return `401`; a write without a valid CSRF token should return `403`.

## Task 2.3.2.3: nutrition ownership

Nutrition uses the same service-level identity and ownership pattern as body weight. Every public `NutritionLogService` operation obtains the authenticated `SessionUser.id()` from `SecurityContextHolder` and rejects missing, unauthenticated, or unexpected principals. There is no demo-user fallback or caller-supplied owner-ID argument.

| Nutrition endpoint | Behavior |
| --- | --- |
| GET collection | `findByUser_IdOrderByLogDateDesc`; only owned records, newest first, or `200 []` |
| GET by ID | `findByIdAndUser_Id`; returns only an owned record |
| POST | Validates all fields, builds a fresh entity without an ID, and assigns the session user; retains the existing `200` success status |
| PUT by ID | Loads an owned entity and changes only date, calories, protein, carbs, and fat after validation |
| DELETE by ID | Loads an owned entity and deletes that entity; returns `204` |

Missing, foreign-owned, and null-owner records have the same JSON `404`: `Nutrition log not found`. Writes are transactional. All four nutrition values are required, finite, and non-negative; zero and decimal values are valid. `logDate` is required, and malformed calendar dates return the existing safe `400` error. Validation happens before entity mutation, including for direct service calls.

`NutritionLogRequest` accepts only editable fields and ignores JSON `id`, `userId`, and `user`. POST cannot use a supplied ID to overwrite existing data. PUT preserves the entity's original ID and owner. `NutritionLogResponse` exposes exactly `id`, `logDate`, `calories`, `protein`, `carbs`, and `fat`; no nested user, email, or credentials are serialized. This removes the previous unnecessary `user` object while preserving every field used by NutritionForm, NutritionHistory, and Dashboard. Missing GETs now return `404` instead of `200 null`, and PUT/DELETE failures have useful JSON error bodies.

The previous nutrition repository used unsorted `findAll()` results. Both React nutrition consumers already sort newest-first; the new scoped query guarantees that same visible date order. Frontend files, body-weight ownership, authentication, CSRF, entity mappings, schema, and existing records are unchanged. Null-owner records are hidden without assigning them to anyone.

Tests use the real security filters, controller, and service with mocked repositories and synthetic A/B/null-owner records. They cover cross-user isolation, matching generic 404s, spoofed owner/record IDs, immutable ownership, date/numeric validation, decimal and zero values, response privacy, direct service authentication checks, and CSRF. No automated test connects to real MySQL.

Verification for Task 2.3.2.3: **108 nutrition tests passed** (76 controller/service HTTP cases and 32 service unit cases). The focused run including authorization and password-exposure regressions passed **171 tests**. The complete backend suite passed **346 tests**, with zero failures/errors/skips, including authentication and all 59 body-weight tests. Maven compile and `git diff --check` passed. Frontend files were unchanged, so frontend lint/build were not required.

### Manual nutrition check with two accounts

Use separate browser profiles for disposable accounts A and B, and use only new test records. Sign in through the existing UI, check each account with `/api/auth/me`, create a nutrition entry in each, and note the IDs in the browser Network panel. Their histories and latest-nutrition dashboard cards should reflect only their own data; a new account should have an empty history.

In A's browser console, use this helper (it sends A's cookie and obtains fresh CSRF for each write):

```javascript
async function nutritionRequest(method, suffix = '', body) {
  const base = 'http://localhost:8080/api';
  const headers = {};
  if (method !== 'GET') {
    const csrf = await fetch(`${base}/auth/csrf`, {credentials: 'include', cache: 'no-store'})
      .then(response => response.json());
    headers[csrf.headerName] = csrf.token;
  }
  if (body !== undefined) headers['Content-Type'] = 'application/json';
  const response = await fetch(`${base}/nutrition-logs${suffix}`, {
    method, headers, credentials: 'include',
    body: body === undefined ? undefined : JSON.stringify(body),
  });
  return {status: response.status, body: await response.text()};
}
```

1. Define `const entry = {logDate: '2026-11-16', calories: 2100.5, protein: 120.5, carbs: 250.5, fat: 70.5}`. Replace `B_RECORD_ID` with B's new numeric record ID. Call `nutritionRequest('GET', '/B_RECORD_ID')`, `nutritionRequest('PUT', '/B_RECORD_ID', entry)`, and `nutritionRequest('DELETE', '/B_RECORD_ID')`. All must return the same generic `404`; B's record must remain unchanged. Repeat with an unused ID.
2. POST `{...entry, id: B_RECORD_ID, userId: B_USER_ID, user: {id: B_USER_ID}}`, substituting B's numeric record/user IDs. Expect `200` and a new record ID. The new record must appear only in A's history. PUT that A-owned record with the same spoofed fields; ownership must stay with A. It must remain inaccessible to B.
3. As A, GET and DELETE A's newly created test record; expect `200` and `204`. Never use a pre-existing real record for destructive manual checks.
4. Omit each required value in turn, try a negative number, or use an invalid date; expect `400`. Verify decimal values are retained and zero values are accepted.
5. Log out and repeat GET; expect `401`. An anonymous write with a fresh valid CSRF token must return `401`; writes without valid CSRF must return `403`.

## Task 2.3.2.4: workout and workout-history ownership

Every public `WorkoutLogService` operation requires the authenticated `SessionUser.id()` from Spring Security's context. The demo-user fallback and unrestricted entity-save/creation aliases were removed. The legacy request DTO aliases still compile, but their optional constructor owner argument is discarded. Client JSON never selects the owner.

| Workout endpoint | Ownership and behavior |
| --- | --- |
| GET collection | `findByUser_Id`; only the session user's workouts, or `200 []` |
| GET by ID | `findByIdAndUser_Id`; only an owned workout |
| GET history | `findByWorkoutLog_User_Id` on exercise sets; only sets with a parent owned by the session user |
| POST | Validates input and creates a fresh owned workout plus its initial set in one transaction; returns the existing `201 WorkoutResponse` |
| PUT by ID | Locks the owned parent and validates an explicit update DTO; changes only exercise/date when permitted |
| DELETE by ID | Locks the owned parent, checks dependencies, and deletes only a dependency-free workout; returns `204` |

Absent, foreign-owned, and null-owner workouts have identical JSON `404` responses: `Workout log not found`. History's ownership-scoped parent query also excludes sets whose parent is missing or has no owner. History keeps the existing `WorkoutResponse` structure, including `exerciseSetId`, `exerciseName`, `workoutDate`, `weight`, `reps`, `setNumber`, and the nested objects used by React. Dated entries sort newest-first; legacy null dates sort last instead of being moved first by the old reversed comparator. Empty owned history returns `200 []`.

POST accepts the existing `{exerciseId, workoutDate, weight, reps}` payload. Legacy nested `{exercise: {id}}` also works, but it is only an ID reference: the service loads the actual catalog exercise and never saves submitted catalog fields. JSON `id`, `userId`, and `user` are ignored. The workout starts with no record ID and is assigned the session user; its new initial set starts with no ID, references that saved workout, and has `setNumber = 1`. Weight must be finite and non-negative, reps must be positive, the exercise ID must be positive and exist, and the date is required and parsed strictly. Zero weight and decimals remain valid. A missing catalog exercise retains its useful `404` response.

PUT uses `WorkoutLogUpdateRequest` with `exerciseId` (or nested `exercise.id`) and `workoutDate`; both are required. Posted record IDs are ignored. Any supplied `user` or `userId` field, even null or the same owner, is rejected with `400 Workout ownership cannot be changed`. These fields set an internal flag that cannot be overwritten through JSON. Weight/reps belong to sets and are not editable through this parent DTO. No service method accepts an incoming workout entity to persist arbitrary relationships.

### Parent changes and deletion dependencies

`ExerciseSet.workoutLog` is a `ManyToOne` foreign-key relationship with no configured cascade deletion. Changing a parent exercise/date would relabel its existing sets and affect progress interpretation, so changes to either field return `409` while any sets reference that workout. A request leaving both values unchanged is allowed. Dependency-free parents may be updated using an existing catalog exercise and a valid date. Owner and workout ID never change.

Deletion also returns a controlled JSON `409` while dependent sets exist. It never cascades, deletes sets, or reassigns them. Updates/deletes query by workout ID and session owner ID with a pessimistic parent write lock, then check dependencies inside the transaction. A dependency-free delete explicitly flushes before leaving the transaction; a database integrity failure becomes the same controlled `409`, and the runtime conflict exception causes rollback. No schema or foreign-key rules were changed.

Tests use mocked persistence with synthetic A/B/null-owner/null-parent records. A Spring transaction-interceptor test verifies one commit for successful workout-plus-set creation and one rollback when the initial set save fails. These tests do not claim to execute MySQL foreign keys or locking; they verify application behavior and transaction-manager calls without connecting to MySQL. Existing data was never deleted, reassigned, or migrated.

Verification for Task 2.3.2.4: **86 workout tests passed** (56 HTTP cases and 30 service cases). The focused run including authorization and password-exposure regressions passed **149 tests**. The complete backend suite passed **413 tests**, with zero failures/errors/skips, including authentication, nutrition, and body-weight coverage. Maven compile and `git diff --check` passed. Frontend files were unchanged, so frontend lint/build were not required.

### Manual workout check with two accounts

Use separate browser profiles for A and B and only new disposable records. Sign in through the existing UI and confirm each identity with `/api/auth/me`. All fetches must include credentials; obtain fresh `/api/auth/csrf` tokens and send their returned header name/token on every write, as in the console helpers above. Use base URL `http://localhost:8080/api/workout-logs`.

1. Create a workout in each profile using the existing form. Confirm `201` and note each new workout ID and `exerciseSetId`. Verify the first set has number 1, the selected exercise/date, and decimal weight/reps. Each profile's history and dashboard count should reflect only its own history. A new account should see `[]`.
2. As A, GET, PUT, and DELETE B's new workout ID using valid CSRF for writes. Use `{exerciseId: EXERCISE_ID, workoutDate: '2026-11-16'}` for PUT, substituting a valid catalog ID. All must return the same generic `404`, matching an unused workout ID. B's workout and sets must remain unchanged.
3. POST as A with `{exerciseId: EXERCISE_ID, workoutDate: '2026-11-16', weight: 59.5, reps: 8, id: B_WORKOUT_ID, userId: B_USER_ID, user: {id: B_USER_ID}}`, substituting numeric IDs. Expect a new A-owned workout and initial set, not an overwrite. The new history entry must be visible only to A.
4. PUT A's new workout with a `user` or `userId` field; expect `400` and unchanged ownership. PUT a changed exercise/date while the initial set exists; expect `409`. PUT the existing exercise/date without ownership fields; expect `200`.
5. DELETE A's new workout while its initial set exists; expect `409` and unchanged history. For this newly created A test record only, remove its set through the existing UI, then delete the now dependency-free parent; expect `204`. Never remove pre-existing real records for these checks.
6. Try missing/invalid fields, negative/non-finite weight, zero reps, and an invalid calendar date; expect `400`. Verify missing catalog exercise gives `404`, zero weight is accepted, and decimals remain unchanged. Log out and repeat a GET; expect `401`. Anonymous writes with valid CSRF return `401`; missing/invalid CSRF returns `403`.

WorkoutForm, WorkoutHistory, Dashboard, and `api.js` are unchanged. The normal form POST and history responses remain compatible, including set IDs for the existing edit/delete controls. Parent API differences are intentional: missing GET now returns `404` instead of `200 null`; parent PUT accepts only the allowed fields, rejects ownership input, and protects linked history; parent DELETE may return `409` instead of a raw FK failure. Direct ExerciseSet CRUD and exercise-progress authorization remain for the next task.

## Remaining security work and next task

**Direct ExerciseSet CRUD and exercise progress still require ownership enforcement before exposing real user data.** Authenticated users can still read, change, delete, or attach sets through the direct set endpoints without an owner check, and the progress query can still expose other users' sets. This remains a way to affect another user's workout data despite the protected WorkoutLog endpoints and history query. Those paths were deliberately left unchanged for the next task. Body-weight, nutrition, WorkoutLog, and workout-history ownership are enforced; their null-owner records remain hidden without being changed or reassigned.

Next, implement ownership checks and cross-user denial tests. Account reset/verification, rate limiting or other brute-force controls, and deployment hardening remain separate work. The previously documented dependency-update work also remains outside this authorization task.

Legacy plaintext accounts intentionally cannot log in. Do not dump their stored values, try plaintext fallback, or bulk overwrite records. A future reset flow should verify account ownership through a trusted channel, issue a short-lived single-use reset token, accept a new password, hash it with BCrypt, and revoke the user's active sessions. An authorized, audited migration/reset tool can be designed separately. No legacy records were read or rewritten here.
