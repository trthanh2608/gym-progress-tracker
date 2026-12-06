# Strategy B Cutover Readiness Checklist (`gym_tracker`)

> **CURRENT STATUS: NO-GO FOR REAL DATABASE MIGRATION**
>
> **Do NOT run Flyway, DDL scripts, or cutover tooling against `gym_tracker` or touch the real DPAPI backup.**
> Production migration remains strictly **NO-GO** until **all 10 prerequisites below** are independently verified, documented in an approved cutover ticket, and explicitly signed off by the operator and reviewer.

This checklist consolidates existing migration artifacts under [backend/migration-review/](../backend/migration-review/README.md) with operational security requirements from Tasks 2.8.1–2.8.7.

---

## 1. Independently Verified Backup and Restoration
- [ ] Do **not** rely solely on a machine/profile-bound DPAPI `CurrentUser` backup.
- [ ] Capture a verified encrypted backup (e.g., `age` X25519 to a dedicated recovery key held separately from the source Windows profile) per [BACKUP_RESTORE_WINDOWS.md](../backend/migration-review/BACKUP_RESTORE_WINDOWS.md).
- [ ] Record the backup file SHA-256 checksum and source row counts/checksums.
- [ ] Perform a full **restore test onto a disposable MySQL instance** on an independent host/profile, confirming clean schema load and byte-level data integrity before cutover.

## 2. Database Identity and Isolation Verification
- [ ] Verify `@@server_uuid`, `@@hostname`, `@@port`, `@@datadir`, `VERSION()`, `DATABASE()`, and `CURRENT_USER()` match the approved cutover ticket (following the `Assert-CutoverTarget` guard in [DEVELOPMENT_CUTOVER_WINDOWS.md](../backend/migration-review/DEVELOPMENT_CUTOVER_WINDOWS.md)).
- [ ] Confirm separate least-privilege DB accounts exist (`migrator` for DDL/Flyway only; `app` with `SELECT, INSERT, UPDATE, DELETE` only — never `root`, never shared DDL privileges).
- [ ] Confirm `GYM_PROD_DB_HOST`, `PORT`, `SCHEMA`, `USER`, `PASSWORD`, and `SSL_MODE` bind only to the verified private target.

## 3. Legacy Credential Anomaly Resolution
- [ ] Independently verify ownership of the account containing the malformed/non-BCrypt credential anomaly identified in earlier inspection.
- [ ] Execute approved remediation (Option A: verified owner out-of-band password reset issuing a valid BCrypt hash; or Option B if formally proven to be a synthetic dev fixture).
- [ ] Re-run read-only [preflight_legacy.sql](../backend/migration-review/preflight_legacy.sql) and verify **0 credential anomalies**, **0 case-insensitive duplicates**, and **0 dangling/orphaned references**. (Skipping `CredentialAnomalyRehearsalIT` in CI tests does **not** waive this gate.)

## 4. Reviewed Migration SQL and Flyway Checksums
- [ ] Verify Git commit hash and SHA-256 digests of:
  - [V1__legacy_schema.sql.draft](../backend/migration-review/drafts/V1__legacy_schema.sql.draft)
  - [V2__enforce_legacy_account_uniqueness.sql](../backend/migration-review/strategy-b/V2__enforce_legacy_account_uniqueness.sql)
- [ ] Confirm Strategy B index names and expressions (`uq_users_username_identity` on `UPPER(username)`, `uq_users_email_identity` on `UPPER(email)` with `utf8mb4_0900_ai_ci`) match `Hibernate` entity expectations and `flyway.baseline-on-migrate=false`, `flyway.clean-disabled=true`.
- [ ] Ensure runtime application profiles (`private-prod`, `cutover`, `demo`) keep `spring.flyway.enabled=false`, `spring.jpa.hibernate.ddl-auto=validate`, and `spring.sql.init.mode=never`.

## 5. TLS Certificate Trust and Hostname Verification
- [ ] Verify MySQL server certificate SAN/CN matches the target DB hostname and the JVM truststore contains the internal/private CA certificate (never bypass verification or alter developer machine global trust stores for rehearsals).
- [ ] Confirm runtime connects with `sslMode=VERIFY_IDENTITY` (or formally approved `VERIFY_CA`).
- [ ] Verify reverse proxy public/private TLS certificate chain, SANs matching `GYM_PROXY_ALLOWED_HOSTS`, TLS 1.2+/1.3 enforcement, and key ACL restrictions (`0600`).

## 6. Trusted Proxy Verification
- [ ] Confirm Spring Boot binds strictly to loopback/private interface (`GYM_SERVER_ADDRESS`) and is unreachable from client networks except via the reverse proxy.
- [ ] Confirm reverse proxy strips untrusted `Forwarded`, `X-Forwarded-*`, `X-Real-IP`, and `X-Proxy-Secret` headers before injecting verified values.
- [ ] Verify `private-prod` startup fails closed without `GYM_PROXY_TRUSTED_PROXIES`, `GYM_PROXY_ALLOWED_HOSTS`, and a >= 32-char `GYM_PROXY_SHARED_SECRET`.
- [ ] Confirm `TrustedProxyFilter` rejects direct backend requests (`403`) and spoofed `Host` / `X-Forwarded-*` headers (`400`), while `AuthRateLimitFilter` keys off verified client IP.

## 7. Rollback Procedure and Measurable Rollback Criteria
- [ ] Document pre-defined abort triggers (e.g., V2 DDL lock/MDL timeout exceeded, unexpected duplicate/constraint error `1062`/`1138`, Flyway checksum mismatch, `/api/health/ready` fails `503` after cutover, or failed smoke auth/CRUD check).
- [ ] Document step-by-step restore path from the independently verified pre-cutover backup, expected Recovery Time Objective (RTO), and rule to keep write traffic closed until post-rollback verification passes.

## 8. Maintenance Window and Explicit Operator Approval
- [ ] Freeze all writes before backup & migration (stop backend service, scheduled tasks, GUI clients like MySQL Workbench).
- [ ] Query `information_schema.innodb_trx` and `performance_schema.metadata_locks` to confirm zero open transactions or DDL-blocking metadata locks on `gym_tracker`.
- [ ] Obtain named sign-off (operator + independent reviewer) with recorded start/stop timestamps and lock timeouts.

## 9. Pre-Migration and Post-Migration Validation
- [ ] **Pre-migration:** Run [preflight_legacy.sql](../backend/migration-review/preflight_legacy.sql), verify schema compatibility with `V1`, verify zero anomalies, and capture row-count manifest.
- [ ] **Post-migration:** Run [preflight_keys.sql](../backend/migration-review/preflight_keys.sql) (`0` anomalies), `flyway validate` (`0` pending migrations), verify row counts & sample data digests match pre-migration manifest, verify `GET /api/health/ready` returns `200 {"status":"UP"}`, verify `GET /api/auth/csrf`, login/logout, ownership checks, security headers, and rotated `gym-tracker-security-audit.log` JSON events.

## 10. Successful Rehearsal on Disposable Data
- [ ] Re-run `mvn.cmd -B -ntp -Pdatabase-it verify`, frontend `lint`/`build`/`test`, `run_demo.py --https-rehearsal --offline`, and `test_disposable_mysql.py --flyway --offline` on clean synthetic fixtures immediately prior to any future rehearsal ticket.
- [ ] Verify on disposable data that a post-rehearsal `private-prod` boot with synthetic target settings passes readiness and smoke verification without touching `gym_tracker`.
