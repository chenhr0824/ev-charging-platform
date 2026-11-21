-- A. 1 号场站的有效设备档案。结果应包含 PILE001 / GUN001。
SELECT s.station_code, p.pile_code, g.gun_code, g.max_power_kw
FROM station s JOIN charging_pile p ON p.station_id=s.id JOIN charging_gun g ON g.pile_id=p.id
WHERE s.station_code='ST001' AND g.gun_code='GUN001' AND p.enabled=1 AND g.enabled=1;

-- B. 种子订单的核价快照，应为平段 40 kWh、100 元。
SELECT o.order_no, r.time_type, SUM(d.energy_kwh) energy, SUM(d.total_amount) gross
FROM charging_order o JOIN order_billing_detail d ON d.order_id=o.id JOIN charging_rule r ON r.id=d.rule_id
WHERE o.order_no='DEMO-ORDER-001' GROUP BY o.order_no,r.time_type;

-- C. 关联告警、工单、桩及场站。样例 1 应已关单。
SELECT s.station_code,a.alarm_code,w.work_order_no,w.status
FROM maintenance_work_order w JOIN device_alarm a ON a.id=w.alarm_id
JOIN charging_pile p ON p.id=a.pile_id JOIN station s ON s.id=p.station_id
WHERE w.work_order_no='DEMO-WORK-001';

-- D. 核销与账单的抵扣额应均为 10 元。
SELECT o.order_no,i.coupon_code,r.redeemed_amount,o.discount_amount
FROM coupon_redemption r JOIN coupon_issue i ON i.id=r.issue_id JOIN charging_order o ON o.id=r.order_id
WHERE o.order_no='DEMO-ORDER-001';

-- E. 对照种子订单跨月的结算明细，11 月收 90 元，12 月只计退款。
SELECT s.period_start,o.order_no,l.paid_amount,l.refund_amount
FROM settlement s JOIN settlement_line l ON l.settlement_id=s.id JOIN charging_order o ON o.id=l.order_id
WHERE o.order_no='DEMO-ORDER-001' ORDER BY s.period_start;
