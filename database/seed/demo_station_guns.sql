-- Local teaching fixtures only. Stage new connectors before their triggers lock the parent pile.
SET SESSION time_zone='+00:00';
START TRANSACTION;
CREATE TEMPORARY TABLE demo_new_guns AS
SELECT p.id AS pile_id, n.slot, CONCAT(g.gun_code,'-0',n.slot) AS code,
       g.gun_type, g.interface_standard, LEAST(g.max_power_kw,p.rated_power_kw) AS power_kw,
       IF(p.status IN ('FAULT','OFFLINE'),p.status,'IDLE') AS initial_status
FROM charging_pile p JOIN station s ON s.id=p.station_id
JOIN charging_gun g ON g.pile_id=p.id AND g.gun_no=1
CROSS JOIN (SELECT 2 AS slot UNION ALL SELECT 3) n
LEFT JOIN charging_gun used ON used.pile_id=p.id AND used.gun_no=n.slot
WHERE s.id BETWEEN 1 AND 20 AND s.station_code=CONCAT('ST',LPAD(s.id,3,'0'))
  AND p.pile_code=CONCAT('PILE',LPAD(s.id,3,'0')) AND p.model='DEMO-120'
  AND p.enabled=1 AND p.retired_at IS NULL AND used.id IS NULL;

UPDATE charging_pile p JOIN (SELECT DISTINCT pile_id FROM demo_new_guns) d ON d.pile_id=p.id
SET p.gun_capacity=3,p.version=p.version+1 WHERE p.gun_capacity<3;
INSERT INTO charging_gun(gun_code,pile_id,gun_no,gun_type,interface_standard,max_power_kw,status,enabled)
SELECT code,pile_id,slot,gun_type,interface_standard,power_kw,initial_status,1 FROM demo_new_guns
ORDER BY pile_id,slot;
INSERT INTO pile_acceptance(pile_id,protocol_test_result,protocol_tested_at,acceptance_result,
                            config_snapshot,inspector_account_id,accepted_at,notes)
SELECT p.id,'PASS',UTC_TIMESTAMP(3),'PASS',JSON_OBJECT('power_kw',p.rated_power_kw,'guns',p.gun_capacity),
       a.id,UTC_TIMESTAMP(3),'Synthetic local demo: additional connectors commissioned'
FROM charging_pile p JOIN (SELECT DISTINCT pile_id FROM demo_new_guns) d ON d.pile_id=p.id
JOIN sys_account a ON a.username='demo_staff_04';

INSERT INTO sys_user_role(account_id,role_id)
SELECT a.id,r.id FROM sys_account a JOIN sys_role r ON r.role_code='OWNER'
WHERE a.username='demo_owner_02' AND a.account_type='OWNER'
  AND NOT EXISTS (SELECT 1 FROM sys_user_role ur WHERE ur.account_id=a.id AND ur.role_id=r.id);
DROP TEMPORARY TABLE demo_new_guns;
COMMIT;
