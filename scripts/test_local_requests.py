"""Exercise owner, fleet and staff workflows through the demo API."""
from test_local_chain import Session, check, state

def main():
    if not (state / "schema-v1.ready").exists():
        raise RuntimeError("请先启动独立演示库")
    owner = Session("demo_owner_01")
    fleet = Session("demo_fleet_01")
    ops = Session("demo_staff_03")
    admin = Session("demo_staff_04")
    path = "/service-requests"
    report = owner.post(path, {"kind":"FAULT","orderId":1,"description":"充电枪屏幕无法点亮"})
    check(any(r["id"]==report for r in ops.get(path+"?staff=true")), "本运营商收到车主报障")
    ops.post(f"{path}/{report}/decision", {"status":"RESOLVED","reply":"屏幕连接线已更换"})
    check(any(r["id"]==report and r["reply"]=="屏幕连接线已更换" for r in owner.get(path)), "车主收到报障处理结果")
    review = {"kind":"REVIEW","orderId":1,"rating":4,"description":"设备已修复"}
    if not any(r["kind"]=="REVIEW" and int(r["orderId"])==1 for r in owner.get(path)):
        owner.post(path,review)
    try:
        owner.post(path,review)
    except RuntimeError as exc:
        check(exc.args[2]=="ALREADY_REVIEWED","同一完单不能重复评价")
    else:
        raise AssertionError("重复评价意外成功")
    for kind,decision in [("CORPORATE","APPROVED"),("PRICE","REJECTED")]:
        request = fleet.post(path, {"kind":kind,"description":"申请按车队协议办理"})
        check(all(r["id"]!=request for r in ops.get(path+"?staff=true")), "运维查看不到企业申请")
        admin.post(f"{path}/{request}/decision",{"status":decision,"reply":"验收审批意见"})
        check(any(r["id"]==request and r["status"]==decision for r in fleet.get(path)), kind+" 审批结果回到企业端")
    try:
        owner.post(path,dict(review,orderId=2))
    except RuntimeError as exc:
        check(exc.args[1]==404,"不能评价其他车主订单")
    else:
        raise AssertionError("越权评价成功")

if __name__=="__main__":
    main()
