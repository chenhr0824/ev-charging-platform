-- Optional for an earlier unified coursework demo only, after the two 20261121 migrations.
-- Preserve independently configured coordinates, tariffs and campaigns.
START TRANSACTION;
UPDATE station SET longitude=116.3100+MOD(id-1,5)*0.0130,latitude=39.9800+FLOOR((id-1)/5)*0.0120
WHERE id BETWEEN 1 AND 20 AND station_code=CONCAT('ST',LPAD(id,3,'0'))
  AND address=CONCAT('虚构市示例路',id,'号') AND longitude=116.3 AND latitude=40.0;

INSERT INTO charging_rule(station_id,time_type,version_no,electricity_price,service_fee_price,
 service_fee_mode,free_minutes,minimum_amount,effective_from)
SELECT s.id,t.time_type,1,IF(t.time_type='PEAK',2.80,0.90),0.50,'BY_ENERGY',0,0,'2026-10-01'
FROM station s JOIN charging_time_period t ON t.station_id=s.id
WHERE s.id BETWEEN 1 AND 20 AND s.station_code=CONCAT('ST',LPAD(s.id,3,'0'))
  AND s.address=CONCAT('虚构市示例路',s.id,'号') AND t.time_type IN ('PEAK','VALLEY')
  AND NOT EXISTS(SELECT 1 FROM charging_rule r WHERE r.station_id=s.id AND r.time_type=t.time_type);

INSERT INTO coupon_activity(activity_name,campaign_key,face_value,threshold_amount,valid_from,valid_to,
 total_quota,issued_count,status,created_by)
SELECT '新车主首充券','WELCOME',5,10,'2020-01-01','2099-01-01',100000,0,'ACTIVE',id
FROM sys_account WHERE username='demo_staff_04'
 AND NOT EXISTS(SELECT 1 FROM coupon_activity WHERE campaign_key='WELCOME');

UPDATE maintenance_work_order w JOIN sys_account old_account ON old_account.id=w.assignee_account_id
JOIN sys_account ops ON ops.username='demo_staff_04'
SET w.assignee_account_id=ops.id
WHERE old_account.username='demo_staff_01' AND w.status='ASSIGNED'
 AND w.id BETWEEN 11 AND 20 AND w.work_order_no=CONCAT('DEMO-WORK-',LPAD(w.id,3,'0'));
COMMIT;
