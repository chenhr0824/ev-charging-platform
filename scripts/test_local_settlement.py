"""Post synthetic closed-period facts to the private demo, then test the monthly workflow via HTTP."""
from datetime import date
from decimal import Decimal
from uuid import uuid4

from test_local_chain import Session, check, state
from test_local_database import query


def main():
    if not (state / "schema-v1.ready").is_file():
        raise RuntimeError("请先启动独立演示库")
    platform = Session("demo_staff_04")
    operator = Session("demo_staff_02")
    key = uuid4().hex[:14]
    # October is closed and the unified fixture already has a valid vehicle binding and tariff.
    period = "2026-10"
    month = date(2026,10,1)
    existing = query("SELECT id FROM settlement WHERE station_id=1 AND operator_id=1 AND period_start='2026-10-01'")
    if existing:
        path = "/settlements/" + existing
        check(platform.get(path)["status"]=="CONFIRMED" and int(platform.get(path+"/invoices")["total"])==2
              and int(platform.get(path+"/confirmations")["total"])==2, "复核既有十月验收账期的双签和红蓝票")
        changes = platform.get(path+"/adjustments")["items"]
        if not any(r["status"]=="APPLIED" and Decimal(str(r["amountDelta"]))==-2 for r in changes):
            raise RuntimeError("此库已完成旧版无差异账期。请用新的 EV_LOCAL_HOME 验收有差异账期。")
        print("要从零演练，请在新的空演示目录运行一键启动。")
        return
    start = period + "-12 01:00:00"
    end = period + "-12 02:00:00"
    # Set up an already closed billing month without changing the clock or editing historical orders.
    order = query(f"""
        START TRANSACTION;
        INSERT INTO charging_order(order_no,user_id,vehicle_id,gun_id,station_id_snapshot,operator_id_snapshot,
            quota_period_start,start_time,end_time,energy_kwh,status,total_amount,discount_amount,payable_amount)
        SELECT 'ACC-{key}',user_id,vehicle_id,gun_id,station_id_snapshot,operator_id_snapshot,
            '{month}','{start}','{end}',40,'PAID',100,0,100 FROM charging_order WHERE order_no='DEMO-ORDER-001';
        SET @oid=LAST_INSERT_ID();
        INSERT INTO order_billing_detail(order_id,segment_no,time_type,segment_start_at,segment_end_at,rule_id,
            energy_kwh,electricity_price_snapshot,service_fee_mode_snapshot,service_fee_price_snapshot,
            electricity_amount,service_fee_amount,total_amount)
        SELECT @oid,segment_no,time_type,'{start}','{end}',rule_id,energy_kwh,electricity_price_snapshot,
            service_fee_mode_snapshot,service_fee_price_snapshot,electricity_amount,service_fee_amount,total_amount
        FROM order_billing_detail WHERE order_id=(SELECT id FROM charging_order WHERE order_no='DEMO-ORDER-001');
        INSERT INTO payment_record(payment_no,order_id,payment_channel,transaction_no,amount,paid_at)
        VALUES ('ACC-P-{key}',@oid,'BANK_TRANSFER','ACC-T-{key}',100,'{end}');
        COMMIT;
        SELECT @oid;
    """)
    create = {"operatorId":1,"stationId":1,"period":period}
    header = platform.post("/settlements",create)
    path = "/settlements/" + str(header["id"])
    try:
        platform.post("/settlements",create)
    except RuntimeError as error:
        check(error.args[2]=="SETTLEMENT_EXISTS","同一运营商、场站和账期禁止重复出单")
    else:
        raise AssertionError("重复生成未被拦截")
    platform.post(path+"/reconcile",{})
    lines = platform.get(path+"/lines")["items"]
    check(any(str(row["orderId"])==order for row in lines),"月结明细可回溯至本次历史订单")
    difference = platform.post(path+"/differences", {"lineId":lines[0]["id"],"differenceType":"PRICE",
                              "amountDelta":"-2.00","finding":"验收账单价格差异"})
    diff_path = "/settlement-differences/"+str(difference["id"])
    proposal = platform.post(diff_path+"/adjustments", {"amountDelta":"-2.00","reason":"核对后减少两元"})
    platform.post(diff_path, {"status":"RESOLVED","resolution":"双方待签署调减两元"},method="PATCH")
    check(proposal["status"]=="PROPOSED","登记差异与调整提议")
    submitted = platform.post(path+"/submit", {"expectedVersionNo":header["versionNo"]})
    version = submitted["versionNo"]
    amount = Decimal(str(submitted["payableAmount"]))
    check(amount==88,"收款 100 元，服务费 10 元，调减 2 元，送审金额 88 元")
    decision = {"party":"PLATFORM","decision":"APPROVE","versionNo":version}
    for wrong_actor, party in ((operator, "PLATFORM"), (platform, "OPERATOR")):
        try:
            wrong_actor.post(path+"/confirmations", dict(decision, party=party))
        except RuntimeError as exc:
            check(exc.args[1] == 403, "禁止代表另一方签署 " + party)
        else:
            raise AssertionError("跨方签署成功")
    check(platform.post(path+"/confirmations",decision)["status"]=="PENDING_CONFIRMATION","平台单签仍待确认")
    decision["party"]="OPERATOR"
    check(operator.post(path+"/confirmations",decision)["status"]=="CONFIRMED","运营商独立签署后完成双签")
    check(platform.get(path+"/adjustments")["items"][0]["status"]=="APPLIED","双签后调整生效")
    blue = {"versionNo":version,"invoiceNo":"SET-B-"+key,"title":"验收企业","amount":"88.00"}
    invoice = platform.post(path+"/invoices",blue)
    try:
        platform.post(path+"/invoices",dict(blue, invoiceNo="SET-X-"+key, amount="0.01"))
    except RuntimeError as error:
        check(error.args[2]=="INVOICE_LIMIT_EXCEEDED","超额开票被拒绝")
    else:
        raise AssertionError("超额开票未被拦截")
    red = platform.post("/settlement-invoices/"+str(invoice["id"])+"/red-invoices",
                        {"invoiceNo":"SET-R-"+key,"amount":"1.00","reason":"验收红冲"})
    check(str(red["originalId"])==str(invoice["id"]) and int(platform.get(path+"/invoices")["total"])==2,
          "红票指向原蓝票，两条记录均保留")
    print(f"账期 {period} 订单 {order} 结算单 {header['id']} 蓝票 {invoice['id']} 红票 {red['id']}")


if __name__ == "__main__":
    main()
