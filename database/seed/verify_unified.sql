-- 在 unified.sql 成功导入后执行；各项 violation_count 应为 0。
USE ev_charging;
SET SESSION time_zone = '+00:00';
SELECT * FROM (
SELECT 'service_request' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM service_request
UNION ALL
SELECT 'sys_account' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `sys_account`
UNION ALL
SELECT 'sys_role' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `sys_role`
UNION ALL
SELECT 'sys_permission' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `sys_permission`
UNION ALL
SELECT 'sys_user_role' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `sys_user_role`
UNION ALL
SELECT 'sys_role_permission' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `sys_role_permission`
UNION ALL
SELECT 'fleet' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `fleet`
UNION ALL
SELECT 'member_user' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `member_user`
UNION ALL
SELECT 'member_vehicle' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `member_vehicle`
UNION ALL
SELECT 'vehicle_binding' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `vehicle_binding`
UNION ALL
SELECT 'member_account' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `member_account`
UNION ALL
SELECT 'operator' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `operator`
UNION ALL
SELECT 'station' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `station`
UNION ALL
SELECT 'charging_pile' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `charging_pile`
UNION ALL
SELECT 'charging_gun' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `charging_gun`
UNION ALL
SELECT 'pile_status_history' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `pile_status_history`
UNION ALL
SELECT 'gun_status_history' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `gun_status_history`
UNION ALL
SELECT 'pile_acceptance' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `pile_acceptance`
UNION ALL
SELECT 'asset_change_request' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `asset_change_request`
UNION ALL
SELECT 'charging_time_period' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `charging_time_period`
UNION ALL
SELECT 'charging_rule' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `charging_rule`
UNION ALL
SELECT 'charging_order' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `charging_order`
UNION ALL
SELECT 'order_billing_detail' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `order_billing_detail`
UNION ALL
SELECT 'payment_record' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `payment_record`
UNION ALL
SELECT 'payment_refund' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `payment_refund`
UNION ALL
SELECT 'account_transaction' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `account_transaction`
UNION ALL
SELECT 'coupon_activity' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `coupon_activity`
UNION ALL
SELECT 'coupon_issue' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `coupon_issue`
UNION ALL
SELECT 'coupon_redemption' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `coupon_redemption`
UNION ALL
SELECT 'alarm_rule' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `alarm_rule`
UNION ALL
SELECT 'monitor_reading' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `monitor_reading`
UNION ALL
SELECT 'device_alarm' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `device_alarm`
UNION ALL
SELECT 'alarm_event' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `alarm_event`
UNION ALL
SELECT 'maintenance_work_order' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `maintenance_work_order`
UNION ALL
SELECT 'work_order_event' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `work_order_event`
UNION ALL
SELECT 'settlement' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `settlement`
UNION ALL
SELECT 'settlement_line' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `settlement_line`
UNION ALL
SELECT 'reconciliation_difference' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `reconciliation_difference`
UNION ALL
SELECT 'settlement_adjustment' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `settlement_adjustment`
UNION ALL
SELECT 'settlement_version' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `settlement_version`
UNION ALL
SELECT 'settlement_confirmation' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `settlement_confirmation`
UNION ALL
SELECT 'settlement_invoice' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `settlement_invoice`
UNION ALL
SELECT 'customer_invoice_record' AS table_name, COUNT(*) AS row_count, 20 AS minimum_rows FROM `customer_invoice_record`
UNION ALL
SELECT 'settlement_action_log', COUNT(*), 20 FROM settlement_action_log
UNION ALL
SELECT 'settlement_line_source', COUNT(*), 20 FROM settlement_line_source
UNION ALL
SELECT 'asset_event_receipt', COUNT(*), 20 FROM asset_event_receipt
UNION ALL
SELECT 'asset_change_applied_snapshot', COUNT(*), 20 FROM asset_change_applied_snapshot
) AS seed_counts ORDER BY table_name;

SELECT '订单计费明细电量或金额不符' AS check_name, COUNT(*) AS violation_count FROM (SELECT o.id FROM charging_order o JOIN (SELECT order_id,SUM(energy_kwh) energy,SUM(total_amount) total FROM order_billing_detail GROUP BY order_id) d ON d.order_id=o.id WHERE o.energy_kwh<>d.energy OR o.total_amount<>d.total) AS violations;

SELECT '订单与优惠券金额不符' AS check_name, COUNT(*) AS violation_count FROM (SELECT o.id FROM charging_order o JOIN coupon_redemption c ON c.order_id=o.id WHERE o.discount_amount<>c.redeemed_amount) AS violations;

SELECT '已支付订单收款不足或超收' AS check_name, COUNT(*) AS violation_count FROM (SELECT o.id FROM charging_order o JOIN (SELECT order_id,SUM(amount) amount FROM payment_record GROUP BY order_id) p ON p.order_id=o.id WHERE o.payable_amount<>p.amount) AS violations;

SELECT '余额与流水不符' AS check_name, COUNT(*) AS violation_count FROM (SELECT a.id FROM member_account a JOIN (SELECT account_id,SUM(amount) amount FROM account_transaction GROUP BY account_id) t ON a.id=t.account_id WHERE a.balance<>t.amount) AS violations;

SELECT '退款超原支付' AS check_name, COUNT(*) AS violation_count FROM (SELECT p.id FROM payment_record p JOIN (SELECT payment_id,SUM(amount) amount FROM payment_refund WHERE status='SUCCEEDED' GROUP BY payment_id) r ON r.payment_id=p.id WHERE r.amount>p.amount) AS violations;

SELECT '订单车辆绑定错误' AS check_name, COUNT(*) AS violation_count FROM (SELECT o.id FROM charging_order o LEFT JOIN vehicle_binding b ON b.vehicle_id=o.vehicle_id AND b.user_id=o.user_id AND b.bound_at<=o.start_time AND (b.unbound_at IS NULL OR b.unbound_at>o.start_time) WHERE b.id IS NULL) AS violations;

SELECT '月结收退款或电量归月错误' AS check_name, COUNT(*) AS violation_count FROM (SELECT l.id FROM settlement_line l JOIN settlement s ON s.id=l.settlement_id JOIN charging_order o ON o.id=l.order_id WHERE l.paid_amount<>(SELECT COALESCE(SUM(p.amount),0) FROM payment_record p WHERE p.order_id=o.id AND p.paid_at>=DATE_SUB(CAST(s.period_start AS DATETIME),INTERVAL 8 HOUR) AND p.paid_at<DATE_SUB(CAST(DATE_ADD(s.period_start,INTERVAL 1 MONTH) AS DATETIME),INTERVAL 8 HOUR)) OR l.refund_amount<>(SELECT COALESCE(SUM(r.amount),0) FROM payment_refund r WHERE r.order_id=o.id AND r.status='SUCCEEDED' AND r.completed_at>=DATE_SUB(CAST(s.period_start AS DATETIME),INTERVAL 8 HOUR) AND r.completed_at<DATE_SUB(CAST(DATE_ADD(s.period_start,INTERVAL 1 MONTH) AS DATETIME),INTERVAL 8 HOUR)) OR l.energy_kwh<>IF(o.end_time>=DATE_SUB(CAST(s.period_start AS DATETIME),INTERVAL 8 HOUR) AND o.end_time<DATE_SUB(CAST(DATE_ADD(s.period_start,INTERVAL 1 MONTH) AS DATETIME),INTERVAL 8 HOUR),o.energy_kwh,0)) AS violations;

SELECT '已确认结算缺少同版双签' AS check_name, COUNT(*) AS violation_count FROM (SELECT s.id FROM settlement s LEFT JOIN settlement_confirmation c ON c.settlement_id=s.id AND c.version_no=s.version_no AND c.decision='APPROVE' WHERE s.status='CONFIRMED' GROUP BY s.id HAVING COUNT(DISTINCT c.party)<>2) AS violations;

SELECT '运营商开票超额或版本未确认' AS check_name, COUNT(*) AS violation_count FROM (SELECT v.id FROM settlement_version v JOIN settlement s ON s.id=v.settlement_id JOIN settlement_invoice i ON i.settlement_id=v.settlement_id AND i.version_no=v.version_no GROUP BY v.id,v.payable_amount,s.status HAVING SUM(IF(i.kind='BLUE',i.amount,-i.amount))>GREATEST(v.payable_amount,0) OR s.status<>'CONFIRMED') AS violations;

SELECT '红票原票类型或累计金额错误' AS check_name, COUNT(*) AS violation_count FROM (SELECT b.id FROM settlement_invoice b JOIN settlement_invoice r ON r.original_id=b.id GROUP BY b.id,b.kind,b.amount HAVING b.kind<>'BLUE' OR SUM(r.amount)>b.amount) AS violations;

SELECT '车主发票归属或开票净额错误' AS check_name, COUNT(*) AS violation_count FROM (SELECT o.id FROM charging_order o JOIN customer_invoice_record i ON i.order_id=o.id AND i.status='ISSUED' GROUP BY o.id,o.user_id HAVING SUM(IF(i.kind='BLUE',i.amount,-i.amount))>(SELECT COALESCE(SUM(p.amount),0) FROM payment_record p WHERE p.order_id=o.id)-(SELECT COALESCE(SUM(r.amount),0) FROM payment_refund r WHERE r.order_id=o.id AND r.status='SUCCEEDED') OR MIN(i.member_user_id)<>o.user_id OR MAX(i.member_user_id)<>o.user_id) AS violations;

SELECT '告警设备归属错误' AS check_name, COUNT(*) AS violation_count FROM (SELECT a.id FROM device_alarm a JOIN charging_pile p ON p.id=a.pile_id JOIN charging_gun g ON g.id=a.gun_id WHERE p.station_id<>a.station_id_snapshot OR g.pile_id<>p.id) AS violations;

SELECT '结算历史归属错误' AS check_name, COUNT(*) AS violation_count FROM (SELECT l.id FROM settlement_line l JOIN settlement s ON s.id=l.settlement_id JOIN charging_order o ON o.id=l.order_id WHERE s.operator_id<>o.operator_id_snapshot OR s.station_id<>o.station_id_snapshot) AS violations;

SELECT '快照金额与送审内容不符' AS check_name, COUNT(*) AS violation_count
FROM settlement_version v
WHERE v.payable_amount <>
 COALESCE((SELECT SUM(j.electric_share+j.service_share-j.platform_fee)
 FROM JSON_TABLE(v.snapshot, '$.lines[*]' COLUMNS (
 electric_share DECIMAL(14,2) PATH '$.electric_share',
 service_share DECIMAL(14,2) PATH '$.service_share',
 platform_fee DECIMAL(14,2) PATH '$.platform_fee')) j),0)
 +COALESCE((SELECT SUM(j.amount_delta)
 FROM JSON_TABLE(v.snapshot, '$.adjustments[*]' COLUMNS (
 amount_delta DECIMAL(14,2) PATH '$.amount_delta')) j),0);

-- 可手算的整体金额（先分别汇总，避免一对多关联重复计数）。
SELECT SUM(energy_kwh) AS energy_kwh, SUM(total_amount) AS gross_amount,
       SUM(discount_amount) AS discount_amount, SUM(payable_amount) AS payable_amount
FROM charging_order;
SELECT SUM(amount) AS paid_amount FROM payment_record;
SELECT SUM(amount) AS refunded_amount FROM payment_refund WHERE status='SUCCEEDED';
SELECT s.period_start, SUM(l.energy_kwh) AS energy_kwh,
       SUM(l.paid_amount) AS paid_amount, SUM(l.refund_amount) AS refund_amount,
       SUM(l.electric_share+l.service_share-l.platform_fee) AS base_settlement_amount
FROM settlement s JOIN settlement_line l ON l.settlement_id=s.id
GROUP BY s.period_start ORDER BY s.period_start;
