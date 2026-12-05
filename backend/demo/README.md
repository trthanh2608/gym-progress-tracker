# Run the disposable Gym Progress Tracker demo

The launcher provisions a fresh MySQL 8.0 instance and schema for synthetic data, runs the schema and startup tests, and opens the React app in a headless Chromium browser for the fullstack smoke test. It uses a new data directory under `backend/target`, a random loopback port, random credentials and a newly generated MySQL server UUID. It requires Windows, `JAVA_HOME` pointing to JDK 17 or newer, Maven, Python 3, Node.js 24, MySQL 8.0 binaries and Chrome or Edge. Set `CHROME_BIN` when the browser is installed in a nonstandard location.

From the repository root in PowerShell:

```powershell
Push-Location frontend
npm.cmd ci
Pop-Location
python -B backend/demo/run_demo.py --mysql-bin 'C:\Program Files\MySQL\MySQL Server 8.0\bin'
```

Add `--offline` when all Maven dependencies are cached. Add `--serve` to keep the verified demo available for manual use at the loopback URL printed by Vite after the smoke test. The browser and API checks create two sample accounts and one sample workout. Use new synthetic accounts for additional manual checks. Press Ctrl+C to shut down the launcher. On exit it stops its own backend and MySQL processes and removes the disposable directory. Each run starts with a new empty instance.

## What the launcher verifies

1. Initialize MySQL with a private Windows shared-memory name and TCP disabled. Check the new process, MySQL version, UUID and data directory before creating credentials. Restart the same instance on a random loopback-only port and verify its identity again.
2. Create one new schema named `gym_demo_<random hex>`. Give the migration account schema-scoped setup privileges and the application account only `SELECT`, `INSERT`, `UPDATE` and `DELETE` on that schema.
3. Verify the schema is empty. Stage the reviewed [V1](../migration-review/drafts/V1__legacy_schema.sql.draft) and [Strategy B V2](../migration-review/strategy-b/V2__enforce_legacy_account_uniqueness.sql), normalize line endings and verify the staged SHA-256 digests against the pinned values in the test. Run Flyway `migrate` through V1 and then V2. A fresh database runs V1 as SQL. The setup checks that Flyway records two successful SQL migrations with checksums, passes `validate`, and has zero pending migrations.
4. After V1, demonstrate that the app rejects missing Strategy B indexes. After V2, run [exercises.sql](exercises.sql) twice through a verified migration connection and check that the second run adds zero rows and preserves the catalog IDs. This seed is intended for serialized setup. It inserts only exercise names and muscle groups.
5. Start the `demo` profile with Hibernate validation. The app checks the generated Strategy B columns and both named full-length unique indexes. Flyway and SQL init remain off at startup. Run the browser smoke test through Vite's same-origin proxy.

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
| `GYM_API_PORT` | Local Spring port read by the Vite server only. Defaults to `8080` for ordinary development. |

The backend profile must be explicitly selected with `--spring.profiles.active=demo`. It builds its JDBC URL using the verified loopback settings. It rejects a raw datasource URL, non-demo schema names, an unexpected UUID/port/datadir, a broad grant, and unsafe schema or cookie overrides. MySQL uses encrypted loopback connections with `sslMode=REQUIRED`. This local topology uses the launcher-verified UUID and data directory. A future remote database will need certificate hostname validation and a separate deployment review.

## Future private HTTPS deployment

Serve the Vite-built files at one HTTPS origin and reverse proxy `/api` to Spring on a private interface, keeping the path and external host. If TLS ends at the proxy, have it set trusted forwarding headers with the original HTTPS scheme and host, and configure Spring to honor them only from that proxy. Verify with a real browser that login and POST requests stay same-origin. Keep the cookie `Secure`, `HttpOnly` and `SameSite=Lax`. The browser sends the cookie on same-origin requests. The frontend retrieves a CSRF token from `/api/auth/csrf` before writes and sends the returned header. No CORS expansion is required.

Provision an explicitly verified empty demo schema with the reviewed migrations and seed before starting the backend. Keep MySQL credentials with the backend and use separate provisioning and runtime accounts. For a readiness check, probe the backend's public `GET /api/exercises` over the proxy and require a successful response containing the expected seeded catalog. Also verify the SPA loads over HTTPS. Use a read-only probe with a short timeout.

Keep the demo private pending authentication rate limiting, public-facing proxy/TLS tests and operational checks. This workflow does not use the development database or its backup.
