-- Local demo only. Keep old account IDs for historical orders and signatures.
START TRANSACTION;
INSERT INTO sys_role_permission(role_id,permission_id)
SELECT r.id,p.id FROM sys_role r JOIN sys_permission p
ON (r.role_code='ADMIN' AND p.permission_code='settlement:confirm-platform')
OR (r.role_code='FINANCE_OPERATOR' AND p.permission_code IN ('billing:manage','settlement:prepare','invoice:manage'))
ON DUPLICATE KEY UPDATE created_at=sys_role_permission.created_at;
UPDATE sys_role SET role_name='客服与结算专员',description='处理授权运营商的退款、对账与开票，代表运营商确认'
WHERE role_code='FINANCE_OPERATOR';
UPDATE sys_role SET description='平台管理和平台方结算确认' WHERE role_code='ADMIN';
UPDATE sys_account SET status='DISABLED' WHERE id NOT IN (1,21,42,43,44) AND (
  (id BETWEEN 1 AND 20 AND account_type='OWNER' AND username=CONCAT('demo_owner_',LPAD(id,2,'0'))) OR
  (id BETWEEN 21 AND 40 AND account_type='FLEET' AND username=CONCAT('demo_fleet_',LPAD(id-20,2,'0'))) OR
  (id BETWEEN 41 AND 60 AND account_type='STAFF' AND username=CONCAT('demo_staff_',LPAD(id-40,2,'0')))
);
COMMIT;
