"""Exercise last-meter billing and manual review through the running local API."""
from datetime import datetime, timezone
from decimal import Decimal
from uuid import uuid4

from test_local_chain import Session, check


def main():
    owner = Session("demo_owner_01")
    finance = Session("demo_staff_01")
    ops = Session("demo_staff_03")
    ops.post("/piles/1/heartbeats", {})
    gun = next(g for g in owner.get("/stations/1/guns?pageSize=100")["items"] if g["available"])
    vehicle = owner.get("/me/vehicles")["items"][0]
    order = owner.post("/orders", {"gunId": gun["id"], "vehicleId": vehicle["id"]})
    path = "/orders/" + str(order["id"])
    reading = {"energyKwh": "1.200", "collectedAt": datetime.now(timezone.utc).isoformat(timespec="milliseconds")}
    try:
        owner.post(path + "/meter", reading)
    except RuntimeError as exc:
        check(exc.args[1] == 403, "车主不能写入计费电量")
    else:
        raise AssertionError("车主写入可信电量")
    finance.post(path + "/meter", reading)
    check(Decimal(owner.get(path)["energyKwh"]) == Decimal("1.200"), "车主可查询当前累计电量")
    finance.post(path + "/meter", reading)
    try:
        finance.post(path + "/meter", dict(reading, energyKwh="0.900"))
    except RuntimeError as exc:
        check(exc.args[1] == 409, "拒绝回退的累计读数")
    else:
        raise AssertionError("电量倒退")
    stopped = finance.post(path + "/disconnect", {})
    check(stopped["status"] == "REVIEWING" and Decimal(stopped["energyKwh"]) == Decimal("1.200"),
          "异常断连按持久化末次电量送审")
    quoted = Decimal(stopped["totalAmount"])
    check(quoted > Decimal("0.01"), "断连时生成分段核价")
    approved = finance.post(path + "/review", {"decision": "APPROVE", "comment": "核对末次读数与分段费用"})
    check(approved["status"] == "PENDING_PAYMENT" and Decimal(approved["payableAmount"]) == quoted,
          "人工核对通过后生成可支付账单")
    for amount, expected in [(Decimal("0.01"), "PENDING_PAYMENT"), (quoted - Decimal("0.01"), "PAID")]:
        owner.post(path + "/payments", {"paymentNo": uuid4().hex, "channel": "BALANCE", "amount": str(amount)})
        check(owner.get(path)["status"] == expected, "分次支付后订单状态 " + expected)
    print(f"断连订单 {order['id']}，末次 1.200 kWh，复核并分次收款 {quoted} 元")


if __name__ == "__main__":
    main()
