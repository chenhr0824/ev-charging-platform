-- Run only after init.sql and seed/unified.sql in a demo database.
START TRANSACTION;

INSERT INTO sys_role (role_code, role_name, description, status) VALUES
    ('OWNER', '车主', '本人会员、车辆、余额与订单', 'ACTIVE'),
    ('FLEET', '车队管理员', '本车队及明确授权范围', 'ACTIVE'),
    ('OPS', '运营人员', '授权运营商设施与监控', 'ACTIVE'),
    ('FINANCE_PLATFORM', '平台财务', '平台结算、计费与发票', 'ACTIVE'),
    ('FINANCE_OPERATOR', '运营商财务', '授权运营商结算确认', 'ACTIVE'),
    ('ADMIN', '系统管理员', '系统管理；不代替双方结算签字', 'ACTIVE')
ON DUPLICATE KEY UPDATE role_name = sys_role.role_name;

INSERT INTO sys_permission (permission_code, permission_name, resource_type, description) VALUES
    ('assets:read', '读取场站设施', 'API', '已登录用户可读公开信息；后台按授权范围'),
    ('assets:write', '维护场站设施', 'API', '授权运营商范围内设施写入'),
    ('assets:review', '审核设施变更', 'API', '设施变更审核'),
    ('orders:self', '读取本人订单', 'API', '本人订单与车辆'),
    ('billing:manage', '管理计费与退款', 'API', '平台财务或管理员'),
    ('monitoring:read', '读取监控工单', 'API', '授权运营商范围'),
    ('monitoring:manage', '处理监控工单', 'API', '授权运营商范围并核对受派人'),
    ('membership:self', '管理本人会员', 'API', '本人会员、车辆、余额与券'),
    ('fleet:manage', '管理车队', 'API', '本车队或明确授权范围'),
    ('membership:manage', '管理会员与优惠', 'API', '系统管理员'),
    ('settlement:read', '读取结算', 'API', '授权运营商范围'),
    ('settlement:prepare', '编制结算', 'API', '月结、差异、调整与送审'),
    ('settlement:confirm-platform', '平台结算确认', 'API', '平台方确认'),
    ('settlement:confirm-operator', '运营商结算确认', 'API', '本运营商确认'),
    ('invoice:manage', '管理发票', 'API', '后台开票与红冲'),
    ('invoice:self', '申请本人发票', 'API', '本人订单发票'),
    ('security:manage', '管理系统授权', 'API', '角色和权限分配')
ON DUPLICATE KEY UPDATE permission_name = sys_permission.permission_name;

INSERT INTO sys_role_permission (role_id, permission_id)
SELECT target_role.id, permission.id
FROM (
    SELECT 'OWNER' role_code, 'assets:read' permission_code UNION ALL
    SELECT 'OWNER', 'orders:self' UNION ALL SELECT 'OWNER', 'membership:self' UNION ALL SELECT 'OWNER', 'invoice:self' UNION ALL
    SELECT 'FLEET', 'assets:read' UNION ALL SELECT 'FLEET', 'fleet:manage' UNION ALL
    SELECT 'OPS', 'assets:read' UNION ALL SELECT 'OPS', 'assets:write' UNION ALL SELECT 'OPS', 'monitoring:read' UNION ALL SELECT 'OPS', 'monitoring:manage' UNION ALL
    SELECT 'FINANCE_PLATFORM', 'assets:read' UNION ALL SELECT 'FINANCE_PLATFORM', 'billing:manage' UNION ALL
    SELECT 'FINANCE_PLATFORM', 'settlement:read' UNION ALL SELECT 'FINANCE_PLATFORM', 'settlement:prepare' UNION ALL
    SELECT 'FINANCE_PLATFORM', 'settlement:confirm-platform' UNION ALL SELECT 'FINANCE_PLATFORM', 'invoice:manage' UNION ALL
    SELECT 'FINANCE_OPERATOR', 'assets:read' UNION ALL SELECT 'FINANCE_OPERATOR', 'settlement:read' UNION ALL
    SELECT 'FINANCE_OPERATOR', 'settlement:confirm-operator' UNION ALL
    SELECT 'ADMIN', 'assets:read' UNION ALL SELECT 'ADMIN', 'assets:write' UNION ALL SELECT 'ADMIN', 'assets:review' UNION ALL
    SELECT 'ADMIN', 'billing:manage' UNION ALL SELECT 'ADMIN', 'monitoring:read' UNION ALL SELECT 'ADMIN', 'monitoring:manage' UNION ALL
    SELECT 'ADMIN', 'fleet:manage' UNION ALL SELECT 'ADMIN', 'membership:manage' UNION ALL
    SELECT 'ADMIN', 'settlement:read' UNION ALL SELECT 'ADMIN', 'settlement:prepare' UNION ALL
    SELECT 'ADMIN', 'invoice:manage' UNION ALL SELECT 'ADMIN', 'security:manage'
) grant_matrix
JOIN sys_role target_role ON target_role.role_code = grant_matrix.role_code
JOIN sys_permission permission ON permission.permission_code = grant_matrix.permission_code
ON DUPLICATE KEY UPDATE created_at = sys_role_permission.created_at;

DELETE existing FROM sys_user_role existing
JOIN sys_account target_account ON target_account.id = existing.account_id
JOIN sys_role test_role ON test_role.id = existing.role_id
WHERE target_account.account_type = 'STAFF'
  AND (target_account.id, target_account.username) IN (
      (41, 'demo_staff_01'), (42, 'demo_staff_02'),
      (43, 'demo_staff_03'), (44, 'demo_staff_04')
  )
  AND test_role.role_code IN ('PLATFORM_1', 'PLATFORM_2', 'PLATFORM_3', 'PLATFORM_4');

INSERT INTO sys_user_role (account_id, role_id)
SELECT target_account.id, target_role.id
FROM (
    SELECT 1 account_id, 'demo_owner_01' username, 'OWNER' account_type, 'OWNER' role_code UNION ALL
    SELECT 21, 'demo_fleet_01', 'FLEET', 'FLEET' UNION ALL
    SELECT 41, 'demo_staff_01', 'STAFF', 'FINANCE_PLATFORM' UNION ALL
    SELECT 42, 'demo_staff_02', 'STAFF', 'FINANCE_OPERATOR' UNION ALL
    SELECT 43, 'demo_staff_03', 'STAFF', 'OPS' UNION ALL
    SELECT 44, 'demo_staff_04', 'STAFF', 'ADMIN'
) assignments
JOIN sys_account target_account ON target_account.id = assignments.account_id
    AND target_account.username = assignments.username AND target_account.account_type = assignments.account_type
JOIN sys_role target_role ON target_role.role_code = assignments.role_code
ON DUPLICATE KEY UPDATE created_at = sys_user_role.created_at;

COMMIT;
