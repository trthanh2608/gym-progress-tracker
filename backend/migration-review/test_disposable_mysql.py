"""Exercise the SQL drafts on a new MySQL process over Windows shared memory."""

import argparse
import os
import re
import subprocess
import tempfile
import threading
import time
import uuid
from concurrent.futures import ThreadPoolExecutor
from pathlib import Path


REVIEW = Path(__file__).resolve().parent
TABLES = ("users", "exercises", "workout_logs", "exercise_sets", "nutrition_logs", "body_weight_logs")
DRAFTS = (
    "V1__legacy_schema.sql.draft",
    "V2__add_account_keys.sql.draft",
    "V3__require_unique_account_keys.sql.draft",
)


def require(condition, description):
    if not condition:
        raise RuntimeError(description)


class Sandbox:
    def __init__(self, mysql_bin, directory):
        self.data = directory / "data"
        self.endpoint = "migration_it_" + uuid.uuid4().hex
        self.env = {key: value for key, value in os.environ.items() if not key.upper().startswith("MYSQL_")}
        self.env["MYSQL_TEST_LOGIN_FILE"] = str(directory / "no-client-login.cnf")
        self.server_options = [str(mysql_bin / "mysqld.exe"), "--no-defaults",
                               f"--basedir={mysql_bin.parent}", f"--datadir={self.data}",
                               f"--log-error={directory / 'server.log'}"]
        self.client_options = [str(mysql_bin / "mysql.exe"), "--no-defaults", "--protocol=MEMORY",
                               f"--shared-memory-base-name={self.endpoint}", "--host=localhost",
                               "--user=root", "--skip-password", "--connect-timeout=3",
                               "--default-character-set=utf8mb4", "--batch", "--raw",
                               "--skip-column-names", "--binary-mode"]

    def client(self, statement, schema=None):
        options = [*self.client_options]
        if schema:
            options.append(f"--database={schema}")
        return subprocess.run(options, input=statement, encoding="utf-8", capture_output=True,
                              timeout=15, env=self.env, creationflags=subprocess.CREATE_NO_WINDOW)

    def sql(self, schema, statement, expected_error=None, key_name=None):
        result = self.client(statement, schema)
        if expected_error is not None:
            require(error_code(result) == expected_error and result.returncode != 0,
                    f"Expected MySQL error {expected_error}, got {error_code(result)}")
            if key_name is not None:
                require(key_name in result.stderr, f"Expected MySQL to identify index {key_name}")
        else:
            require(result.returncode == 0, f"Unexpected MySQL error {error_code(result)} in {schema or 'sandbox'}")
        return result.stdout.strip()

    def apply(self, schema, version, expected_error=None):
        return self.sql(schema, (REVIEW / "drafts" / DRAFTS[version - 1]).read_text(encoding="utf-8"), expected_error)

    def start(self):
        subprocess.run([*self.server_options, "--initialize-insecure"], check=True,
                       capture_output=True, timeout=40, env=self.env, creationflags=subprocess.CREATE_NO_WINDOW)
        return subprocess.Popen([*self.server_options, "--skip-networking", "--mysqlx=OFF", "--skip-log-bin",
                                 "--shared-memory=ON", f"--shared-memory-base-name={self.endpoint}"],
                                stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL, env=self.env,
                                creationflags=subprocess.CREATE_NO_WINDOW)

    def check_identity(self, process):
        deadline = time.monotonic() + 20
        while time.monotonic() < deadline and process.poll() is None:
            result = self.client("SELECT @@skip_networking, @@shared_memory_base_name, @@datadir, VERSION();")
            if result.returncode == 0:
                skip_networking, endpoint, data, version = result.stdout.strip().split("\t")
                require(skip_networking == "1" and endpoint == self.endpoint
                        and Path(data).resolve() == self.data.resolve(), "Connection is outside the disposable server")
                require(version.startswith("8.0."), "This rehearsal targets MySQL 8.0")
                print(f"Verified disposable MySQL {version}, TCP disabled")
                return
            time.sleep(0.25)
        raise RuntimeError("The new MySQL process was unreachable over its private shared-memory name")


def error_code(result):
    match = re.search(r"\bERROR (\d+)\b", result.stderr)
    return int(match.group(1)) if match else None


def create_schema(db, schema):
    db.sql(None, f"CREATE DATABASE {schema} CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;")


def check_unique_indexes(db, schema):
    rows = db.sql(schema, """
        SELECT index_name, column_name, is_nullable, non_unique, IFNULL(sub_part, 0)
        FROM information_schema.statistics JOIN information_schema.columns
        USING (table_schema, table_name, column_name)
        WHERE table_schema = DATABASE() AND table_name = 'users' AND index_name LIKE 'uq%'
        ORDER BY index_name;
        """)
    require(rows == "uq_users_email_key\temail_key\tNO\t0\t0\nuq_users_username_key\tusername_key\tNO\t0\t0",
            "Expected both named full-length unique indexes and required keys")


def insert_account(db, schema, username, email, username_key, email_key, error=None, index=None):
    # All values are hand-written synthetic fixtures. Keys are expected canonical UTF-8 bytes.
    values = (username, email, username_key, email_key)
    literals = ", ".join("NULL" if value is None else f"X'{value.encode('utf-8').hex()}'" for value in values)
    db.sql(schema, f"INSERT INTO users (username, email, username_key, email_key) VALUES ({literals});", error, index)


def fresh_schema(db):
    schema = "migration_it_fresh"
    create_schema(db, schema)
    for version in (1, 2, 3):
        db.apply(schema, version)
    require(db.sql(schema, "SELECT COUNT(*) FROM information_schema.tables WHERE table_schema = DATABASE();") == "6",
            "Fresh migration did not create the six application tables")
    check_unique_indexes(db, schema)
    insert_account(db, schema, "Lifter", "alice@example.test", "LIFTER", "ALICE@EXAMPLE.TEST")
    insert_account(db, schema, "lifter", "new@example.test", "LIFTER", "NEW@EXAMPLE.TEST", 1062, "uq_users_username_key")
    insert_account(db, schema, "New", "ALICE@EXAMPLE.TEST", "NEW", "ALICE@EXAMPLE.TEST", 1062, "uq_users_email_key")
    insert_account(db, schema, "New", "new@example.test", None, "NEW@EXAMPLE.TEST", 1048)
    insert_account(db, schema, "Lífter", "accent@example.test", "LÍFTER", "ACCENT@EXAMPLE.TEST")
    collations = db.sql(schema, """
        SELECT COUNT(*) FROM users WHERE UPPER(username) = UPPER(_utf8mb4'LIFTER');
        SELECT COUNT(*) FROM users WHERE username_key = X'4c4946544552';
        SELECT _utf8mb4'café' COLLATE utf8mb4_0900_ai_ci = _utf8mb4'cafe',
               _utf8mb4'café' COLLATE utf8mb4_0900_ai_ci = _utf8mb4 X'63616665cc81',
               _utf8mb4'Straße' COLLATE utf8mb4_0900_ai_ci = _utf8mb4'STRASSE',
               _utf8mb4'Lifter' COLLATE utf8mb4_0900_ai_ci = _utf8mb4'Lifter ';
        """)
    require(collations == "2\n1\n1\t1\t1\t0", "Unexpected MySQL default collation comparison for synthetic pairs")

    for field in ("username", "email"):
        key_column = f"{field}_key"
        barrier = threading.Barrier(2, timeout=5)

        def compete(number):
            username = "race" if field == "username" else f"race_email_{number}"
            email = "race@example.test" if field == "email" else f"race_{number}@example.test"
            barrier.wait()
            return db.client(f"""
                START TRANSACTION;
                INSERT INTO users (username, email, username_key, email_key)
                VALUES ('{username}', '{email}', '{username.upper()}', '{email.upper()}');
                DO SLEEP(0.25);
                COMMIT;
                """, schema)

        with ThreadPoolExecutor(max_workers=2) as workers:
            results = list(workers.map(compete, (1, 2)))
        failures = [result for result in results if result.returncode != 0]
        require(len(failures) == 1 and error_code(failures[0]) == 1062 and f"uq_users_{key_column}" in failures[0].stderr,
                f"Expected exactly one named duplicate error in the {field} race")
    require(db.sql(schema, "SELECT COUNT(*) FROM users;") == "4", "Expected one committed account from each race")
    print("PASS fresh schema, named indexes, null and case variants, MySQL collation, concurrent inserts")


def populated_upgrade(db):
    schema = "migration_it_upgrade"
    create_schema(db, schema)
    # V1 makes the synthetic legacy fixture. The real upgrade starts after a verified V1 baseline.
    db.apply(schema, 1)
    db.sql(schema, """
        INSERT INTO users VALUES (17, 'Lifter', 'alice@example.test', NULL);
        INSERT INTO exercises VALUES (21, 'Row', NULL);
        INSERT INTO workout_logs VALUES (31, 17, 21, '2026-01-02');
        INSERT INTO exercise_sets VALUES (41, 31, 1, 23.5, 8);
        INSERT INTO nutrition_logs VALUES (51, 17, '2026-01-02', 2200, 135, 250, 65);
        INSERT INTO body_weight_logs VALUES (61, 17, '2026-01-02', 60.25);
        """)
    snapshot = "SELECT id, username, email, password FROM users;" + "".join(
        f"SELECT * FROM {table};" for table in TABLES[1:])
    before = db.sql(schema, snapshot)
    db.apply(schema, 2)
    db.sql(schema, "UPDATE users SET username_key = 'LIFTER', email_key = 'ALICE@EXAMPLE.TEST' WHERE id = 17;")
    check_key_preflight(db, schema, (0, 0, 0, 0))
    db.apply(schema, 3)
    check_unique_indexes(db, schema)
    require(db.sql(schema, snapshot) == before, "The upgrade changed fixture IDs, links or original values")
    print("PASS populated SQL upgrade and existing records preserved across all six tables")


def check_key_preflight(db, schema, expected):
    statements = (REVIEW / "preflight_keys.sql").read_text(encoding="utf-8")
    output = db.sql(schema, statements)
    require(tuple(int(line.split("\t")[1]) for line in output.splitlines()) == expected,
            "Unexpected canonical-key preflight counts")


def failed_migration(db):
    schema = "migration_it_invalid"
    create_schema(db, schema)
    db.apply(schema, 1)
    db.sql(schema, """
        INSERT INTO users (id, username, email) VALUES
            (1, 'Lifter', 'same@example.test'), (2, 'Lifter', 'same@example.test'),
            (3, ' lifter ', 'SAME@example.test'), (4, NULL, NULL);
        INSERT INTO exercises (id, name) VALUES (1, 'Row');
        INSERT INTO workout_logs (id, exercise_id) VALUES (1, 1);
        INSERT INTO exercise_sets (workout_log_id) VALUES (1);
        -- Simulate a disposable legacy schema that was missing one foreign key.
        ALTER TABLE nutrition_logs DROP FOREIGN KEY fk_nutrition_logs_user;
        INSERT INTO nutrition_logs (user_id) VALUES (999);
        """)
    audit = db.sql(schema, (REVIEW / "preflight_legacy.sql").read_text(encoding="utf-8"))
    for metric in ("username.exact\t1\t2", "email.exact\t1\t2", "username.old_lookup\t1\t2", "email.old_lookup\t1\t3",
                   "username.sql_space_and_case\t1\t3", "email.sql_space_and_case\t1\t3",
                   "users.username_missing_or_invalid\t1", "users.credential_missing_or_invalid_shape\t4",
                   "workout_logs.user\t1\t0", "nutrition_logs.user\t0\t1",
                   "exercise_sets.parent_exists_without_resolved_owner\t1"):
        require(metric in audit.splitlines(), f"Legacy preflight did not report expected counts for {metric.split()[0]}")
    require("same@example.test" not in audit and "Lifter" not in audit, "Preflight exposed a fixture identity")
    db.apply(schema, 2)
    db.sql(schema, "UPDATE users SET username_key = 'LIFTER', email_key = 'SAME@EXAMPLE.TEST' WHERE id < 4;")
    check_key_preflight(db, schema, (1, 1, 3, 3))
    db.apply(schema, 3, 1138)
    db.sql(schema, "UPDATE users SET username_key = 'OTHER', email_key = 'OTHER@EXAMPLE.TEST' WHERE id = 4;")
    db.apply(schema, 3, 1062)
    metadata = db.sql(schema, """
        SELECT COUNT(*) FROM information_schema.columns WHERE table_schema = DATABASE()
        AND table_name = 'users' AND column_name IN ('username_key', 'email_key') AND is_nullable = 'YES';
        SELECT COUNT(*) FROM information_schema.statistics WHERE table_schema = DATABASE()
        AND table_name = 'users' AND index_name LIKE 'uq%';
        SELECT COUNT(*) FROM users;
        """)
    require(metadata == "2\n0\n4", "Failed V3 changed the staged columns, indexes or fixture rows")
    print("PASS duplicate, missing owner and orphan preflight counts, failed V3 preserved rows and staged schema")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mysql-bin", required=True, type=Path, help="directory of installed MySQL 8.0 binaries")
    args = parser.parse_args()
    require(os.name == "nt", "This rehearsal uses Windows shared memory")
    mysql_bin = args.mysql_bin.resolve(strict=True)
    require(all((mysql_bin / binary).is_file() for binary in ("mysql.exe", "mysqld.exe")),
            "Both MySQL 8.0 binaries are needed")
    target = REVIEW.parent / "target"
    target.mkdir(exist_ok=True)
    require(target.resolve() == target, "The rehearsal target directory must stay inside backend")
    with tempfile.TemporaryDirectory(prefix="mysql-rehearsal-", dir=target) as temporary:
        directory = Path(temporary).resolve()
        require(directory.parent == target, "The disposable directory must be a direct child of backend/target")
        db = Sandbox(mysql_bin, directory)
        server = db.start()
        verified = False
        try:
            db.check_identity(server)
            verified = True
            fresh_schema(db)
            populated_upgrade(db)
            failed_migration(db)
        finally:
            if server.poll() is None:
                try:
                    if verified:
                        db.client("SHUTDOWN;")
                        server.wait(timeout=10)
                finally:
                    if server.poll() is None:
                        server.kill()
                        server.wait(timeout=10)


if __name__ == "__main__":
    main()
