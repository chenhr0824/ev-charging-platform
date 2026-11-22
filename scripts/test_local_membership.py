"""Test self-service membership and enterprise enrollment on the private demo."""
from datetime import datetime, timedelta, timezone
from decimal import Decimal
from urllib.error import HTTPError
from uuid import uuid4
from test_local_chain import Session, check, demo_phone, state


def rejects(job, expected_status, message):
    try:
        job()
    except HTTPError as error:
        check(error.code == expected_status, message)
    except RuntimeError as error:
        check(error.args[1] == expected_status, message)
    else:
        raise AssertionError(message)


def main():
    if not (state / "schema-v1.ready").is_file():
        raise RuntimeError("请先启动独立演示库")
    key = uuid4().hex[:9]
    password = "Test-" + uuid4().hex
    owner = Session()
    username = "owner_" + key
    phone = demo_phone()
    uid = owner.post("/auth/register", {"username": username, "password": password, "phone": phone})
    duplicate_name = "duplicate_" + key
    rejects(lambda: Session().post("/auth/register", {
        "username": duplicate_name, "password": password, "phone": "+86" + phone
    }), 409, "手机号带 +86 或本地写法只允许注册一次")
    check(Session().post("/auth/register", {
        "username": duplicate_name, "password": password, "phone": demo_phone()
    }), "手机号冲突时整笔注册回滚，账号可重新注册")
    owner.post("/auth/login", {"username":username,"password":password})
    admin = Session("demo_staff_04")
    check(owner.get("/me/profile")["phoneMask"] == phone[:3] + "****" + phone[-4:], "注册后立即回显脱敏手机号")
    search = "/membership/member-search"
    matches = admin.post(search, {"phone": "+86" + phone})
    check(len(matches) == 1 and matches[0]["id"] == uid and "phone" not in matches[0],
          "平台按完整手机号精确找到发券对象，结果不返回明文")
    rejects(lambda: owner.post(search, {"phone": phone}), 403, "普通会员不能按手机号查找他人")

    welcome = next(a for a in admin.get("/coupon-activities?pageSize=100")["items"] if a["selfClaimOnly"])
    rejects(lambda: admin.post(f"/coupon-activities/{welcome['id']}/issues", {"userIds": [uid]}), 409,
            "通用发券入口不能绕过新人券资格")
    rejects(lambda: owner.post("/me/welcome-coupon", {}), 409, "未实名无法领取新人券")
    owner.post("/me/identity", {"legalName":"测试车主"})
    check(any(str(u["id"]) == str(uid) for u in admin.get("/membership/identity-reviews")), "实名申请进入人工核验队列")
    rejects(lambda: admin.post(f"/membership/identity-reviews/{uid}", {"reference": "COURSE-" + key}),
            400, "漏传实名审核决定不会误退回申请")
    admin.post("/membership/identity-reviews/" + str(uid), {"approved":True,"reference":"COURSE-"+key})
    rejects(lambda: owner.post("/me/welcome-coupon", {}), 409, "未绑车无法领取新人券")
    vehicle = {"plateNo":"T"+key.upper(), "model":"验收车辆", "batteryCapacityKwh":"60.00",
               "maxChargePowerKw":"80.00", "fastChargeSupported":True}
    binding = owner.post("/me/vehicle-bindings", vehicle)
    coupon = owner.post("/me/welcome-coupon", {})
    check(owner.post("/me/welcome-coupon", {}) == coupon and owner.get("/me/coupons")["total"] in ("1",1),
          "注册、实名、绑定车辆后领取新人券，重复领取只产生一张")
    owner.post(f"/me/vehicle-bindings/{binding['bindingId']}/unbind", {})
    check(owner.post("/me/welcome-coupon", {}) == coupon, "解绑后对已成功领取的请求仍返回原券")
    assert_targeted_coupon(admin, owner, uid, key)

    contact = demo_phone()
    fleetname = "fleet_" + key
    fleet_id = admin.post("/fleets", {"fleetName":"验收车队-"+key, "username":fleetname,
                                      "password":password, "creditLimit":"1000.00", "contactPhone": contact})
    company = Session()
    company.post("/auth/login", {"username":fleetname,"password":password})
    check([str(f["id"]) for f in company.get("/fleets")] == [str(fleet_id)], "企业账号只见自己的车队")
    fleetpath = "/fleets/"+str(fleet_id)
    check(company.get(fleetpath)["contactPhoneMask"] == contact[:3] + "****" + contact[-4:],
          "企业开户后回显脱敏联系电话")
    edited_contact = demo_phone()
    company.post(fleetpath + "/contact", {"phone": edited_contact}, method="PATCH")
    check(company.get(fleetpath)["contactPhoneMask"] == edited_contact[:3] + "****" + edited_contact[-4:],
          "企业可更新本车队联系电话")
    rejects(lambda: company.post("/fleets/1/contact", {"phone": contact}, method="PATCH"), 403,
            "企业不能更新其他车队联系电话")
    drivers = [dict(vehicle, username="driver"+str(i)+key,password=password,limit="100.00",
                    plateNo="D"+str(i)+key.upper(), phone=demo_phone() if i == 0 else None) for i in range(2)]
    ids = company.post(fleetpath+"/drivers", drivers)
    members = company.get(fleetpath + "/members")["items"]
    check(len(ids) == len(members) == 2
          and any(m["id"] == ids[0] and m["phoneMask"] and "*" in m["phoneMask"] for m in members)
          and any(m["id"] == ids[1] and m["phoneMask"] is None for m in members),
          "批量开卡保留旧格式并支持脱敏手机号")
    company.post(fleetpath + "/drivers/" + ids[0], {}, method="DELETE")
    check(int(company.get(fleetpath + "/members")["total"]) == 1, "移出司机保留原会员账号")
    rejects(lambda: company.post(fleetpath + "/drivers", [
        dict(drivers[0], username="rollback" + key, plateNo="R" + key, phone=demo_phone()), drivers[1]
    ]), 409, "批量开卡中途冲突")
    check(int(company.get(fleetpath + "/members")["total"]) == 1, "批量开卡中途冲突整批回滚")
    admin.post(fleetpath + "/drivers/" + str(uid), {"limit": "80.00"}, method="PUT")
    check(int(company.get(fleetpath + "/members")["total"]) == 2, "平台将已有会员调入车队")

    assert_fleet_bill(company)


def assert_targeted_coupon(admin, owner, uid, key):
    level_path = f"/membership/members/{uid}/level"
    rejects(lambda: owner.post(level_path, {"memberLevel": "GOLD"}, method="PATCH"), 403,
            "车主不能自行调整等级")
    now = datetime.now(timezone.utc)
    activity = admin.post("/coupon-activities", {
        "activityName": "等级验收-" + key, "faceValue": "1.00", "thresholdAmount": "1.00",
        "totalQuota": 1, "targetMemberLevel": "GOLD", "applicableStationId": "1",
        "validFrom": (now - timedelta(minutes=1)).isoformat(timespec="milliseconds"),
        "validTo": (now + timedelta(days=1)).isoformat(timespec="milliseconds"),
    })
    path = f"/coupon-activities/{activity['id']}"
    admin.post(path + "/status", {"status": "ACTIVE"})
    rejects(lambda: admin.post(path + "/issues", {"userIds": [uid]}), 409, "定向券拒绝不匹配的等级")
    admin.post(level_path, {"memberLevel": "GOLD"}, method="PATCH")
    check(owner.get("/me/profile")["memberLevel"] == "GOLD", "平台修改等级后会员资料即时更新")
    issue = admin.post(path + "/issues", {"userIds": [uid]})["items"][0]
    check(issue["userId"] == uid, "等级更新后可向该会员定向发券")


def assert_fleet_bill(company):
    route = "/fleets/1/bill?period=2026-11"
    rejects(lambda: company.get(route), 403, "企业不能查看其他车队账单")
    fleet = Session("demo_fleet_01")
    bill = fleet.get(route + "&pageSize=100")
    orders = bill["orders"]["items"]
    check(orders and int(bill["totals"]["orderCount"]) == len(orders), "账期返回车队充电明细及合计")
    for key in ("energyKwh", "payableAmount", "paidAmount", "refundedAmount"):
        check(Decimal(bill["totals"][key]) == sum(Decimal(order[key]) for order in orders),
              f"车队账单 {key} 与逐单金额相符")
    original = next(order for order in orders if order["orderNo"] == "DEMO-ORDER-001")
    check(Decimal(original["refundedAmount"]) == Decimal("20.00"), "成功退款归原订单车队账期")


if __name__ == "__main__":
    main()
