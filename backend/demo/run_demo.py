"""Prepare a new disposable Windows/MySQL demo, then test it through React and Vite."""

import argparse
from collections import deque
import os
from pathlib import Path
import re
import socket
import subprocess
import sys
import tempfile
import threading
import time
import uuid

BACKEND = Path(__file__).resolve().parents[1]
FRONTEND = BACKEND.parent / "frontend"
sys.path.insert(0, str(BACKEND / "migration-review"))
from test_disposable_mysql import Sandbox, TEST_PRIVILEGES, require


def command_environment():
    blocked_prefixes = ("GYM_", "SPRING_", "MYSQL_", "FLYWAY_", "VITE_", "SERVER_", "DATABASE_", "LOGGING_")
    blocked_names = {"DB_PASSWORD", "MAVEN_ARGS", "MAVEN_OPTS", "JAVA_TOOL_OPTIONS", "JDK_JAVA_OPTIONS", "_JAVA_OPTIONS"}
    return {key: value for key, value in os.environ.items()
            if not key.upper().startswith(blocked_prefixes) and key.upper() not in blocked_names}


def setup_accounts(db, schema, token, app_password, migration_password):
    runtime = f"'gym_demo_app_{token}'@'127.0.0.1'"
    migrator = f"'gym_demo_mig_{token}'@'127.0.0.1'"
    grant_schema = schema.replace("_", "\\_")
    db.sql(None, f"""
        CREATE DATABASE `{schema}` CHARACTER SET utf8mb4 COLLATE utf8mb4_0900_ai_ci;
        CREATE USER {runtime} IDENTIFIED BY '{app_password}' REQUIRE SSL;
        CREATE USER {migrator} IDENTIFIED BY '{migration_password}' REQUIRE SSL;
        GRANT SELECT, INSERT, UPDATE, DELETE ON `{grant_schema}`.* TO {runtime};
        GRANT {TEST_PRIVILEGES} ON `{grant_schema}`.* TO {migrator};
    """)


def verified_backend_port(process, lines):
    # Use the listener's Windows PID rather than assuming that a free port
    # remained available or that the process used a particular log format.
    listener = re.compile(rf"^\s*TCP\s+127\.0\.0\.1:(\d+)\s+0\.0\.0\.0:0\s+\S+\s+{process.pid}\s*$",
                          re.MULTILINE)
    deadline = time.monotonic() + 45
    while time.monotonic() < deadline:
        require(process.poll() is None, "\n".join(tuple(lines)))
        sockets = subprocess.check_output(["netstat.exe", "-ano", "-p", "tcp"], text=True, errors="replace",
                                          timeout=5, creationflags=subprocess.CREATE_NO_WINDOW)
        ports = listener.findall(sockets)
        if len(ports) == 1 and ports[0] != "8080":
            return ports[0]
        time.sleep(0.25)
    raise RuntimeError("The loopback demo backend did not become ready.\n" + "\n".join(tuple(lines)[-25:]))


def run_demo(db, port, server_uuid, args):
    token = uuid.uuid4().hex[:16]
    schema = f"gym_demo_{token}"
    app_password, migration_password = uuid.uuid4().hex, uuid.uuid4().hex
    setup_accounts(db, schema, token, app_password, migration_password)
    print(f"Demo MySQL identity: UUID={server_uuid}, 127.0.0.1:{port}, schema={schema}, datadir={db.data}", flush=True)

    env = command_environment()
    env.update(GYM_DEMO_DB_PORT=str(port), GYM_DEMO_DB_SCHEMA=schema, GYM_DEMO_DB_UUID=server_uuid,
               GYM_DEMO_DB_DATADIR=str(db.data), GYM_DEMO_DB_USER=f"gym_demo_app_{token}",
               GYM_DEMO_DB_PASSWORD=app_password)
    migration_env = dict(env, GYM_DEMO_DB_MIGRATION_PASSWORD=migration_password, GYM_DEMO_DB_MARKER=db.endpoint)
    maven = ["mvn.cmd", "-B", "-ntp", "-Pmysql-rehearsal", "-Dtest=DemoDatabaseConfigTest",
             "-Dit.test=DemoEnvironmentRehearsal", f"-Dmaven.repo.local={BACKEND / 'target/maven-repository'}", "verify"]
    if args.offline:
        maven.insert(1, "-o")
    subprocess.run(maven, cwd=BACKEND, env=migration_env, check=True, timeout=240)
    jar = BACKEND / "target/gym-tracker-0.0.1-SNAPSHOT.jar"
    java = Path(env["JAVA_HOME"]) / "bin" / "java.exe"
    with subprocess.Popen(
            [str(java), "-jar", str(jar), "--spring.profiles.active=demo"],
            cwd=BACKEND, env=env, stdout=subprocess.PIPE, stderr=subprocess.STDOUT,
            encoding="utf-8", errors="replace",
            creationflags=subprocess.CREATE_NO_WINDOW) as backend:
        lines = deque(maxlen=150)

        def read_backend_log():
            for line in backend.stdout:
                lines.append(line.rstrip())

        reader = threading.Thread(target=read_backend_log, daemon=True)
        reader.start()
        try:
            proxy_env = dict(command_environment(), GYM_API_PORT=verified_backend_port(backend, lines))
            subprocess.run(["node", "tests/demo-smoke.mjs"], cwd=FRONTEND, env=proxy_env, check=True, timeout=85)
            if args.serve:
                subprocess.run(["node", "node_modules/vite/bin/vite.js", "--host", "127.0.0.1", "--port", "0", "--strictPort"],
                               cwd=FRONTEND, env=proxy_env, check=True)
        finally:
            if backend.poll() is None:
                backend.terminate()
                backend.wait(timeout=15)
            reader.join(timeout=5)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--mysql-bin", type=Path, required=True, help="installed MySQL 8.0 bin directory")
    parser.add_argument("--offline", action="store_true", help="use locally cached Maven dependencies")
    parser.add_argument("--serve", action="store_true", help="keep the loopback demo available after the smoke test")
    args = parser.parse_args()
    require(os.name == "nt", "The launcher uses Windows MySQL shared memory")
    mysql_bin = args.mysql_bin.resolve(strict=True)
    require(all((mysql_bin / name).is_file() for name in ("mysql.exe", "mysqld.exe")), "MySQL executables not found")
    require((FRONTEND / "node_modules/vite/bin/vite.js").is_file(), "Run npm.cmd ci in frontend first")
    java_home = os.environ.get("JAVA_HOME")
    require(java_home and (Path(java_home) / "bin" / "java.exe").is_file(), "Set JAVA_HOME to a JDK 17 or newer")

    target = BACKEND / "target"
    target.mkdir(exist_ok=True)
    require(target.resolve() == target, "backend/target must not resolve outside the checkout")
    with tempfile.TemporaryDirectory(prefix="mysql-demo-", dir=target) as temporary:
        directory = Path(temporary).resolve()
        require(directory.parent == target, "The disposable directory must be a direct child of backend/target")
        db = Sandbox(mysql_bin, directory)
        db.env = dict(command_environment(), MYSQL_TEST_LOGIN_FILE=db.env["MYSQL_TEST_LOGIN_FILE"])
        original = db.start()
        verified = False
        try:
            server_uuid = db.check_identity(original)
            verified = True
            root_password = uuid.uuid4().hex
            db.sql(None, f"ALTER USER 'root'@'localhost' IDENTIFIED BY '{root_password}';")
            db.root_password = root_password
        finally:
            db.stop(original, verified)

        with socket.socket() as probe:
            probe.bind(("127.0.0.1", 0))
            port = probe.getsockname()[1]
        require(1024 <= port <= 65535 and port != 3306, "Reserved or default MySQL port refused")
        server = db.launch(port)
        verified = False
        try:
            require(db.check_identity(server, port) == server_uuid, "Unexpected MySQL server UUID")
            verified = True
            run_demo(db, port, server_uuid, args)
        finally:
            db.stop(server, verified)


if __name__ == "__main__":
    try:
        main()
    except KeyboardInterrupt:
        pass
