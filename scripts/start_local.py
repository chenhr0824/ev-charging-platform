"""Start a private persistent MySQL demo, Spring Boot and Vite on Windows."""
import base64
import hashlib
import json
import re
import os
from pathlib import Path
import secrets
import shutil
import socket
import subprocess
import sys
import time
from urllib.request import urlopen

ROOT = Path(__file__).resolve().parents[1]
STATE = Path(os.environ.get("EV_LOCAL_HOME", Path(os.environ["LOCALAPPDATA"]) / "EVChargingCourse"))
DB_PORT = int(os.getenv("EV_LOCAL_DB_PORT", "33319"))
def choose_port(variable, candidates):
    for port in ([int(os.environ[variable])] if variable in os.environ else candidates):
        try:
            with socket.socket() as probe:
                probe.bind(("127.0.0.1", port))
            return port
        except OSError:
            continue
    raise RuntimeError(f"没有可用端口，请设置 {variable}。")


API_PORT = choose_port("EV_LOCAL_API_PORT", [8080, 18083, 18084])
WEB_PORT = choose_port("EV_LOCAL_WEB_PORT", [5173, 5174, 15173])
processes = []
streams = []


def tool(name, alternatives=()):
    path = shutil.which(name) or next((str(p) for p in alternatives if p.is_file()), None)
    if not path:
        raise RuntimeError(f"找不到 {name}，请安装并加入 PATH。")
    return path


def run(args, **kwargs):
    subprocess.run(args, check=True, **kwargs)


def spawn(args, name, cwd, env):
    stream = (STATE / (name + ".log")).open("wb")
    streams.append(stream)
    process = subprocess.Popen(args, cwd=cwd, env=env, stdout=stream, stderr=subprocess.STDOUT)
    processes.append(process)
    return process


def wait_ready(check, process, name, timeout=90):
    deadline = time.monotonic() + timeout
    while time.monotonic() < deadline:
        if process.poll() is not None:
            break
        try:
            if check():
                return
        except OSError:
            pass
        time.sleep(0.5)
    raise RuntimeError(f"{name} 启动失败，详见 {STATE / (name + '.log')}")


def repair_legacy_demo_roles(sql, import_seed):
    legacy_assignments = sql("""
        SELECT COUNT(*)
        FROM ev_charging.sys_account a
        JOIN ev_charging.sys_user_role ar ON ar.account_id = a.id
        JOIN ev_charging.sys_role r ON r.id = ar.role_id
        WHERE a.account_type = 'STAFF'
          AND (a.id, a.username) IN (
              (41, 'demo_staff_01'), (42, 'demo_staff_02'),
              (43, 'demo_staff_03'), (44, 'demo_staff_04')
          )
          AND r.role_code IN ('PLATFORM_1', 'PLATFORM_2', 'PLATFORM_3', 'PLATFORM_4')
    """)
    if legacy_assignments == "0":
        return False
    print("补齐旧演示库的正式角色和权限…", flush=True)
    import_seed("database/seed/membership_rbac.sql")
    return True


def start():
    os.chdir(ROOT)
    qa = ROOT.parents[1] / "tmp" / "ev-bootstrap-qa"
    env = os.environ.copy()
    candidates = []
    if env.get("JAVA_HOME"):
        candidates.append(Path(env["JAVA_HOME"].strip('"')))
    candidates.extend(qa.glob("jdk-17*"))
    if shutil.which("javac.exe"):
        candidates.append(Path(shutil.which("javac.exe")).resolve().parents[1])
    jdk = None
    for candidate in candidates:
        release = candidate / "release"
        if ((candidate / "bin/javac.exe").is_file() and release.is_file()
                and re.search(r'^JAVA_VERSION="17(?:[.+"-])', release.read_text(), re.MULTILINE)):
            jdk = candidate.resolve()
            break
    if jdk is None:
        raise RuntimeError("需要 JDK 17。请在当前 CMD 将 JAVA_HOME 设置为 JDK 17 的安装目录。")
    env["JAVA_HOME"] = str(jdk)
    env["PATH"] = str(jdk / "bin") + os.pathsep + env["PATH"]
    java = str(jdk / "bin/java.exe")
    print("本次启动使用 JDK 17:", jdk, flush=True)
    mvn = tool("mvn.cmd", (Path.home() / ".m2/wrapper/dists").glob("**/bin/mvn.cmd"))
    npm = tool("npm.cmd")
    server = tool("mysqld.exe")
    client = tool("mysql.exe")
    STATE.mkdir(parents=True, exist_ok=True)
    if not str(STATE).isascii():
        raise RuntimeError("请设置 EV_LOCAL_HOME 为英文路径，例如 E:\\ev-local-demo。")
    for port in (DB_PORT, API_PORT, WEB_PORT):
        with socket.socket() as probe:
            probe.bind(("127.0.0.1", port))

    flags = []
    cache = os.environ.get("EV_MAVEN_REPO")
    if not cache and (qa / "m2-cache").is_dir():
        cache = str(qa / "m2-cache")
    if cache:
        flags.append("-Dmaven.repo.local=" + cache)
    if os.getenv("EV_MAVEN_OFFLINE") == "1":
        flags.append("-o")
    print("编译后端并检查前端依赖…", flush=True)
    run([mvn, *flags, "-q", "-f", "backend/pom.xml", "-DskipTests", "package"], env=env)
    frontend = ROOT / "frontend"
    if not (frontend / "node_modules/.bin/vite.cmd").exists():
        run([npm, "ci"], cwd=frontend)

    data = STATE / "data"
    credential = STATE / "demo-password"
    init = STATE / "first-start.sql"
    ready = STATE / "schema-v1.ready"
    if data.exists() and not credential.is_file():
        raise RuntimeError("该目录已有其他数据。请选用新的 EV_LOCAL_HOME。")
    if not credential.exists():
        credential.write_text(secrets.token_hex(24), encoding="ascii")
    password = credential.read_text(encoding="ascii").strip()
    if not data.exists():
        init.write_text("ALTER USER 'root'@'localhost' IDENTIFIED BY '" + password + "';\n",
                        encoding="ascii")
        run([server, "--no-defaults", "--initialize-insecure", "--datadir=" + str(data)])
    args = [server, "--no-defaults", "--datadir=" + str(data), "--bind-address=127.0.0.1",
            "--port=" + str(DB_PORT), "--mysqlx=OFF", "--console"]
    if init.exists():
        args.append("--init-file=" + str(init))
    db = spawn(args, "mysql", ROOT, env)
    db_env = dict(env, MYSQL_PWD=password)
    cli = [client, "--no-defaults", "--host=127.0.0.1", "--port=" + str(DB_PORT),
           "--user=root", "--default-character-set=utf8mb4", "--batch", "--skip-column-names"]

    def sql(statement):
        return subprocess.check_output(cli + ["-e", statement], cwd=ROOT, env=db_env,
                                       stderr=subprocess.PIPE).decode("utf-8").strip()

    def import_seed(path):
        run(cli + ["ev_charging"], input=(ROOT / path).read_bytes(), env=db_env, stdout=subprocess.DEVNULL)

    def db_ready():
        try:
            return sql("SELECT 1") == "1"
        except subprocess.CalledProcessError:
            return False

    wait_ready(db_ready, db, "mysql")
    init.unlink(missing_ok=True)
    if not ready.exists():
        if sql("SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='ev_charging'") != "0":
            raise RuntimeError("上次初始化未完成。原数据仍保存在该目录，可用新的 EV_LOCAL_HOME 启动。")
        for file in ["database/init.sql", "database/seed/unified.sql", "database/seed/membership_rbac.sql",
                     *[p.relative_to(ROOT).as_posix() for p in sorted((ROOT / "database/objects").glob("*.sql"))]]:
            print("导入", file, flush=True)
            # Flatten SOURCE so the batch client stops on the first SQL error.
            def expand(path):
                lines = []
                for line in (ROOT / path).read_text(encoding="utf-8-sig").splitlines(keepends=True):
                    if line.strip().upper().startswith("SOURCE "):
                        lines.append(expand(line.strip()[7:].rstrip(";")) + "\n")
                    else:
                        lines.append(line)
                return "".join(lines)
            prefix = "" if file.endswith("/init.sql") else "USE ev_charging;\n"
            run(cli, input=(prefix + expand(file)).encode("utf-8"), env=db_env, stdout=subprocess.DEVNULL)
        sql("CREATE USER 'ev_app'@'localhost' IDENTIFIED BY '" + secrets.token_hex(32) + "'")
        sql("GRANT SELECT,INSERT,UPDATE,DELETE,EXECUTE ON ev_charging.* TO 'ev_app'@'localhost'")
        ready.touch()

    # C 的新触发器只校验状态，不重复插入 Service 已写的事件；已有演示库也需升级。
    guard_marker = STATE / "monitoring-transition-guard-v1.ready"
    if not guard_marker.exists():
        run(cli + ["ev_charging"], input=(ROOT / "database/migrations/20261207_monitoring_guard.sql").read_bytes(),
            env=db_env, stdout=subprocess.DEVNULL)
        guard_marker.touch()

    enrollment_columns = sql("""
        SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='ev_charging'
        AND ((table_name='member_user' AND column_name='legal_name_cipher')
          OR (table_name='coupon_activity' AND column_name='campaign_key'))
    """)
    if enrollment_columns != "2":
        script = ROOT / "database/migrations/20261121_membership_enrollment.sql"
        run(cli + ["ev_charging"], input=script.read_bytes(), env=db_env, stdout=subprocess.DEVNULL)
    review_history_tables = sql("""
        SELECT COUNT(*) FROM information_schema.tables WHERE table_schema='ev_charging'
        AND table_name='member_identity_review'
    """)
    if review_history_tables != "1":
        script = ROOT / "database/migrations/20261122_identity_review_audit.sql"
        run(cli + ["ev_charging"], input=script.read_bytes(), env=db_env, stdout=subprocess.DEVNULL)
    script = ROOT / "database/seed/demo_welcome_coupon.sql"
    run(cli + ["ev_charging"], input=script.read_bytes(), env=db_env, stdout=subprocess.DEVNULL)

    partition_marker = STATE / "monitor-partitions-v2.ready"
    if not partition_marker.exists():
        for script in ("database/migrations/20261121_monitor_partitions.sql", "database/seed/upgrade_demo.sql"):
            run(cli + ["ev_charging"], input=(ROOT / script).read_bytes(), env=db_env, stdout=subprocess.DEVNULL)
        partition_marker.touch()
    location_marker = STATE / "demo-beijing-locations.ready"
    if not location_marker.exists():
        run(cli + ["ev_charging"], input=(ROOT / "database/seed/demo_station_locations.sql").read_bytes(),
            env=db_env, stdout=subprocess.DEVNULL)
        location_marker.touch()
    guns_marker = STATE / "all-demo-stations-three-guns.ready"
    if not guns_marker.exists():
        run(cli + ["ev_charging"], input=(ROOT / "database/seed/demo_station_guns.sql").read_bytes(),
            env=db_env, stdout=subprocess.DEVNULL)
        guns_marker.touch()
    requests_marker = STATE / "service-requests.ready"
    if not requests_marker.exists():
        for script in ("database/migrations/20261121_service_request.sql", "database/seed/service_requests.sql"):
            run(cli + ["ev_charging"], input=(ROOT / script).read_bytes(), env=db_env, stdout=subprocess.DEVNULL)
        requests_marker.touch()
    direct_fault_marker = STATE / "direct-fault-reports.ready"
    if not direct_fault_marker.exists():
        script = ROOT / "database/migrations/20261122_direct_fault_reports.sql"
        run(cli + ["ev_charging"], input=script.read_bytes(), env=db_env, stdout=subprocess.DEVNULL)
        direct_fault_marker.touch()
    if sql("SELECT COUNT(*) FROM information_schema.columns WHERE table_schema='ev_charging' AND table_name='charging_order' AND column_name='last_meter_at'") == "0":
        sql("ALTER TABLE ev_charging.charging_order ADD COLUMN last_meter_at DATETIME(3) NULL")
    repaired_roles = repair_legacy_demo_roles(sql, import_seed)
    accounts_marker = STATE / "five-demo-accounts.ready"
    if repaired_roles or not accounts_marker.exists():
        import_seed("database/seed/demo_five_accounts.sql")
        accounts_marker.touch()
    app_secret = STATE / "app-password"
    if not app_secret.is_file():
        new_password = secrets.token_hex(32)
        sql("ALTER USER 'ev_app'@'localhost' IDENTIFIED BY '" + new_password + "'")
        app_secret.write_text(new_password, encoding="ascii")
    app_password = app_secret.read_text(encoding="ascii").strip()
    demo_key = base64.b64encode(hashlib.sha256(b"ev-coursework-synthetic-key").digest()).decode()
    env.update(SPRING_PROFILES_ACTIVE="demo", SERVER_PORT=str(API_PORT), SERVER_ADDRESS="127.0.0.1",
               SPRING_DATASOURCE_URL=f"jdbc:mysql://127.0.0.1:{DB_PORT}/ev_charging?connectionTimeZone=UTC",
               SPRING_DATASOURCE_USERNAME="ev_app", SPRING_DATASOURCE_PASSWORD=app_password,
               EV_PII_ENCRYPTION_KEY=demo_key, EV_PII_HMAC_KEY=demo_key)
    env["MONITORING_SCAN_ENABLED"] = "true"
    env["APP_DEMO_HEARTBEAT"] = "true"
    env["MONITORING_SCAN_OFFLINE_START_DELAY_MS"] = "30000"
    invoices = STATE / "invoices"
    invoices.mkdir(exist_ok=True)
    env.setdefault("EV_INVOICE_FILE_DIR", str(invoices))
    if Path(env["EV_INVOICE_FILE_DIR"]) == invoices:
        sample = ROOT / "backend/src/test/resources/fixtures/demo-invoice.pdf"
        for reference in sql("SELECT file_reference FROM ev_charging.customer_invoice_record WHERE application_no LIKE 'DEMO-%' AND file_reference IS NOT NULL").splitlines():
            if re.fullmatch(r"demo/customer/(?:red-)?[0-9]+[.]pdf", reference):
                destination = invoices / reference
                destination.parent.mkdir(parents=True, exist_ok=True)
                if not destination.exists():
                    shutil.copyfile(sample, destination)
    env["ASSETS_PHONE_KEY"] = demo_key
    jar = next((ROOT / "backend/target").glob("charging-platform-*.jar"))
    api = spawn([java, "-jar", str(jar)], "backend", ROOT, env)
    wait_ready(lambda: http_ok(f"http://127.0.0.1:{API_PORT}/api/health"), api, "backend")
    env["API_PROXY_TARGET"] = f"http://127.0.0.1:{API_PORT}"
    web = spawn([tool("node.exe"), "node_modules/vite/bin/vite.js", "--host", "127.0.0.1",
                 "--port", str(WEB_PORT)], "frontend", frontend, env)
    url = f"http://127.0.0.1:{WEB_PORT}"
    wait_ready(lambda: http_ok(url + "/api/health"), web, "frontend")
    (STATE / "local-ports.json").write_text(json.dumps({"web": WEB_PORT, "api": API_PORT, "db": DB_PORT}), encoding="ascii")
    print(f"已启动 {url}/login   车主 demo_owner_01，演示登录配置见 README。   按 Ctrl+C 停止。", flush=True)
    if "--no-browser" not in sys.argv:
        import webbrowser
        webbrowser.open(url)
    while all(p.poll() is None for p in processes):
        time.sleep(1)
    raise RuntimeError(f"服务提前结束，请检查 {STATE} 中的日志。")


def http_ok(url):
    with urlopen(url, timeout=3) as response:
        return response.status == 200


if __name__ == "__main__":
    try:
        start()
    except KeyboardInterrupt:
        pass
    except Exception as exc:
        print(exc, file=sys.stderr)
        sys.exit(1)
    finally:
        for proc in reversed(processes):
            if proc.poll() is None:
                if proc is processes[0] and (STATE / "demo-password").exists():
                    admin = shutil.which("mysqladmin.exe")
                    if admin:
                        subprocess.run([admin, "--no-defaults", "-h127.0.0.1", "-P" + str(DB_PORT),
                                        "-uroot", "shutdown"], env=dict(os.environ, MYSQL_PWD=(
                                            STATE / "demo-password").read_text().strip()),
                                       stdout=subprocess.DEVNULL, stderr=subprocess.DEVNULL)
                if proc.poll() is None:
                    proc.terminate()
                proc.wait()
        for stream in streams:
            stream.close()
