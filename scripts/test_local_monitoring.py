"""Exercise a maintenance ticket and observe the configured recovery minutes in real time."""
from time import sleep
from test_local_chain import Session, check, state
from test_local_database import query


def main():
    if not (state / "schema-v1.ready").is_file():
        raise RuntimeError("请先启动演示库")
    ops = Session("demo_staff_03")
    pile = 1
    sample = {"pileId":pile,"gunId":pile,"outputVoltageV":400,"moduleTempC":35}
    ops.post("/monitor-readings",dict(sample,moduleTempC=85,faultCode="TEMP_HIGH_02"))
    alarm_id = query("SELECT id FROM device_alarm WHERE pile_id=1 AND gun_id=1 AND alarm_code='TEMP_HIGH_02' AND status='OPEN' ORDER BY id DESC LIMIT 1")
    check(bool(alarm_id),"故障采集触发活动告警")
    alarm = "/alarms/"+alarm_id
    ops.post(alarm+"/acknowledge",{"comment":"验收值班响应"})
    work = ops.post(alarm+"/work-orders",{"assigneeAccountId":43})
    path = "/work-orders/"+str(work["id"])
    for action,status in [("accept","ACCEPTED"),("arrive","ARRIVED"),("repair","REPAIRED"),("verify","VERIFIED")]:
        body = {"repairResult":"验收模拟更换温度探头","replacedParts":"测试探头"} if action=="repair" else {"comment":"验收记录"}
        check(ops.post(path+"/"+action,body)["status"]==status,"工单 "+status)
    try:
        ops.post(path+"/close",{"comment":"观察时间未满"})
    except RuntimeError as error:
        check(error.args[1]==409,"观察期内禁止提前关单")
    else:
        raise AssertionError("观察期内关单应失败")
    minutes = int(ops.get(alarm)["recoveryCheckMinutes"])
    for i in range(minutes):
        ops.post("/monitor-readings",sample)
        sleep(60)
    ops.post("/monitor-readings",sample)
    check(ops.post(path+"/close",{"comment":"观察期满，复核设备正常"})["status"]=="CLOSED"
          and ops.get(alarm)["status"]=="CLOSED","连续正常采集后关闭工单和告警")
    print("告警",alarm_id,"工单",work["id"],"正常观察",minutes,"分钟")


if __name__=="__main__":
    main()
