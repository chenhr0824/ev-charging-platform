"""Exercise the isolated demo through Vite, using real sessions and wallet transactions."""
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timedelta, timezone
from decimal import Decimal
from http.cookiejar import CookieJar
import json
import os
import shutil
from pathlib import Path
import time
from urllib.error import HTTPError
from urllib.request import build_opener, HTTPCookieProcessor, Request
from uuid import uuid4

state = Path(os.environ.get("EV_LOCAL_HOME", Path(os.environ["LOCALAPPDATA"]) / "EVChargingCourse"))

ports_file = state / "local-ports.json"
ports = json.loads(ports_file.read_text()) if ports_file.is_file() else {}
BASE = "http://127.0.0.1:" + str(int(os.getenv("EV_LOCAL_WEB_PORT", ports.get("web", 5173)))) + "/api"


class Session:
    def __init__(self, name=None):
        self.client = build_opener(HTTPCookieProcessor(CookieJar()))
        if name:
            self.post("/auth/login", {"username": name, "password": "Demo123!"})

    def get(self, path):
        with self.client.open(BASE + path, timeout=15) as response:
            return json.load(response)["data"]

    def post(self, path, body, method="POST"):
        token = self.get("/auth/csrf")
        req = Request(BASE + path, json.dumps(body).encode(), method=method,
                      headers={"Content-Type": "application/json", token["headerName"]: token["token"]})
        try:
            with self.client.open(req, timeout=20) as response:
                return json.load(response)["data"]
        except HTTPError as exc:
            error = json.load(exc)
            raise RuntimeError(path, exc.code, error.get("code"), error.get("message")) from exc


def check(condition, message):
    if not condition:
        raise AssertionError(message)
    print("PASS", message, flush=True)


def demo_phone():
    return "199" + str(uuid4().int % 100_000_000).zfill(8)


def main():
    if not (state / "schema-v1.ready").is_file():
        raise RuntimeError("请先启动 start-local.cmd 使用独立演示库。")
    owner = Session("demo_owner_01")
    other_session = Session("demo_owner_01")
    admin = Session("demo_staff_04")
    finance = Session("demo_staff_02")
    uid = owner.get("/me")["memberUserId"]
    stations = owner.get("/stations?pageSize=100")["items"]
    check(len({(s["longitude"], s["latitude"]) for s in stations}) >= 20, "20 个独立站点坐标")
    station = next(s for s in stations if s["stationCode"] == "ST001")
    guns = owner.get("/stations/" + station["id"] + "/guns?pageSize=100")["items"]
    gun = next(g for g in guns if g["available"])
    vehicle = owner.get("/me/vehicles")["items"][0]
    key = uuid4().hex[:14]
    now = datetime.now(timezone.utc)
    activity = admin.post("/coupon-activities", {"activityName": "验收-" + key, "faceValue": "0.01",
        "thresholdAmount": "0.00", "totalQuota": 1, "targetUserId": uid, "applicableStationId": station["id"],
        "validFrom": (now - timedelta(minutes=1)).isoformat(timespec="milliseconds"),
        "validTo": (now + timedelta(days=1)).isoformat(timespec="milliseconds")})
    path = "/coupon-activities/" + str(activity["id"])
    admin.post(path + "/status", {"status": "ACTIVE"})
    issued = admin.post(path + "/issues", {"userIds": [uid]})["items"][0]
    before = Decimal(owner.get("/me/wallet")["balance"])
    def attempt(session):
        try:
            return session.post("/orders", {"gunId":gun["id"], "vehicleId":vehicle["id"]})
        except RuntimeError as exc:
            if len(exc.args) >= 2 and exc.args[1] == 409:
                return None
            raise
    with ThreadPoolExecutor(2) as pool:
        results = list(pool.map(attempt, (owner, other_session)))
    check(sum(item is not None for item in results) == 1, "两次并发开充只产生一笔订单")
    order = next(item for item in results if item)
    order_path = "/orders/" + str(order["id"])
    check(owner.get("/guns/" + gun["id"])["status"] == "OCCUPIED", "订单进行中，枪为占用")
    # Exercise a newly registered second driver without a sixth preset login.
    second_owner = Session()
    credentials = {"username": "qa_" + key, "password": uuid4().hex}
    member_id = second_owner.post("/auth/register", {**credentials, "phone": demo_phone()})
    second_owner.post("/auth/login", credentials)
    second_owner.post("/me/identity", {"legalName":"验收车主"})
    admin.post("/membership/identity-reviews/" + str(member_id), {"approved":True,"reference":"QA-"+key})
    second_owner.post("/me/vehicle-bindings", {"plateNo":"QA"+key[:8].upper(), "model":"双枪验收车辆",
        "batteryCapacityKwh":"60.00","maxChargePowerKw":"80.00","fastChargeSupported":True})
    second_owner.post("/me/wallet/recharges", {"idempotencyKey":"QA-"+key,"amount":"100.00"})
    free_guns = second_owner.get("/stations/" + station["id"] + "/guns?available=true")["items"]
    other_gun = next(g for g in free_guns if g["pileId"] == gun["pileId"] and g["id"] != gun["id"])
    second_vehicle = second_owner.get("/me/vehicles")["items"][0]
    parallel_order = second_owner.post("/orders", {"gunId": other_gun["id"], "vehicleId": second_vehicle["id"]})
    check(parallel_order["id"] != order["id"] and owner.get(order_path)["status"] == "CHARGING"
          and parallel_order["status"] == "CHARGING", "同一台桩的两把枪可同时为两辆车充电")
    second_owner.post("/orders/" + parallel_order["id"] + "/cancel", {"reason": "双枪验收，无上报电量"})
    check(owner.get("/guns/" + other_gun["id"])["available"] and owner.get(order_path)["status"] == "CHARGING",
          "释放第二把枪，第一把枪继续充电")
    time.sleep(8)
    stopped = owner.post(order_path + "/stop", {"couponIssueId": issued["id"]})
    check(stopped["status"] == "PENDING_PAYMENT" and Decimal(stopped["discountAmount"]) == Decimal(".01"),
          "停充后分段核价并核销指定优惠券")
    check(owner.get("/guns/" + gun["id"])["status"] == "IDLE", "结束订单后释放充电枪")
    due = Decimal(stopped["payableAmount"])
    pay = {"paymentNo":"P-" + key, "channel":"BALANCE", "amount":str(due)}
    receipt = owner.post(order_path + "/payments", pay)
    retry = owner.post(order_path + "/payments", pay)
    check(retry["id"] == receipt["id"] and owner.get(order_path)["status"] == "PAID", "支付重试返回同一笔成功流水")
    check(Decimal(owner.get("/me/wallet")["balance"]) == before - due, "钱包实扣与订单金额相等")
    refund = {"idempotencyKey":"R-" + key, "amount":"0.01", "reason":"课设验收部分退款"}
    route = "/payments/" + str(receipt["id"]) + "/refunds"
    credit = finance.post(route, refund)
    check(finance.post(route, refund)["id"] == credit["id"] and
          Decimal(owner.get("/me/wallet")["balance"]) == before - due + Decimal(".01"), "退款重试只回补一次余额")
    net = due - Decimal(".01")
    application = owner.post("/me/invoice-applications", {"applicationNo":"A-" + key, "orderId":order["id"],
        "title":"课设测试车主", "deliveryEmail":"owner@example.invalid", "amount":str(net)})
    invoice_path = "/invoice-applications/" + str(application["id"])
    check(finance.post(invoice_path + "/process", {})["status"] == "PROCESSING", "财务受理本单净额发票申请")
    sample = Path(__file__).resolve().parents[1] / "backend/src/test/resources/fixtures/demo-invoice.pdf"
    folder = Path(os.getenv("EV_INVOICE_FILE_DIR", state / "invoices"))
    file_name = "accept-" + key + ".pdf"
    shutil.copyfile(sample, folder / file_name)
    invoice = finance.post(invoice_path + "/issue", {"invoiceNo":"BLUE-" + key, "fileReference":file_name})
    check(invoice["status"] == "ISSUED", "财务开具验收电子样票")
    link = owner.get("/me/invoice-applications/" + str(invoice["id"]) + "/file")
    with owner.client.open(BASE.removesuffix("/api") + link["downloadUrl"], timeout=15) as response:
        check(response.read() == sample.read_bytes(), "本人下载的 PDF 与开票附件逐字节相同")
    print(json.dumps({"order":order["id"], "station":station["id"], "coupon":issued["id"],
          "gross":stopped["totalAmount"], "paid":str(due), "refund":"0.01", "walletBefore":str(before),
          "walletAfter":owner.get("/me/wallet")["balance"], "invoiceApplication":application["id"]}, ensure_ascii=False))

if __name__ == "__main__":
    main()
