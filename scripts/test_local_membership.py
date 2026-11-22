"""Test self-service membership and enterprise enrollment on the private demo."""
from urllib.request import build_opener, HTTPCookieProcessor
from http.cookiejar import CookieJar
from uuid import uuid4
from test_local_chain import Session, check, state


def main():
    if not (state / "schema-v1.ready").is_file():
        raise RuntimeError("请先启动独立演示库")
    key = uuid4().hex[:9]
    password = "Test-" + uuid4().hex
    guest = Session.__new__(Session)
    guest.client = build_opener(HTTPCookieProcessor(CookieJar()))
    username = "owner_" + key
    uid = guest.post("/auth/register", {"username":username,"password":password})
    owner = guest
    owner.post("/auth/login", {"username":username,"password":password})
    admin = Session("demo_staff_04")
    owner.post("/me/identity", {"legalName":"测试车主"})
    check(any(str(u["id"]) == str(uid) for u in admin.get("/membership/identity-reviews")), "实名申请进入人工核验队列")
    admin.post("/membership/identity-reviews/" + str(uid), {"approved":True,"reference":"COURSE-"+key})
    vehicle = {"plateNo":"T"+key.upper(), "model":"验收车辆", "batteryCapacityKwh":"60.00",
               "maxChargePowerKw":"80.00", "fastChargeSupported":True}
    owner.post("/me/vehicle-bindings", vehicle)
    coupon = owner.post("/me/welcome-coupon", {})
    check(owner.post("/me/welcome-coupon", {}) == coupon and owner.get("/me/coupons")["total"] in ("1",1),
          "注册、实名、绑定车辆后领取新人券，重复领取只产生一张")
    fleetname = "fleet_" + key
    fleet_id = admin.post("/fleets", {"fleetName":"验收车队-"+key, "username":fleetname,
                                      "password":password, "creditLimit":"1000.00"})
    company = Session.__new__(Session)
    company.client = build_opener(HTTPCookieProcessor(CookieJar()))
    company.post("/auth/login", {"username":fleetname,"password":password})
    check([str(f["id"]) for f in company.get("/fleets")] == [str(fleet_id)], "企业账号只见自己的车队")
    drivers = [dict(vehicle, username="driver"+str(i)+key,password=password,limit="100.00",
                    plateNo="D"+str(i)+key.upper()) for i in range(2)]
    fleetpath = "/fleets/"+str(fleet_id)
    ids = company.post(fleetpath+"/drivers", drivers)
    check(len(ids)==2 and int(company.get(fleetpath+"/members")["total"])==2, "企业批量开卡、绑定车辆并设置司机额度")
    from urllib.request import Request
    from test_local_chain import BASE
    token = company.get("/auth/csrf")
    with company.client.open(Request(BASE+fleetpath+"/drivers/"+ids[0],method="DELETE",
                                    headers={token["headerName"]:token["token"]})) as response:
        check(response.status==200 and int(company.get(fleetpath+"/members")["total"])==1, "移出司机保留原会员账号")
    try:
        company.post(fleetpath+"/drivers",[dict(drivers[0],username="rollback"+key,plateNo="R"+key),drivers[1]])
    except RuntimeError as e:
        check(e.args[1]==409 and int(company.get(fleetpath+"/members")["total"])==1, "批量开卡中途冲突整批回滚")
    else:
        raise AssertionError("重复司机账号应导致冲突")
    import json
    token = admin.get("/auth/csrf")
    request = Request(BASE+fleetpath+"/drivers/"+str(uid), data=json.dumps({"limit":"80.00"}).encode(),
                      method="PUT", headers={"Content-Type":"application/json",token["headerName"]:token["token"]})
    with admin.client.open(request) as reply:
        check(reply.status == 200 and int(company.get(fleetpath+"/members")["total"]) == 2, "平台将已有会员调入车队")


if __name__ == "__main__":
    main()
