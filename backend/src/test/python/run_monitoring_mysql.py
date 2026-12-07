import argparse
import pathlib
import re
import socket
import subprocess
import tempfile
import time
import xml.etree.ElementTree as ET
import os
import sys
sys.stdout.reconfigure(encoding="utf-8", errors="replace")

parser = argparse.ArgumentParser(description="Run C backend tests in a fresh, isolated MySQL instance.")
parser.add_argument("--mysql-bin", required=True)
parser.add_argument("--maven", default="mvn")
args = parser.parse_args()
root = pathlib.Path(__file__).resolve().parents[4]
mysql_bin = pathlib.Path(args.mysql_bin)
target = root / "backend" / "target"
target.mkdir(exist_ok=True)
run = pathlib.Path(tempfile.mkdtemp(prefix="monitoring-mysql-", dir=target))
data = pathlib.Path(tempfile.mkdtemp(prefix="ev-monitoring-data-")) / "data"
with socket.socket() as probe:
    probe.bind(("127.0.0.1", 0))
    port = probe.getsockname()[1]

def execute(sql):
    result = subprocess.run([str(mysql_bin / "mysql.exe"), "--no-defaults",
                             "--protocol=TCP", "-h127.0.0.1", f"-P{port}", "-uroot",
                             "--default-character-set=utf8mb4", "--batch"],
                            input=sql.encode("utf-8"), capture_output=True)
    if result.returncode:
        raise RuntimeError(result.stderr.decode("utf-8", "replace"))
    return result.stdout.decode("utf-8", "replace")

init = subprocess.run([str(mysql_bin / "mysqld.exe"), "--no-defaults", "--initialize-insecure",
                       f"--datadir={data}", "--console"], capture_output=True)
(run / "initialize.log").write_bytes(init.stdout + init.stderr)
if init.returncode:
    raise RuntimeError("Isolated MySQL initialization failed. See " + str(run))
with (run / "server.log").open("wb") as server_log:
    server = subprocess.Popen([str(mysql_bin / "mysqld.exe"), "--no-defaults",
            f"--datadir={data}", "--bind-address=127.0.0.1", f"--port={port}",
            "--mysqlx=OFF", "--console"], stdout=server_log, stderr=server_log,
            creationflags=getattr(subprocess, "CREATE_NO_WINDOW", 0))
    try:
        for attempt in range(100):
            if server.poll() is not None:
                raise RuntimeError("Isolated server exited. See " + str(run))
            try:
                version = execute("SELECT VERSION();")
                break
            except RuntimeError:
                time.sleep(0.2)
        else:
            raise RuntimeError("Timed out waiting for isolated MySQL")
        sql = (root / "database/init.sql").read_text(encoding="utf-8-sig")
        sql = re.sub(r"(?m)^SOURCE ([^;]+);",
                     lambda match: (root / match.group(1)).read_text(encoding="utf-8-sig"), sql)
        execute(sql)
        for migration in sorted((root / "database/migrations").glob("*assets*.sql")):
            execute("USE ev_charging;\n" + migration.read_text(encoding="utf-8-sig"))
        execute((root / "database/seed/unified.sql").read_text(encoding="utf-8-sig"))
        execute("USE ev_charging;\n" + (root / "database/objects/assets.sql").read_text(encoding="utf-8-sig"))
        verification = execute((root / "database/seed/verify_unified.sql").read_text(encoding="utf-8-sig"))
        check_rows = []
        lines = verification.splitlines()
        for index, line in enumerate(lines):
            if line == "check_name	violation_count":
                check_rows.append(lines[index + 1].split("	"))
        if len(check_rows) != 14 or any(row[-1] != "0" for row in check_rows):
            raise RuntimeError("Unified fixture checks failed")
        (run / "unified-verification.txt").write_text(verification, encoding="utf-8")
        execute("USE ev_charging;\n" + (root / "database/seed/membership_rbac.sql").read_text(encoding="utf-8-sig"))
        maven = [args.maven, "-o", "-Dmaven.repo.local=" + os.environ.get("EV_MAVEN_REPO", str(root.parents[1] / "tmp/ev-bootstrap-qa/m2-cache")), "-f", str(root / "backend/pom.xml"),
                 "-Dtest=com.evcharging.monitoring.*Test", "-Dmonitoring.mysql.tests=true",
                 f"-Dassets.test.url=jdbc:mysql://127.0.0.1:{port}/ev_charging?connectionTimeZone=UTC",
                 "test"]
        agent = root.parents[1] / "tmp/ev-bootstrap-qa/m2-cache/net/bytebuddy/byte-buddy-agent/1.17.8/byte-buddy-agent-1.17.8.jar"
        if agent.exists():
            maven.insert(-1, "-DargLine=-javaagent:" + str(agent))
        tests_started = time.time()
        with (run / "tests.log").open("wb") as output:
            test_env = dict(os.environ, TEST_DB_URL=f"jdbc:mysql://127.0.0.1:{port}/ev_charging?connectionTimeZone=UTC", TEST_DB_USER="root", TEST_DB_PASSWORD="")
            result = subprocess.run(maven, cwd=root, env=test_env, stdout=output, stderr=subprocess.STDOUT)
        summaries = []
        for report in (target / "surefire-reports").glob("TEST-*.xml"):
            if not report.name.startswith("TEST-com.evcharging.monitoring.") or report.stat().st_mtime < tests_started:
                continue
            suite = ET.parse(report).getroot()
            summaries.append({key: suite.attrib.get(key, "") for key in
                              ("name", "tests", "failures", "errors", "skipped")})
        (run / "results.txt").write_text(version + "\n" + "\n".join(map(str, summaries)), encoding="utf-8")
        print("Test evidence:", run)
        print("\n".join(map(str, summaries)))
        expected = {p.stem for p in (root / "backend/src/test/java/com/evcharging/monitoring").glob("*Test.java")}
        reported = {summary["name"].rsplit(".", 1)[-1] for summary in summaries}
        if not result.returncode and (expected != reported or any(suite["skipped"] != "0" for suite in summaries)):
            raise RuntimeError("C test reports are incomplete or contain skipped tests")
        # 在全部 Service 测试之后安装 C 对象，验证原有演示库升级也能创建。
        if not result.returncode:
            execute("USE ev_charging;\n" + (root / "database/objects/monitoring.sql").read_text(encoding="utf-8-sig"))
            try:
                execute("USE ev_charging; UPDATE maintenance_work_order SET status='ARRIVED', arrived_at=UTC_TIMESTAMP(3) WHERE id=11;")
            except RuntimeError as error:
                if '45000' not in str(error): raise
            else:
                raise RuntimeError("Transition guard did not reject a skipped step")
            print("C SQL objects installed; transition guard rejected skipped state")
        if result.returncode:
            print((run / "tests.log").read_text(encoding="utf-8", errors="replace")[-14000:])
            raise SystemExit(result.returncode)
    finally:
        if server.poll() is None:
            try:
                subprocess.run([str(mysql_bin / "mysqladmin.exe"), "--no-defaults",
                        "--protocol=TCP", "-h127.0.0.1", f"-P{port}", "-uroot", "shutdown"],
                        capture_output=True, timeout=15)
                server.wait(timeout=15)
            except (subprocess.TimeoutExpired, OSError):
                server.terminate()
                server.wait(timeout=15)
