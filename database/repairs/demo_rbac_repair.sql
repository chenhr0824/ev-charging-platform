-- One-time repair of a backed-up local demo. Never use mysql --force.
-- The primary-key errors below name the reason for aborting before any persistent write.
START TRANSACTION;
CREATE TEMPORARY TABLE demo_rbac_guard (reason VARCHAR(80) PRIMARY KEY);
INSERT INTO demo_rbac_guard VALUES
    ('WRONG_DATABASE_OR_BACKUP_NOT_CONFIRMED'), ('DEMO_ACCOUNT_IDENTITY_MISMATCH'),
    ('FORMAL_ROLE_DISABLED'), ('SHARED_ROLE_WOULD_GAIN_PERMISSION');
INSERT INTO demo_rbac_guard
SELECT 'WRONG_DATABASE_OR_BACKUP_NOT_CONFIRMED'
WHERE NOT (DATABASE() <=> 'ev_charging') OR NOT (@demo_rbac_backup_confirmed <=> 1)
   OR NOT (@demo_rbac_backup_server <=> @@server_uuid);

CREATE TEMPORARY TABLE demo_rbac_target (
    account_id BIGINT UNSIGNED PRIMARY KEY, username VARCHAR(64), account_type VARCHAR(16),
    role_code VARCHAR(32), legacy_role VARCHAR(32)
) DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
INSERT INTO demo_rbac_target VALUES
    (1,'demo_owner_01','OWNER','OWNER','OWNER_1'),
    (43,'demo_staff_03','STAFF','OPS','PLATFORM_3'),
    (44,'demo_staff_04','STAFF','ADMIN','PLATFORM_4');
SELECT a.id FROM sys_account a JOIN demo_rbac_target t ON t.account_id=a.id ORDER BY a.id FOR UPDATE;
INSERT INTO demo_rbac_guard
SELECT 'DEMO_ACCOUNT_IDENTITY_MISMATCH' WHERE 3 <> (
    SELECT COUNT(*) FROM demo_rbac_target t JOIN sys_account a ON a.id=t.account_id
    AND BINARY a.username=BINARY t.username AND a.account_type=t.account_type AND a.status='ACTIVE'
    LEFT JOIN member_user m ON m.account_id=a.id
    WHERE t.account_type='STAFF' OR m.id IS NOT NULL
);
SELECT r.id FROM sys_role r JOIN demo_rbac_target t ON t.role_code=r.role_code ORDER BY r.id FOR UPDATE;
INSERT INTO demo_rbac_guard
SELECT 'FORMAL_ROLE_DISABLED' WHERE EXISTS (
    SELECT 1 FROM sys_role r JOIN demo_rbac_target t ON t.role_code=r.role_code WHERE r.status <> 'ACTIVE'
);

CREATE TEMPORARY TABLE demo_rbac_grant (
    role_code VARCHAR(32), permission_code VARCHAR(100), PRIMARY KEY(role_code,permission_code)
) DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
INSERT INTO demo_rbac_grant VALUES
    ('OWNER','assets:read'),
    ('OWNER','orders:self'),
    ('OWNER','membership:self'),
    ('OWNER','invoice:self'),
    ('OPS','assets:read'),
    ('OPS','assets:write'),
    ('OPS','monitoring:read'),
    ('OPS','monitoring:manage'),
    ('ADMIN','assets:read'),
    ('ADMIN','assets:write'),
    ('ADMIN','assets:review'),
    ('ADMIN','billing:manage'),
    ('ADMIN','monitoring:read'),
    ('ADMIN','monitoring:manage'),
    ('ADMIN','fleet:manage'),
    ('ADMIN','membership:manage'),
    ('ADMIN','settlement:read'),
    ('ADMIN','settlement:prepare'),
    ('ADMIN','invoice:manage'),
    ('ADMIN','security:manage'),
    ('ADMIN','settlement:confirm-platform');
INSERT INTO demo_rbac_guard
SELECT 'SHARED_ROLE_WOULD_GAIN_PERMISSION' WHERE EXISTS (
    SELECT 1 FROM demo_rbac_target t
    JOIN sys_role r ON r.role_code=t.role_code
    JOIN sys_user_role ur ON ur.role_id=r.id AND ur.account_id<>t.account_id
    JOIN demo_rbac_grant g ON g.role_code=t.role_code
    LEFT JOIN sys_permission p ON p.permission_code=g.permission_code
    LEFT JOIN sys_role_permission rp ON rp.role_id=r.id AND rp.permission_id=p.id
    WHERE rp.permission_id IS NULL
);

INSERT INTO sys_role (role_code, role_name, description, status) VALUES
    ('OWNER', '车主', '本人会员、车辆、余额与订单', 'ACTIVE'),
    ('OPS', '运营人员', '授权运营商设施与监控', 'ACTIVE'),
    ('ADMIN', '系统管理员', '系统管理；不代替双方结算签字', 'ACTIVE')
ON DUPLICATE KEY UPDATE role_name=sys_role.role_name;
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
    ('invoice:manage', '管理发票', 'API', '后台开票与红冲'),
    ('invoice:self', '申请本人发票', 'API', '本人订单发票'),
    ('security:manage', '管理系统授权', 'API', '角色和权限分配')
ON DUPLICATE KEY UPDATE permission_name=sys_permission.permission_name;

INSERT INTO sys_role_permission (role_id,permission_id)
SELECT r.id,p.id FROM demo_rbac_grant g
JOIN sys_role r ON r.role_code=g.role_code
JOIN sys_permission p ON p.permission_code=g.permission_code
ON DUPLICATE KEY UPDATE created_at=sys_role_permission.created_at;
INSERT INTO sys_user_role (account_id,role_id)
SELECT t.account_id,r.id FROM demo_rbac_target t JOIN sys_role r ON r.role_code=t.role_code
ON DUPLICATE KEY UPDATE created_at=sys_user_role.created_at;
DELETE ur FROM sys_user_role ur JOIN demo_rbac_target t ON t.account_id=ur.account_id
JOIN sys_role r ON r.id=ur.role_id AND r.role_code=t.legacy_role;
COMMIT;
