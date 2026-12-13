# Database integration tests

## Run on Windows PowerShell

From the repository root:

```powershell
Set-Location .\backend
mvn.cmd test
mvn.cmd -Pdatabase-it verify
```

`test` runs the existing unit, MVC, and HTTP session suite. The `database-it` profile adds test-scoped H2 and runs `*IT` classes through Maven Failsafe during `verify`. Keep the `verify` step so Failsafe reports integration test failures in the build result. The profile requires access to Maven dependencies on the first run. Reports are in `target/surefire-reports` and `target/failsafe-reports`.

## Database isolation

`TrackerPersistenceIT` loads `IsolatedDatabaseConfig` directly through Spring Test. The configuration creates a uniquely named, in-process H2 database with Spring's embedded H2 builder. The entity manager receives that datasource instance directly. Test code supplies neither a development URL nor development credentials. The context does not load the Boot application, its `application.yml`, datasource auto-configuration, or SQL initialization.

Each test gets a fresh Spring context and an empty schema generated from the entities. Hibernate creates and drops that schema inside the embedded database. Closing the context shuts down the embedded database. Before writing synthetic rows, the fixture verifies the JDBC product is H2 and the URL starts with `jdbc:h2:mem:`. The suite defines an unusable `spring.datasource.url` as an additional check that a datasource property cannot replace the explicitly wired database.

The normal MySQL configuration uses Hibernate `ddl-auto: update` and SQL initialization in `always` mode. Starting the normal application can therefore change a database schema. Run the Maven test commands above for this task. They do not require starting the application or changing the development database.

## What the suite verifies

- MockMvc runs the real controllers and Spring Security filters against real repositories. Requests use synthetic `SessionUser` principals and CSRF support. The existing cookie and login tests continue to cover the authentication flow.
- The workout creation test verifies that the owned workout and its first set are committed and linked. The deletion request returns `409` while the set exists.
- The rollback test temporarily adds a check to the disposable H2 set table. A valid application request then reaches the database, where the child insert is rejected. The test has no enclosing transaction. Fresh repository reads after the request verify that the service rolled back the new workout and preserved the pre-existing rows. This fault-injection check exists only in the disposable test schema.
- Ownership tests use two synthetic accounts and verify that denied set operations leave the other account's records intact. They also check Body Weight, Nutrition, and Exercise Progress filtering, date ordering, and decimal round trips. Fixtures with a missing owner or workout show that legacy rows can exist and are excluded from scoped reads.
- The schema test checks the generated primary and foreign keys through JDBC metadata. It also verifies that the database rejects an exercise set referring to a nonexistent workout.

## Constraint audit

The mapping and generated-schema checks cover the six application tables:

| Table | Primary key | Foreign keys |
| --- | --- | --- |
| `users` | Generated `id` | None |
| `exercises` | Generated `id` | None |
| `workout_logs` | Generated `id` | `user_id` → `users`, `exercise_id` → `exercises` |
| `exercise_sets` | Generated `id` | `workout_log_id` → `workout_logs` |
| `nutrition_logs` | Generated `id` | `user_id` → `users` |
| `body_weight_logs` | Generated `id` | `user_id` → `users` |

JDBC metadata on the disposable H2 schema showed that every non-ID column is nullable, including owner and parent references, account details, dates, and measurement values. Foreign keys reject dangling non-null IDs in that schema, but a null reference can still leave a record without an owner or parent. Current required-value validation lives in the services.

JDBC index metadata showed that `users.id` was the only uniquely indexed user column in H2. The `User` mapping declares no unique constraint on username or email. Registration checks for duplicates before saving. Two concurrent registrations can both pass that check before either insert, so a transaction alone cannot guarantee uniqueness. The physical constraints in the existing MySQL schema were not inspected.

## Limits and follow-up

Docker was unavailable in the environment used for this task. This profile uses H2 and verifies application-level transaction boundaries, entity mappings, and repository behavior. MySQL-specific row locking, collations, SQL modes, and migration behavior require a separate disposable MySQL run.

`DatabaseConstraintIT` uses the same isolation and exercises current registration behavior and test-only constraints. The [Database constraint audit](DATABASE_CONSTRAINTS.md) explains the findings and the checks needed before a MySQL migration.

The [MySQL migration review](migration-review/README.md) includes the MySQL SQL drafts and the separate disposable Windows MySQL rehearsal.

The [Flyway rehearsal](migration-review/FLYWAY_REHEARSAL.md) adds opt-in migration history, failure recovery, and HTTP registration concurrency checks on a separate disposable MySQL process.

The current [Strategy B application rehearsal](migration-review/STRATEGY_B_APPLICATION.md) uses the real Boot application, JPA repositories and generated unique columns on disposable MySQL. The launcher stages only V1 and the Strategy B V2 for this path. The binary-key V2/V3 and their suite are retained as historical evidence.

The [Controlled upgrade rehearsal](migration-review/CONTROLLED_UPGRADE.md) adds read-only preflight on synthetic data, real loopback HTTP smoke tests, bounded metadata-lock measurements and a future upgrade runbook.

The [Windows backup and restore guide](migration-review/BACKUP_RESTORE_WINDOWS.md) provides the Windows backup and disposable restore procedure, a read-only manifest and the evidence required before any authorized upgrade.
