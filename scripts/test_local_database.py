"""Read-only checks on the private demo database created by start-local.cmd."""
import json
import os
import re
import subprocess
from decimal import Decimal
from pathlib import Path

root = Path(__file__).resolve().parents[1]
state = Path(os.environ.get("EV_LOCAL_HOME", Path(os.environ["LOCALAPPDATA"]) / "EVChargingCourse"))
env = dict(os.environ, MYSQL_PWD=(state / "app-password").read_text().strip())
ports_file = state / "local-ports.json"
ports = json.loads(ports_file.read_text()) if ports_file.is_file() else {}
cli = ["mysql", "--no-defaults", "-h127.0.0.1", "-P" + str(os.getenv("EV_LOCAL_DB_PORT", ports.get("db",33319))),
       "-uev_app", "--default-character-set=utf8mb4", "--raw", "-BN", "ev_charging"]


def query(sql):
    return subprocess.check_output(cli, input=sql.encode("utf-8"), env=env).decode("utf-8").strip()


def verify():
    tables = query("SHOW FULL TABLES WHERE Table_type='BASE TABLE'").splitlines()
    counts = {}
    for line in tables:
        name = line.split("\t")[0]
        if not re.fullmatch(r"[a-z_]+", name):
            raise ValueError(name)
        counts[name] = int(query("SELECT COUNT(*) FROM " + name))
    # Identity review audit events are produced by actual reviews, not by the seed.
    audit_rows = counts['member_identity_review']
    sample_counts = {name: count for name, count in counts.items() if name != 'member_identity_review'}
    short = {name: count for name, count in sample_counts.items() if count < 20}
    if short:
        raise AssertionError(short)
    print(f"{len(sample_counts)} 张样例数据表，最少 {min(sample_counts.values())} 行")
    print(f"实名审核审计表已安装，当前 {audit_rows} 行")
    demo_counts = query("""
        SELECT COUNT(g.id) FROM station s LEFT JOIN charging_pile p ON p.station_id=s.id
        LEFT JOIN charging_gun g ON g.pile_id=p.id
        WHERE s.id BETWEEN 1 AND 20 AND s.station_code=CONCAT('ST',LPAD(s.id,3,'0'))
        GROUP BY s.id ORDER BY s.id
    """).splitlines()
    if len(demo_counts) != 20 or any(int(n) < 3 for n in demo_counts):
        raise AssertionError(("示例站枪数不足", demo_counts))
    print("20 个示例站均有至少 3 把充电枪")
    layout = query("SELECT COUNT(DISTINCT partition_name),COUNT(*) FROM information_schema.partitions "
                   "WHERE table_schema=DATABASE() AND table_name='monitor_reading' AND subpartition_method='HASH'")
    if layout != "25\t100":
        raise AssertionError(("运行数据分区不符合月份及桩号布局",layout))
    print("运行数据 25 个时间分区，每区 4 个桩号子分区")
    for file in sorted((root / "database/objects").glob("*.sql")):
        names = re.findall(r"CREATE OR REPLACE (?:SQL SECURITY INVOKER )?VIEW (\w+)", file.read_text("utf-8-sig"), re.I)
        assert len(names) >= 3, file
        for name in names:
            query(f"SELECT * FROM {name} LIMIT 1")
        print(file.stem, "可查询视图", len(names))
    queries = re.sub(r"(?m)^--.*$", "", (root / "database/queries/acceptance.sql").read_text("utf-8"))
    for index, sql in enumerate(filter(str.strip, queries.split(";"))):
        rows = [x.split("\t") for x in query(sql).splitlines()]
        if index == 0:
            assert rows[0][:3] == ["ST001","PILE001","GUN001"]
        elif index == 1:
            assert rows[0][1] == "FLAT" and list(map(Decimal,rows[0][2:])) == [40,100]
        elif index == 2:
            assert rows[0][-1] == "CLOSED"
        elif index == 3:
            assert list(map(Decimal,rows[0][-2:])) == [10,10]
        elif index == 4:
            assert len(rows) == 2 and Decimal(rows[0][2]) == 90 and Decimal(rows[1][2]) == 0 and Decimal(rows[1][3]) == 20
        if index == 1:
            # Same unique order number. Applying a function to the indexed column prevents a key lookup.
            baseline = sql.replace("o.order_no='DEMO-ORDER-001'", "CONCAT(o.order_no,'')='DEMO-ORDER-001'")
            if query(baseline) != query(sql):
                raise AssertionError("优化前后结果不一致")
            (state / "plan-B-before.txt").write_text(query("EXPLAIN ANALYZE " + baseline), encoding="utf-8")
        plan = query("EXPLAIN ANALYZE " + sql)
        assert "actual time=" in plan, plan
        print("ABCDE"[index], rows, plan.split(" (actual time=")[-1].split(")")[0])
        (state / ("plan-" + "ABCDE"[index] + ".txt")).write_text(plan, encoding="utf-8")
    tests = (root / "database/seed/verify_unified.sql").read_text("utf-8-sig")
    checks = re.findall(r"SELECT '[^']+' AS check_name, COUNT\(\*\) AS violation_count\b.*?;", tests, flags=re.S)
    assert len(checks) == 14, len(checks)
    for sql in checks:
        result = query(sql)
        if result.split("\t")[-1] != "0": raise AssertionError(result)
    print("14 项数据一致性检查通过")
    # The client closes (and rolls back) the transaction if a statement raises an error.
    for label, statement in [
        ("枪功率不能超过桩额定功率","UPDATE charging_gun SET max_power_kw=9999 WHERE id=1"),
        ("已送审版本不能覆盖","UPDATE settlement_version SET payable_amount=payable_amount+1 WHERE id=1"),
    ]:
        result = subprocess.run(cli, input=("START TRANSACTION;"+statement+";ROLLBACK;").encode(),
                                env=env, stdout=subprocess.PIPE, stderr=subprocess.PIPE)
        if result.returncode == 0 or b"45000" not in result.stderr:
            raise AssertionError((label,result.stderr))
        print("PASS",label)


if __name__ == "__main__":
    verify()
