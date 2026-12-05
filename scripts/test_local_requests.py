"""Exercise owner, fleet and staff workflows through the demo API."""
from uuid import uuid4
from test_local_chain import Session, check, demo_phone, state

def main():
    if not (state / "schema-v1.ready").exists():
        raise RuntimeError("请先启动独立演示库")
    owner = Session("demo_owner_01")
    fleet = Session("demo_fleet_01")
    ops = Session("demo_staff_03")
    admin = Session("demo_staff_04")
    path = "/service-requests"
    test_direct_report(ops, admin, path)
    report = owner.post(path, {"kind":"FAULT","orderId":1,"description":"充电枪屏幕无法点亮"})
    check(any(str(r["id"])==str(report) for r in ops.get(path+"?staff=true")), "本运营商收到车主报障")
    ops.post(f"{path}/{report}/decision", {"status":"RESOLVED","reply":"屏幕连接线已更换"})
    check(any(str(r["id"])==str(report) and r["reply"]=="屏幕连接线已更换" for r in owner.get(path)), "车主收到报障处理结果")
    previous = {str(r["orderId"]) for r in owner.get(path) if r["kind"] == "REVIEW"}
    paid = owner.get("/orders?status=PAID&pageSize=100")["items"]
    order_id = next((o["id"] for o in paid if str(o["id"]) not in previous), None)
    if order_id is None:
        raise RuntimeError("请先运行 test_local_chain.py 创建本轮可评价订单")
    review = {"kind":"REVIEW","orderId":order_id,"rating":4,"description":"设备已修复"}
    review_id = owner.post(path, review)
    check(any(str(r["id"]) == str(review_id) and r["status"] == "PUBLISHED" and int(r["rating"]) == 4
              for r in owner.get(path)), "车主发布四星评价并读回")
    try:
        owner.post(path,review)
    except RuntimeError as exc:
        check(exc.args[2]=="ALREADY_REVIEWED","同一完单不能重复评价")
    else:
        raise AssertionError("重复评价意外成功")
    for kind,decision in [("CORPORATE","APPROVED"),("PRICE","REJECTED")]:
        request = fleet.post(path, {"kind":kind,"description":"申请按车队协议办理"})
        check(all(str(r["id"])!=str(request) for r in ops.get(path+"?staff=true")), "运维查看不到企业申请")
        admin.post(f"{path}/{request}/decision",{"status":decision,"reply":"验收审批意见"})
        check(any(str(r["id"])==str(request) and r["status"]==decision for r in fleet.get(path)), kind+" 审批结果回到企业端")
    try:
        owner.post(path,dict(review,orderId=2))
    except RuntimeError as exc:
        check(exc.args[1]==404,"不能评价其他车主订单")
    else:
        raise AssertionError("越权评价成功")


def test_direct_report(ops, admin, path):
    owner = Session()
    credentials = {"username": "report_" + uuid4().hex[:12], "password": uuid4().hex}
    owner.post("/auth/register", {**credentials, "phone": demo_phone()})
    owner.post("/auth/login", credentials)
    check(not owner.get("/orders")["items"], "报障测试使用无订单的新车主")
    stations = owner.get("/stations?pageSize=100")["items"]
    def select_gun(in_scope):
        for station in stations:
            if (station["operatorId"] == "1") != in_scope:
                continue
            guns = owner.get(f"/stations/{station['id']}/guns")["items"]
            if guns:
                return guns[0]
        raise AssertionError("缺少用于验证运营商范围的公开充电枪")

    def report(gun):
        return owner.post(path, {"kind": "FAULT", "gunId": gun["id"], "description": "无法开始充电"})

    gun = select_gun(in_scope=True)
    local_request = report(gun)
    other_request = report(select_gun(in_scope=False))
    local_rows = ops.get(path + "?staff=true")
    check(any(r["id"] == local_request and r["gunId"] == gun["id"] and r["orderId"] is None for r in local_rows),
          "本运营商收到无订单的充电枪报障")
    check(not any(r["id"] == other_request for r in local_rows), "运维看不到其他运营商的直接报障")
    try:
        ops.post(f"{path}/{other_request}/decision", {"status": "RESOLVED", "reply": "范围检查"})
    except RuntimeError as error:
        check(error.args[1] == 409, "运维不能处理其他运营商的直接报障")
    else:
        raise AssertionError("跨运营商报障意外处理成功")
    ops.post(f"{path}/{local_request}/decision", {"status": "RESOLVED", "reply": "已重启设备"})
    admin.post(f"{path}/{other_request}/decision", {"status": "RESOLVED", "reply": "运营商已核查"})
    check(all(r["status"] == "RESOLVED" and r["reply"] for r in owner.get(path)), "直接报障有可查询的处理结果")


if __name__=="__main__":
    main()
