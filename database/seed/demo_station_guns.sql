-- Only expand the teaching pile at station ST001.
SET SESSION time_zone='+00:00';
START TRANSACTION;
SET @demo_pile=NULL, @demo_power=NULL, @demo_type=NULL, @demo_standard=NULL;
SELECT p.id, LEAST(p.rated_power_kw,g.max_power_kw), g.gun_type, g.interface_standard
INTO @demo_pile, @demo_power, @demo_type, @demo_standard
FROM charging_pile p JOIN station s ON s.id=p.station_id
JOIN charging_gun g ON g.pile_id=p.id AND g.gun_no=1
WHERE s.station_code='ST001' AND p.pile_code='PILE001' AND p.model='DEMO-120'
  AND p.enabled=1 AND p.retired_at IS NULL
FOR UPDATE;

UPDATE charging_pile SET gun_capacity=2, version=version+1
WHERE id=@demo_pile AND gun_capacity=1;

SELECT COUNT(*) INTO @slot_used FROM charging_gun WHERE pile_id=@demo_pile AND gun_no=2;
INSERT INTO charging_gun(gun_code,pile_id,gun_no,gun_type,interface_standard,max_power_kw,status,enabled)
SELECT 'GUN001-02',@demo_pile,2,@demo_type,@demo_standard,@demo_power,'IDLE',1
WHERE @demo_pile IS NOT NULL AND @slot_used=0;
SET @new_gun=ROW_COUNT();
INSERT INTO pile_acceptance(pile_id,protocol_test_result,protocol_tested_at,acceptance_result,
                            config_snapshot,inspector_account_id,accepted_at,notes)
SELECT p.id,'PASS',UTC_TIMESTAMP(3),'PASS',JSON_OBJECT('power_kw',p.rated_power_kw,'guns',p.gun_capacity),
       a.id,UTC_TIMESTAMP(3),'Synthetic local demo: second connector commissioned'
FROM charging_pile p JOIN sys_account a ON a.username='demo_staff_04'
WHERE p.id=@demo_pile AND @new_gun=1;
-- A second synthetic owner can demonstrate independent simultaneous charging.
INSERT INTO sys_user_role(account_id,role_id)
SELECT a.id,r.id FROM sys_account a JOIN sys_role r ON r.role_code='OWNER'
WHERE a.username='demo_owner_02' AND a.account_type='OWNER'
  AND NOT EXISTS (SELECT 1 FROM sys_user_role ur WHERE ur.account_id=a.id AND ur.role_id=r.id);
COMMIT;
