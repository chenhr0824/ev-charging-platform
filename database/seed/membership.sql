-- =====================================================================
-- D 用户与会员运营模块（membership）测试数据
-- 负责人：刘澈
-- 依据：docs/membership/数据库设计.md V1.1（每表至少 20 条测试数据）
-- 日期：2026-11-16
--
-- 执行顺序：database/init.sql → schema/membership.sql →
--           objects/membership.sql（可选，先建后建均可）→ 本脚本。
-- 本脚本先按依赖倒序清空 D 模块表再写入显式 ID 数据，可重复执行；
-- 面向 D 模块表已建好的场景（其他模块表合入后全库重建请按 init.sql 顺序）。
--
-- 跨模块联调 ID 约定（占位，待 A/B 种子合入时对齐）：
--   A 场站 station.id：1–5（优惠券适用场站）
--   B 订单 charging_order.id：9001–9020（其中 9001–9010 为余额支付订单）
--   B 支付 payment_record.id：9101–9110
--   B 退款 payment_refund.id：9201–9206
--   订单 9001–9010 的优惠前金额 = 余额实付 + 券抵扣，与流水、核销快照一致。
--
-- 敏感字段说明：phone_cipher/plate_cipher 为 UNHEX(SHA2(...)) 生成的伪造密文，
-- phone_hash/plate_hash 为 SHA2 占位哈希，仅用于测试唯一性；
-- 生产环境由应用层加密与密钥化 HMAC 生成，数据库不存明文。
-- 时间均为 UTC；有效期边界按北京时间零点折算（如北京 2026-12-01 00:00
-- 存为 2026-11-30 16:00），区间左闭右开。
-- =====================================================================

-- 依赖倒序清空（子表先于父表；权限自关联先删子节点）
DELETE FROM coupon_redemption;
DELETE FROM coupon_issue;
DELETE FROM coupon_activity;
DELETE FROM account_transaction;
DELETE FROM member_account;
DELETE FROM vehicle_binding;
DELETE FROM member_vehicle;
DELETE FROM member_user;
DELETE FROM fleet;
DELETE FROM sys_role_permission;
DELETE FROM sys_user_role;
DELETE FROM sys_permission WHERE parent_id IS NOT NULL;
DELETE FROM sys_permission;
DELETE FROM sys_role;
DELETE FROM sys_account;

-- ---------------------------------------------------------------------
-- sys_account 登录账号（45 条：车主 20 + 车队 20 + 后台 5）
-- ---------------------------------------------------------------------
INSERT INTO sys_account (id, username, password_hash, account_type, phone_cipher, phone_mask, phone_hash, status, failed_login_count, locked_until) VALUES
(1,  'owner01', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'OWNER', UNHEX(SHA2('ev-seed-phone-cipher-1', 256)),  '138****0001', SHA2('ev-seed-phone-1', 256),  'ACTIVE',   0, NULL),
(2,  'owner02', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'OWNER', UNHEX(SHA2('ev-seed-phone-cipher-2', 256)),  '139****0002', SHA2('ev-seed-phone-2', 256),  'ACTIVE',   0, NULL),
(3,  'owner03', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'OWNER', UNHEX(SHA2('ev-seed-phone-cipher-3', 256)),  '137****0003', SHA2('ev-seed-phone-3', 256),  'ACTIVE',   0, NULL),
(4,  'owner04', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'OWNER', UNHEX(SHA2('ev-seed-phone-cipher-4', 256)),  '136****0004', SHA2('ev-seed-phone-4', 256),  'ACTIVE',   0, NULL),
(5,  'owner05', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'OWNER', UNHEX(SHA2('ev-seed-phone-cipher-5', 256)),  '135****0005', SHA2('ev-seed-phone-5', 256),  'ACTIVE',   0, NULL),
(6,  'owner06', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'OWNER', UNHEX(SHA2('ev-seed-phone-cipher-6', 256)),  '138****0006', SHA2('ev-seed-phone-6', 256),  'ACTIVE',   0, NULL),
(7,  'owner07', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'OWNER', UNHEX(SHA2('ev-seed-phone-cipher-7', 256)),  '139****0007', SHA2('ev-seed-phone-7', 256),  'ACTIVE',   0, NULL),
(8,  'owner08', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'OWNER', UNHEX(SHA2('ev-seed-phone-cipher-8', 256)),  '137****0008', SHA2('ev-seed-phone-8', 256),  'ACTIVE',   0, NULL),
(9,  'owner09', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'OWNER', UNHEX(SHA2('ev-seed-phone-cipher-9', 256)),  '136****0009', SHA2('ev-seed-phone-9', 256),  'ACTIVE',   0, NULL),
(10, 'owner10', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'OWNER', UNHEX(SHA2('ev-seed-phone-cipher-10', 256)), '135****0010', SHA2('ev-seed-phone-10', 256), 'ACTIVE',   0, NULL),
(11, 'owner11', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'OWNER', UNHEX(SHA2('ev-seed-phone-cipher-11', 256)), '138****0011', SHA2('ev-seed-phone-11', 256), 'ACTIVE',   0, NULL),
(12, 'owner12', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'OWNER', UNHEX(SHA2('ev-seed-phone-cipher-12', 256)), '139****0012', SHA2('ev-seed-phone-12', 256), 'ACTIVE',   0, NULL),
(13, 'owner13', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'OWNER', UNHEX(SHA2('ev-seed-phone-cipher-13', 256)), '137****0013', SHA2('ev-seed-phone-13', 256), 'ACTIVE',   0, NULL),
(14, 'owner14', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'OWNER', UNHEX(SHA2('ev-seed-phone-cipher-14', 256)), '136****0014', SHA2('ev-seed-phone-14', 256), 'ACTIVE',   0, NULL),
(15, 'owner15', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'OWNER', UNHEX(SHA2('ev-seed-phone-cipher-15', 256)), '135****0015', SHA2('ev-seed-phone-15', 256), 'ACTIVE',   0, NULL),
(16, 'owner16', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'OWNER', UNHEX(SHA2('ev-seed-phone-cipher-16', 256)), '138****0016', SHA2('ev-seed-phone-16', 256), 'ACTIVE',   0, NULL),
(17, 'owner17', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'OWNER', UNHEX(SHA2('ev-seed-phone-cipher-17', 256)), '139****0017', SHA2('ev-seed-phone-17', 256), 'ACTIVE',   0, NULL),
(18, 'owner18', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'OWNER', UNHEX(SHA2('ev-seed-phone-cipher-18', 256)), '137****0018', SHA2('ev-seed-phone-18', 256), 'ACTIVE',   0, NULL),
(19, 'owner19', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'OWNER', NULL, NULL, NULL, 'DISABLED', 0, NULL),
(20, 'owner20', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'OWNER', NULL, NULL, NULL, 'LOCKED',   5, '2026-11-17 00:00:00.000'),
(21, 'fleet01', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'FLEET', NULL, NULL, NULL, 'ACTIVE', 0, NULL),
(22, 'fleet02', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'FLEET', NULL, NULL, NULL, 'ACTIVE', 0, NULL),
(23, 'fleet03', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'FLEET', NULL, NULL, NULL, 'ACTIVE', 0, NULL),
(24, 'fleet04', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'FLEET', NULL, NULL, NULL, 'ACTIVE', 0, NULL),
(25, 'fleet05', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'FLEET', NULL, NULL, NULL, 'ACTIVE', 0, NULL),
(26, 'fleet06', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'FLEET', NULL, NULL, NULL, 'ACTIVE', 0, NULL),
(27, 'fleet07', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'FLEET', NULL, NULL, NULL, 'ACTIVE', 0, NULL),
(28, 'fleet08', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'FLEET', NULL, NULL, NULL, 'ACTIVE', 0, NULL),
(29, 'fleet09', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'FLEET', NULL, NULL, NULL, 'ACTIVE', 0, NULL),
(30, 'fleet10', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'FLEET', NULL, NULL, NULL, 'ACTIVE', 0, NULL),
(31, 'fleet11', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'FLEET', NULL, NULL, NULL, 'ACTIVE', 0, NULL),
(32, 'fleet12', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'FLEET', NULL, NULL, NULL, 'ACTIVE', 0, NULL),
(33, 'fleet13', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'FLEET', NULL, NULL, NULL, 'ACTIVE', 0, NULL),
(34, 'fleet14', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'FLEET', NULL, NULL, NULL, 'ACTIVE', 0, NULL),
(35, 'fleet15', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'FLEET', NULL, NULL, NULL, 'ACTIVE', 0, NULL),
(36, 'fleet16', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'FLEET', NULL, NULL, NULL, 'ACTIVE', 0, NULL),
(37, 'fleet17', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'FLEET', NULL, NULL, NULL, 'ACTIVE', 0, NULL),
(38, 'fleet18', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'FLEET', NULL, NULL, NULL, 'ACTIVE', 0, NULL),
(39, 'fleet19', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'FLEET', NULL, NULL, NULL, 'ACTIVE', 0, NULL),
(40, 'fleet20', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'FLEET', NULL, NULL, NULL, 'ACTIVE', 0, NULL),
(41, 'staff_admin',   '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'STAFF', NULL, NULL, NULL, 'ACTIVE', 0, NULL),
(42, 'staff_ops',     '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'STAFF', NULL, NULL, NULL, 'ACTIVE', 0, NULL),
(43, 'staff_cs',      '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'STAFF', NULL, NULL, NULL, 'ACTIVE', 0, NULL),
(44, 'staff_finance', '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'STAFF', NULL, NULL, NULL, 'ACTIVE', 0, NULL),
(45, 'staff_audit',   '$2a$10$N9qo8uLOickgx2ZMRZoMyeIjZAgcfl7p92ldGxad68LJZdL17lhWy', 'STAFF', NULL, NULL, NULL, 'ACTIVE', 0, NULL);

-- ---------------------------------------------------------------------
-- sys_role 角色（20 条）
-- ---------------------------------------------------------------------
INSERT INTO sys_role (id, role_code, role_name, description, status) VALUES
(1,  'PLATFORM_ADMIN',  '平台管理员',   '平台全部管理权限', 'ACTIVE'),
(2,  'OPS_ENGINEER',    '运维工程师',   '设备监控与工单处理', 'ACTIVE'),
(3,  'OPS_SUPERVISOR',  '运维主管',     '工单升级与复核', 'ACTIVE'),
(4,  'CS_STAFF',        '客服专员',     '会员查询与余额人工调整', 'ACTIVE'),
(5,  'SETTLEMENT_STAFF','结算专员',     '结算对账与差异处理', 'ACTIVE'),
(6,  'FINANCE_STAFF',   '财务专员',     '充值对账与发票管理', 'ACTIVE'),
(7,  'OWNER',           '车主',         '充电下单、车辆与优惠券管理', 'ACTIVE'),
(8,  'FLEET_ADMIN',     '车队管理员',   '本车队成员与额度管理', 'ACTIVE'),
(9,  'STATION_ADMIN',   '场站管理员',   '场站设施资料维护', 'ACTIVE'),
(10, 'STATION_OPERATOR','场站运营',     '场站日常运营查看', 'ACTIVE'),
(11, 'AUDITOR',         '审计员',       '只读审计与导出复核', 'ACTIVE'),
(12, 'DATA_ANALYST',    '数据分析师',   '运营报表分析', 'ACTIVE'),
(13, 'SECURITY_ADMIN',  '安全管理员',   '账号安全与权限审计', 'ACTIVE'),
(14, 'CONTENT_ADMIN',   '内容管理员',   '活动文案与公告维护', 'ACTIVE'),
(15, 'API_CLIENT',      '接口调用方',   '第三方接口受限调用', 'ACTIVE'),
(16, 'REPORT_VIEWER',   '报表查看',     '只读报表查看', 'ACTIVE'),
(17, 'DEMO_ADMIN',      '演示管理员',   '答辩演示专用管理账号', 'ACTIVE'),
(18, 'TEST_ADMIN',      '测试管理员',   '联调测试临时角色', 'DISABLED'),
(19, 'GUEST',           '访客',         '未授权访客占位角色', 'DISABLED'),
(20, 'READONLY',        '只读账号',     '全局只读访问', 'ACTIVE');

-- ---------------------------------------------------------------------
-- sys_permission 权限点（24 条：菜单 10 + 接口 10 + 按钮 4）
-- ---------------------------------------------------------------------
INSERT INTO sys_permission (id, permission_code, permission_name, resource_type, parent_id, route_path, component_key, sort_order) VALUES
(1,  'membership',          '用户与会员', 'MENU', NULL, '/membership',          'MembershipLayout', 4),
(2,  'membership:account',  '账号管理',   'MENU', 1,    '/membership/accounts', 'AccountList',      1),
(3,  'membership:member',   '会员管理',   'MENU', 1,    '/membership/members',  'MemberList',       2),
(4,  'membership:vehicle',  '车辆管理',   'MENU', 1,    '/membership/vehicles', 'VehicleList',      3),
(5,  'membership:coupon',   '优惠券管理', 'MENU', 1,    '/membership/coupons',  'CouponList',       4),
(6,  'membership:balance',  '余额管理',   'MENU', 1,    '/membership/balances', 'BalanceList',      5),
(7,  'membership:fleet',    '车队管理',   'MENU', 1,    '/membership/fleets',   'FleetList',        6),
(8,  'system',              '系统管理',   'MENU', NULL, '/system',              'SystemLayout',     9),
(9,  'system:role',         '角色管理',   'MENU', 8,    '/system/roles',        'RoleList',         1),
(10, 'system:permission',   '权限管理',   'MENU', 8,    '/system/permissions',  'PermissionList',   2);
INSERT INTO sys_permission (id, permission_code, permission_name, resource_type, http_method, resource_path, sort_order) VALUES
(11, 'auth:login',       '登录',         'API', 'POST', '/api/auth/login',                0),
(12, 'auth:logout',      '登出',         'API', 'POST', '/api/auth/logout',               0),
(13, 'me:get',           '当前用户信息', 'API', 'GET',  '/api/me',                        0),
(14, 'member:list',      '会员列表',     'API', 'GET',  '/api/members',                   0),
(15, 'member:get',       '会员详情',     'API', 'GET',  '/api/members/{id}',              0),
(16, 'vehicle:bind',     '绑定车辆',     'API', 'POST', '/api/vehicles/bindings',         0),
(17, 'vehicle:unbind',   '解绑车辆',     'API', 'POST', '/api/vehicles/bindings/{id}/unbind', 0),
(18, 'coupon:list',      '我的优惠券',   'API', 'GET',  '/api/me/coupons',                0),
(19, 'coupon:redeem',    '核销优惠券',   'API', 'POST', '/api/coupons/redeem',            0),
(20, 'balance:recharge', '余额充值',     'API', 'POST', '/api/me/balance/recharge',       0);
INSERT INTO sys_permission (id, permission_code, permission_name, resource_type, sort_order) VALUES
(21, 'coupon:issue',   '发放优惠券', 'BUTTON', 0),
(22, 'coupon:revoke',  '撤回优惠券', 'BUTTON', 0),
(23, 'balance:adjust', '人工调账',   'BUTTON', 0),
(24, 'member:disable','停用会员',   'BUTTON', 0);

-- ---------------------------------------------------------------------
-- sys_user_role 账号角色（47 条）
-- ---------------------------------------------------------------------
INSERT INTO sys_user_role (account_id, role_id) VALUES
(1,7),(2,7),(3,7),(4,7),(5,7),(6,7),(7,7),(8,7),(9,7),(10,7),
(11,7),(12,7),(13,7),(14,7),(15,7),(16,7),(17,7),(18,7),(19,7),(20,7),
(21,8),(22,8),(23,8),(24,8),(25,8),(26,8),(27,8),(28,8),(29,8),(30,8),
(31,8),(32,8),(33,8),(34,8),(35,8),(36,8),(37,8),(38,8),(39,8),(40,8),
(41,1),(41,13),(42,2),(42,3),(43,4),(44,6),(45,11);

-- ---------------------------------------------------------------------
-- sys_role_permission 角色权限（48 条）
-- ---------------------------------------------------------------------
INSERT INTO sys_role_permission (role_id, permission_id) VALUES
(7,11),(7,12),(7,13),(7,16),(7,17),(7,18),(7,19),(7,20),
(8,11),(8,12),(8,13),(8,14),(8,15),(8,18),
(1,1),(1,2),(1,3),(1,4),(1,5),(1,6),(1,7),(1,8),(1,9),(1,10),(1,14),(1,15),(1,21),(1,22),(1,23),(1,24),
(2,11),(2,12),(2,13),
(4,11),(4,12),(4,13),(4,14),(4,15),(4,23),
(6,11),(6,12),(6,13),(6,20),(6,23),
(11,11),(11,12),(11,13),(11,14);

-- ---------------------------------------------------------------------
-- fleet 车队（20 条，登录账号 21–40）
-- ---------------------------------------------------------------------
INSERT INTO fleet (id, account_id, fleet_name, contact_phone_cipher, contact_phone_mask, credit_limit, status) VALUES
(1,  21, '绿程物流车队',   UNHEX(SHA2('ev-seed-fleet-phone-1', 256)),  '139****1001', 50000.00,  'ACTIVE'),
(2,  22, '京城出租集团',   UNHEX(SHA2('ev-seed-fleet-phone-2', 256)),  '138****1002', 100000.00, 'ACTIVE'),
(3,  23, '顺达网约车队',   UNHEX(SHA2('ev-seed-fleet-phone-3', 256)),  '137****1003', 80000.00,  'ACTIVE'),
(4,  24, '蓝天租赁车队',   UNHEX(SHA2('ev-seed-fleet-phone-4', 256)),  '136****1004', 60000.00,  'ACTIVE'),
(5,  25, '城际货运一队',   UNHEX(SHA2('ev-seed-fleet-phone-5', 256)),  '135****1005', 45000.00,  'ACTIVE'),
(6,  26, '港湾公交集团',   UNHEX(SHA2('ev-seed-fleet-phone-6', 256)),  '139****1006', 120000.00, 'ACTIVE'),
(7,  27, '迅捷同城配送',   UNHEX(SHA2('ev-seed-fleet-phone-7', 256)),  '138****1007', 30000.00,  'ACTIVE'),
(8,  28, '山河环卫车队',   UNHEX(SHA2('ev-seed-fleet-phone-8', 256)),  '137****1008', 25000.00,  'ACTIVE'),
(9,  29, '机场快线车队',   UNHEX(SHA2('ev-seed-fleet-phone-9', 256)),  '136****1009', 70000.00,  'ACTIVE'),
(10, 30, '大学城通勤车队', UNHEX(SHA2('ev-seed-fleet-phone-10', 256)), '135****1010', 20000.00,  'ACTIVE'),
(11, 31, '冷链运输车队',   NULL, NULL, 55000.00,  'ACTIVE'),
(12, 32, '建材工程车队',   NULL, NULL, 40000.00,  'ACTIVE'),
(13, 33, '旅游大巴车队',   NULL, NULL, 65000.00,  'ACTIVE'),
(14, 34, '快递干线车队',   NULL, NULL, 90000.00,  'ACTIVE'),
(15, 35, '出租联营车队',   NULL, NULL, 35000.00,  'ACTIVE'),
(16, 36, '网约专车车队',   NULL, NULL, 48000.00,  'ACTIVE'),
(17, 37, '港口集卡车队',   NULL, NULL, 75000.00,  'ACTIVE'),
(18, 38, '市政养护车队',   NULL, NULL, 22000.00,  'ACTIVE'),
(19, 39, '长途客运车队',   NULL, NULL, 85000.00,  'DISABLED'),
(20, 40, '企业通勤车队',   NULL, NULL, 0.00,      'DISABLED');

-- ---------------------------------------------------------------------
-- member_user 会员档案（20 条；1–10 属车队，11–20 个人车主）
-- ---------------------------------------------------------------------
INSERT INTO member_user (id, account_id, real_name_status, member_level, register_channel, registered_at, fleet_id, member_monthly_limit, status) VALUES
(1,  1,  'VERIFIED',   'GOLD',     'APP',    '2026-09-01 02:00:00.000', 1,    2000.00, 'ACTIVE'),
(2,  2,  'VERIFIED',   'SILVER',   'WEB',    '2026-09-02 02:00:00.000', 2,    1500.00, 'ACTIVE'),
(3,  3,  'VERIFIED',   'NORMAL',   'WECHAT', '2026-09-03 02:00:00.000', 3,    NULL,    'ACTIVE'),
(4,  4,  'VERIFIED',   'PLATINUM', 'APP',    '2026-09-04 02:00:00.000', 4,    3000.00, 'ACTIVE'),
(5,  5,  'VERIFIED',   'GOLD',     'APP',    '2026-09-05 02:00:00.000', 5,    1800.00, 'ACTIVE'),
(6,  6,  'VERIFIED',   'NORMAL',   'WEB',    '2026-09-06 02:00:00.000', 6,    NULL,    'ACTIVE'),
(7,  7,  'VERIFIED',   'SILVER',   'APP',    '2026-09-07 02:00:00.000', 7,    2500.00, 'ACTIVE'),
(8,  8,  'VERIFIED',   'GOLD',     'WECHAT', '2026-09-08 02:00:00.000', 8,    1200.00, 'ACTIVE'),
(9,  9,  'VERIFIED',   'NORMAL',   'APP',    '2026-09-09 02:00:00.000', 9,    NULL,    'ACTIVE'),
(10, 10, 'VERIFIED',   'PLATINUM', 'WEB',    '2026-09-10 02:00:00.000', 10,   2800.00, 'ACTIVE'),
(11, 11, 'VERIFIED',   'NORMAL',   'APP',    '2026-09-11 02:00:00.000', NULL, NULL,    'ACTIVE'),
(12, 12, 'VERIFIED',   'SILVER',   'APP',    '2026-09-12 02:00:00.000', NULL, NULL,    'ACTIVE'),
(13, 13, 'VERIFIED',   'GOLD',     'WECHAT', '2026-09-13 02:00:00.000', NULL, NULL,    'ACTIVE'),
(14, 14, 'VERIFIED',   'NORMAL',   'WEB',    '2026-09-14 02:00:00.000', NULL, NULL,    'ACTIVE'),
(15, 15, 'VERIFIED',   'SILVER',   'APP',    '2026-09-15 02:00:00.000', NULL, NULL,    'ACTIVE'),
(16, 16, 'VERIFIED',   'NORMAL',   'ADMIN',  '2026-09-16 02:00:00.000', NULL, NULL,    'ACTIVE'),
(17, 17, 'PENDING',    'GOLD',     'APP',    '2026-09-17 02:00:00.000', NULL, NULL,    'ACTIVE'),
(18, 18, 'UNVERIFIED', 'NORMAL',   'WEB',    '2026-09-18 02:00:00.000', NULL, NULL,    'ACTIVE'),
(19, 19, 'REJECTED',   'SILVER',   'APP',    '2026-09-19 02:00:00.000', NULL, NULL,    'DISABLED'),
(20, 20, 'VERIFIED',   'PLATINUM', 'WECHAT', '2026-09-20 02:00:00.000', NULL, NULL,    'ACTIVE');

-- ---------------------------------------------------------------------
-- member_vehicle 车辆档案（24 条）
-- ---------------------------------------------------------------------
INSERT INTO member_vehicle (id, plate_hash, plate_cipher, plate_mask, model, battery_capacity_kwh, max_charge_power_kw, fast_charge_supported, status) VALUES
(1,  SHA2('ev-seed-plate-1', 256),  UNHEX(SHA2('ev-seed-plate-cipher-1', 256)),  '京A****5', '比亚迪汉EV',           85.40, 120.00, 1, 'ACTIVE'),
(2,  SHA2('ev-seed-plate-2', 256),  UNHEX(SHA2('ev-seed-plate-cipher-2', 256)),  '京B****8', '特斯拉Model 3',        60.00, 250.00, 1, 'ACTIVE'),
(3,  SHA2('ev-seed-plate-3', 256),  UNHEX(SHA2('ev-seed-plate-cipher-3', 256)),  '京C****1', '五菱宏光MINI EV',      26.50,  20.00, 0, 'ACTIVE'),
(4,  SHA2('ev-seed-plate-4', 256),  UNHEX(SHA2('ev-seed-plate-cipher-4', 256)),  '京D****6', '蔚来ES6',              75.00, 150.00, 1, 'ACTIVE'),
(5,  SHA2('ev-seed-plate-5', 256),  UNHEX(SHA2('ev-seed-plate-cipher-5', 256)),  '京E****2', '小鹏P7',               80.90, 180.00, 1, 'ACTIVE'),
(6,  SHA2('ev-seed-plate-6', 256),  UNHEX(SHA2('ev-seed-plate-cipher-6', 256)),  '京F****9', '理想L7',               42.80, 100.00, 1, 'ACTIVE'),
(7,  SHA2('ev-seed-plate-7', 256),  UNHEX(SHA2('ev-seed-plate-cipher-7', 256)),  '京G****3', '广汽AION S',           58.80, 120.00, 1, 'ACTIVE'),
(8,  SHA2('ev-seed-plate-8', 256),  UNHEX(SHA2('ev-seed-plate-cipher-8', 256)),  '京H****7', '极氪001',             100.00, 200.00, 1, 'ACTIVE'),
(9,  SHA2('ev-seed-plate-9', 256),  UNHEX(SHA2('ev-seed-plate-cipher-9', 256)),  '京J****0', '比亚迪海豚',           44.90,  60.00, 1, 'ACTIVE'),
(10, SHA2('ev-seed-plate-10', 256), UNHEX(SHA2('ev-seed-plate-cipher-10', 256)), '京K****4', '长安深蓝SL03',         58.10, 120.00, 1, 'ACTIVE'),
(11, SHA2('ev-seed-plate-11', 256), UNHEX(SHA2('ev-seed-plate-cipher-11', 256)), '京L****8', '特斯拉Model Y',        78.40, 250.00, 1, 'ACTIVE'),
(12, SHA2('ev-seed-plate-12', 256), UNHEX(SHA2('ev-seed-plate-cipher-12', 256)), '京M****2', '比亚迪元PLUS',         60.50,  80.00, 1, 'ACTIVE'),
(13, SHA2('ev-seed-plate-13', 256), UNHEX(SHA2('ev-seed-plate-cipher-13', 256)), '京N****6', '小鹏G6',               87.50, 180.00, 1, 'ACTIVE'),
(14, SHA2('ev-seed-plate-14', 256), UNHEX(SHA2('ev-seed-plate-cipher-14', 256)), '京P****1', '蔚来ET5',              75.00, 150.00, 1, 'ACTIVE'),
(15, SHA2('ev-seed-plate-15', 256), UNHEX(SHA2('ev-seed-plate-cipher-15', 256)), '京Q****5', '广汽AION Y',           63.60, 100.00, 1, 'ACTIVE'),
(16, SHA2('ev-seed-plate-16', 256), UNHEX(SHA2('ev-seed-plate-cipher-16', 256)), '京R****9', '零跑C11',              90.00, 120.00, 1, 'ACTIVE'),
(17, SHA2('ev-seed-plate-17', 256), UNHEX(SHA2('ev-seed-plate-cipher-17', 256)), '京S****3', '哪吒U',                54.00,  70.00, 1, 'ACTIVE'),
(18, SHA2('ev-seed-plate-18', 256), UNHEX(SHA2('ev-seed-plate-cipher-18', 256)), '京T****7', '几何A',                53.00,  60.00, 1, 'ACTIVE'),
(19, SHA2('ev-seed-plate-19', 256), UNHEX(SHA2('ev-seed-plate-cipher-19', 256)), '京U****0', '比亚迪秦PLUS EV',      57.00,  70.00, 1, 'ACTIVE'),
(20, SHA2('ev-seed-plate-20', 256), UNHEX(SHA2('ev-seed-plate-cipher-20', 256)), '京V****4', '大众ID.4',             84.80, 100.00, 1, 'ACTIVE'),
(21, SHA2('ev-seed-plate-21', 256), UNHEX(SHA2('ev-seed-plate-cipher-21', 256)), '京W****8', '奔驰EQC',              79.20, 110.00, 1, 'ACTIVE'),
(22, SHA2('ev-seed-plate-22', 256), UNHEX(SHA2('ev-seed-plate-cipher-22', 256)), '京X****2', '宝马iX3',              80.00, 150.00, 1, 'ACTIVE'),
(23, SHA2('ev-seed-plate-23', 256), UNHEX(SHA2('ev-seed-plate-cipher-23', 256)), '京Y****6', '奥迪Q4 e-tron',        84.80, 100.00, 1, 'DISABLED'),
(24, SHA2('ev-seed-plate-24', 256), UNHEX(SHA2('ev-seed-plate-cipher-24', 256)), '京Z****1', '沃尔沃XC40 RECHARGE',  78.00, 150.00, 1, 'DISABLED');

-- ---------------------------------------------------------------------
-- vehicle_binding 车辆绑定（26 条：24 条 ACTIVE + 2 条换绑历史）
-- 会员 1–4 各绑定两辆车；车辆 21/22 保留换绑历史，每车仍只有一条 ACTIVE。
-- ---------------------------------------------------------------------
INSERT INTO vehicle_binding (id, vehicle_id, user_id, bound_at, unbound_at, status) VALUES
(1,  1,  1,  '2026-09-01 03:00:00.000', NULL, 'ACTIVE'),
(2,  2,  2,  '2026-09-02 03:00:00.000', NULL, 'ACTIVE'),
(3,  3,  3,  '2026-09-03 03:00:00.000', NULL, 'ACTIVE'),
(4,  4,  4,  '2026-09-04 03:00:00.000', NULL, 'ACTIVE'),
(5,  5,  5,  '2026-09-05 03:00:00.000', NULL, 'ACTIVE'),
(6,  6,  6,  '2026-09-06 03:00:00.000', NULL, 'ACTIVE'),
(7,  7,  7,  '2026-09-07 03:00:00.000', NULL, 'ACTIVE'),
(8,  8,  8,  '2026-09-08 03:00:00.000', NULL, 'ACTIVE'),
(9,  9,  9,  '2026-09-09 03:00:00.000', NULL, 'ACTIVE'),
(10, 10, 10, '2026-09-10 03:00:00.000', NULL, 'ACTIVE'),
(11, 11, 11, '2026-09-11 03:00:00.000', NULL, 'ACTIVE'),
(12, 12, 12, '2026-09-12 03:00:00.000', NULL, 'ACTIVE'),
(13, 13, 13, '2026-09-13 03:00:00.000', NULL, 'ACTIVE'),
(14, 14, 14, '2026-09-14 03:00:00.000', NULL, 'ACTIVE'),
(15, 15, 15, '2026-09-15 03:00:00.000', NULL, 'ACTIVE'),
(16, 16, 16, '2026-09-16 03:00:00.000', NULL, 'ACTIVE'),
(17, 17, 17, '2026-09-17 03:00:00.000', NULL, 'ACTIVE'),
(18, 18, 18, '2026-09-18 03:00:00.000', NULL, 'ACTIVE'),
(19, 19, 19, '2026-09-19 03:00:00.000', NULL, 'ACTIVE'),
(20, 20, 20, '2026-09-20 03:00:00.000', NULL, 'ACTIVE'),
(21, 21, 1,  '2026-10-05 01:00:00.000', NULL, 'ACTIVE'),
(22, 22, 2,  '2026-10-06 02:00:00.000', NULL, 'ACTIVE'),
(23, 23, 3,  '2026-10-07 03:00:00.000', NULL, 'ACTIVE'),
(24, 24, 4,  '2026-10-08 04:00:00.000', NULL, 'ACTIVE'),
(25, 21, 5,  '2026-09-10 01:00:00.000', '2026-10-05 00:00:00.000', 'ENDED'),
(26, 22, 6,  '2026-09-11 02:00:00.000', '2026-10-06 00:00:00.000', 'ENDED');

-- ---------------------------------------------------------------------
-- member_account 余额账户（20 条）
-- balance/version 与下方流水逐笔对账一致；15 冻结、16 已销户（余额 0）。
-- ---------------------------------------------------------------------
INSERT INTO member_account (id, user_id, balance, frozen_amount, version, status) VALUES
(1,  1,  155.00,  0.00, 3, 'ACTIVE'),
(2,  2,  240.00,  0.00, 3, 'ACTIVE'),
(3,  3,  115.00,  0.00, 3, 'ACTIVE'),
(4,  4,  410.00,  0.00, 3, 'ACTIVE'),
(5,  5,  198.00,  0.00, 3, 'ACTIVE'),
(6,  6,  137.00,  0.00, 3, 'ACTIVE'),
(7,  7,  305.00, 20.00, 2, 'ACTIVE'),
(8,  8,  154.00,  0.00, 2, 'ACTIVE'),
(9,  9,  240.00, 50.00, 2, 'ACTIVE'),
(10, 10, 192.00,  0.00, 2, 'ACTIVE'),
(11, 11, 135.00,  0.00, 2, 'ACTIVE'),
(12, 12, 270.00,  0.00, 2, 'ACTIVE'),
(13, 13, 150.00,  0.00, 2, 'ACTIVE'),
(14, 14, 335.00,  0.00, 2, 'ACTIVE'),
(15, 15, 500.00,  0.00, 1, 'FROZEN'),
(16, 16,   0.00,  0.00, 2, 'CLOSED'),
(17, 17, 120.00,  0.00, 1, 'ACTIVE'),
(18, 18, 260.00,  0.00, 1, 'ACTIVE'),
(19, 19, 140.00,  0.00, 1, 'ACTIVE'),
(20, 20, 380.00,  0.00, 1, 'ACTIVE');

-- ---------------------------------------------------------------------
-- account_transaction 余额流水（41 条）
-- 每账户余额链连续，末笔 balance_after = member_account.balance；
-- 订单 9001–9010 为余额支付，退款 9201–9206 冲回原订单月。
-- ---------------------------------------------------------------------
INSERT INTO account_transaction (id, account_id, biz_type, idempotency_key, amount, balance_after, order_id, payment_id, payment_refund_id, external_txn_no, remark, created_at) VALUES
(1,  1,  'RECHARGE', 'rc-0001',   200.00, 200.00, NULL, NULL, NULL, 'WX-SEED-0001', NULL, '2026-10-01 01:00:00.000'),
(2,  1,  'PAYMENT',  'pay-9001',  -60.00, 140.00, 9001, 9101, NULL, NULL, NULL, '2026-11-02 03:00:00.000'),
(3,  1,  'REFUND',   'rf-9201',    15.00, 155.00, 9001, 9101, 9201, NULL, NULL, '2026-11-04 06:00:00.000'),
(4,  2,  'RECHARGE', 'rc-0002',   300.00, 300.00, NULL, NULL, NULL, 'WX-SEED-0002', NULL, '2026-10-01 02:00:00.000'),
(5,  2,  'PAYMENT',  'pay-9002',  -80.00, 220.00, 9002, 9102, NULL, NULL, NULL, '2026-11-02 04:00:00.000'),
(6,  2,  'REFUND',   'rf-9202',    20.00, 240.00, 9002, 9102, 9202, NULL, NULL, '2026-11-04 07:00:00.000'),
(7,  3,  'RECHARGE', 'rc-0003',   150.00, 150.00, NULL, NULL, NULL, 'WX-SEED-0003', NULL, '2026-10-01 03:00:00.000'),
(8,  3,  'PAYMENT',  'pay-9003',  -45.00, 105.00, 9003, 9103, NULL, NULL, NULL, '2026-11-02 05:00:00.000'),
(9,  3,  'REFUND',   'rf-9203',    10.00, 115.00, 9003, 9103, 9203, NULL, NULL, '2026-11-04 08:00:00.000'),
(10, 4,  'RECHARGE', 'rc-0004',   500.00, 500.00, NULL, NULL, NULL, 'WX-SEED-0004', NULL, '2026-10-02 01:00:00.000'),
(11, 4,  'PAYMENT',  'pay-9004', -120.00, 380.00, 9004, 9104, NULL, NULL, NULL, '2026-11-03 01:00:00.000'),
(12, 4,  'REFUND',   'rf-9204',    30.00, 410.00, 9004, 9104, 9204, NULL, NULL, '2026-11-05 01:00:00.000'),
(13, 5,  'RECHARGE', 'rc-0005',   250.00, 250.00, NULL, NULL, NULL, 'WX-SEED-0005', NULL, '2026-10-02 02:00:00.000'),
(14, 5,  'PAYMENT',  'pay-9005',  -70.00, 180.00, 9005, 9105, NULL, NULL, NULL, '2026-11-03 02:00:00.000'),
(15, 5,  'REFUND',   'rf-9205',    18.00, 198.00, 9005, 9105, 9205, NULL, NULL, '2026-11-05 02:00:00.000'),
(16, 6,  'RECHARGE', 'rc-0006',   180.00, 180.00, NULL, NULL, NULL, 'WX-SEED-0006', NULL, '2026-10-02 03:00:00.000'),
(17, 6,  'PAYMENT',  'pay-9006',  -55.00, 125.00, 9006, 9106, NULL, NULL, NULL, '2026-11-03 03:00:00.000'),
(18, 6,  'REFUND',   'rf-9206',    12.00, 137.00, 9006, 9106, 9206, NULL, NULL, '2026-11-05 03:00:00.000'),
(19, 7,  'RECHARGE', 'rc-0007',   400.00, 400.00, NULL, NULL, NULL, 'WX-SEED-0007', NULL, '2026-10-03 01:00:00.000'),
(20, 7,  'PAYMENT',  'pay-9007',  -95.00, 305.00, 9007, 9107, NULL, NULL, NULL, '2026-11-03 04:00:00.000'),
(21, 8,  'RECHARGE', 'rc-0008',   220.00, 220.00, NULL, NULL, NULL, 'WX-SEED-0008', NULL, '2026-10-03 02:00:00.000'),
(22, 8,  'PAYMENT',  'pay-9008',  -66.00, 154.00, 9008, 9108, NULL, NULL, NULL, '2026-11-03 05:00:00.000'),
(23, 9,  'RECHARGE', 'rc-0009',   350.00, 350.00, NULL, NULL, NULL, 'WX-SEED-0009', NULL, '2026-10-03 03:00:00.000'),
(24, 9,  'PAYMENT',  'pay-9009', -110.00, 240.00, 9009, 9109, NULL, NULL, NULL, '2026-11-03 06:00:00.000'),
(25, 10, 'RECHARGE', 'rc-0010',   280.00, 280.00, NULL, NULL, NULL, 'WX-SEED-0010', NULL, '2026-10-04 01:00:00.000'),
(26, 10, 'PAYMENT',  'pay-9010',  -88.00, 192.00, 9010, 9110, NULL, NULL, NULL, '2026-11-03 07:00:00.000'),
(27, 11, 'RECHARGE', 'rc-0011',   160.00, 160.00, NULL, NULL, NULL, 'WX-SEED-0011', NULL, '2026-10-04 02:00:00.000'),
(28, 11, 'ADJUST',   'adj-0011',  -25.00, 135.00, NULL, NULL, NULL, NULL, '客服补偿扣回', '2026-11-06 01:00:00.000'),
(29, 12, 'RECHARGE', 'rc-0012',   240.00, 240.00, NULL, NULL, NULL, 'WX-SEED-0012', NULL, '2026-10-04 03:00:00.000'),
(30, 12, 'ADJUST',   'adj-0012',   30.00, 270.00, NULL, NULL, NULL, NULL, '活动奖励补发', '2026-11-06 02:00:00.000'),
(31, 13, 'RECHARGE', 'rc-0013',   190.00, 190.00, NULL, NULL, NULL, 'WX-SEED-0013', NULL, '2026-10-05 01:00:00.000'),
(32, 13, 'ADJUST',   'adj-0013',  -40.00, 150.00, NULL, NULL, NULL, NULL, '异常订单人工冲正', '2026-11-06 03:00:00.000'),
(33, 14, 'RECHARGE', 'rc-0014',   320.00, 320.00, NULL, NULL, NULL, 'WX-SEED-0014', NULL, '2026-10-05 02:00:00.000'),
(34, 14, 'ADJUST',   'adj-0014',   15.00, 335.00, NULL, NULL, NULL, NULL, '充值赠送', '2026-11-06 04:00:00.000'),
(35, 15, 'RECHARGE', 'rc-0015',   500.00, 500.00, NULL, NULL, NULL, 'WX-SEED-0015', NULL, '2026-10-05 03:00:00.000'),
(36, 16, 'RECHARGE', 'rc-0016',   100.00, 100.00, NULL, NULL, NULL, 'WX-SEED-0016', NULL, '2026-10-06 01:00:00.000'),
(37, 16, 'ADJUST',   'adj-0016', -100.00,   0.00, NULL, NULL, NULL, NULL, '销户余额清零', '2026-11-07 01:00:00.000'),
(38, 17, 'RECHARGE', 'rc-0017',   120.00, 120.00, NULL, NULL, NULL, 'WX-SEED-0017', NULL, '2026-10-06 02:00:00.000'),
(39, 18, 'RECHARGE', 'rc-0018',   260.00, 260.00, NULL, NULL, NULL, 'WX-SEED-0018', NULL, '2026-10-06 03:00:00.000'),
(40, 19, 'RECHARGE', 'rc-0019',   140.00, 140.00, NULL, NULL, NULL, 'WX-SEED-0019', NULL, '2026-10-07 01:00:00.000'),
(41, 20, 'RECHARGE', 'rc-0020',   380.00, 380.00, NULL, NULL, NULL, 'WX-SEED-0020', NULL, '2026-10-07 02:00:00.000');

-- ---------------------------------------------------------------------
-- coupon_activity 优惠活动（20 条）
-- issued_count 与下方发券明细逐活动对账一致；13/14 为草稿未发放。
-- ---------------------------------------------------------------------
INSERT INTO coupon_activity (id, activity_name, face_value, threshold_amount, applicable_station_id, target_member_level, target_fleet_id, target_user_id, target_rule, valid_from, valid_to, total_quota, issued_count, redeem_rule, status, created_by) VALUES
(1,  '新用户立减券',     10.00,  30.00, NULL, NULL,   NULL, NULL, '新注册会员均可领取',       '2026-09-30 16:00:00.000', '2026-12-31 16:00:00.000', 1000, 6, '每单限用一张，不与其他券叠加', 'ACTIVE',  41),
(2,  '黄金会员专享券',   20.00,  80.00, NULL, 'GOLD', NULL, NULL, '黄金等级会员专享',         '2026-10-31 16:00:00.000', '2026-11-30 16:00:00.000',  500, 3, '满 80 元可用',               'ACTIVE',  41),
(3,  '场站1开业酬宾',    15.00,  50.00, 1,    NULL,   NULL, NULL, '场站 1 开业活动',          '2026-10-31 16:00:00.000', '2026-12-15 16:00:00.000',  300, 3, '仅限场站 1 使用',            'ACTIVE',  43),
(4,  '场站2夜间充电券',   8.00,  20.00, 2,    NULL,   NULL, NULL, '场站 2 夜间谷段引导',      '2026-10-31 16:00:00.000', '2026-12-31 16:00:00.000',  800, 3, '仅限场站 2 使用',            'ACTIVE',  43),
(5,  '车队1专属券',      25.00, 100.00, NULL, NULL,   1,    NULL, '绿程物流车队专属',         '2026-10-14 16:00:00.000', '2026-12-31 16:00:00.000',  200, 1, '满 100 元可用',              'ACTIVE',  41),
(6,  '定向会员1回馈券',  12.00,  40.00, NULL, NULL,   NULL, 1,    '会员 1 定向回馈',          '2026-10-31 16:00:00.000', '2026-12-31 16:00:00.000',   50, 1, '满 40 元可用',               'ACTIVE',  43),
(7,  '铂金会员礼遇',     30.00, 120.00, NULL, 'PLATINUM', NULL, NULL, '铂金等级会员礼遇',     '2026-10-31 16:00:00.000', '2027-01-31 16:00:00.000',  100, 2, '满 120 元可用',              'ACTIVE',  41),
(8,  '白银会员升级券',   10.00,  35.00, NULL, 'SILVER', NULL, NULL, '白银等级会员升级激励',   '2026-10-31 16:00:00.000', '2026-12-31 16:00:00.000',  400, 3, '满 35 元可用',               'ACTIVE',  41),
(9,  '全场通用小额券',    5.00,   0.00, NULL, NULL,   NULL, NULL, '无门槛通用券',             '2026-08-31 16:00:00.000', '2026-12-31 16:00:00.000', 2000, 6, '无门槛，每单限一张',         'ACTIVE',  43),
(10, '双11充电狂欢券',   11.00,  11.00, NULL, NULL,   NULL, NULL, '双 11 限时活动',           '2026-10-31 16:00:00.000', '2026-11-11 16:00:00.000', 1111, 3, '满 11 元可用',               'ENDED',   41),
(11, '场站3周末券',      10.00,  30.00, 3,    NULL,   NULL, NULL, '场站 3 周末引流',          '2026-10-31 16:00:00.000', '2026-12-31 16:00:00.000',  600, 2, '仅限场站 3 使用',            'PAUSED',  43),
(12, '车队2月度券',      20.00,  80.00, NULL, NULL,   2,    NULL, '京城出租集团月度补贴',     '2026-10-31 16:00:00.000', '2026-11-30 16:00:00.000',  150, 1, '满 80 元可用',               'ACTIVE',  41),
(13, '双12预热券',       10.00,  30.00, NULL, NULL,   NULL, NULL, '双 12 预热，待发布',       '2026-11-30 16:00:00.000', '2026-12-31 16:00:00.000',  100, 0, '满 30 元可用',               'DRAFT',   41),
(14, '元旦迎新券',       15.00,  50.00, NULL, NULL,   NULL, NULL, '元旦活动，待发布',         '2026-11-30 16:00:00.000', '2027-01-31 16:00:00.000',  200, 0, '满 50 元可用',               'DRAFT',   41),
(15, '秋季拉新券',        8.00,  20.00, NULL, NULL,   NULL, NULL, '秋季拉新，暂停发放',       '2026-09-30 16:00:00.000', '2026-12-31 16:00:00.000',  500, 1, '满 20 元可用',               'PAUSED',  43),
(16, '中秋充电券',        6.00,  15.00, NULL, NULL,   NULL, NULL, '中秋活动，已结束',         '2026-08-31 16:00:00.000', '2026-09-30 16:00:00.000',  300, 1, '满 15 元可用',               'ENDED',   41),
(17, '场站4合作券',      12.00,  40.00, 4,    NULL,   NULL, NULL, '场站 4 合作推广',          '2026-10-31 16:00:00.000', '2026-12-31 16:00:00.000',  250, 1, '仅限场站 4 使用',            'ACTIVE',  43),
(18, '场站5合作券',      12.00,  40.00, 5,    NULL,   NULL, NULL, '场站 5 合作推广',          '2026-10-31 16:00:00.000', '2026-12-31 16:00:00.000',  250, 1, '仅限场站 5 使用',            'ACTIVE',  43),
(19, '车队3专属券',      18.00,  60.00, NULL, NULL,   3,    NULL, '顺达网约车队专属',         '2026-10-31 16:00:00.000', '2026-12-31 16:00:00.000',  120, 1, '满 60 元可用',               'ACTIVE',  41),
(20, '老用户回归券',     10.00,  30.00, NULL, NULL,   NULL, NULL, '沉默用户唤醒',             '2026-10-31 16:00:00.000', '2026-12-31 16:00:00.000',  900, 1, '满 30 元可用',               'ACTIVE',  43);

-- ---------------------------------------------------------------------
-- coupon_issue 优惠券发放（40 条：USED 20 / UNUSED 14 / EXPIRED 4 / REVOKED 2）
-- 快照与活动一致；1–20 已核销（见核销表），状态显式写入，不依赖触发器。
-- ---------------------------------------------------------------------
INSERT INTO coupon_issue (id, activity_id, user_id, coupon_code, face_value_snapshot, threshold_snapshot, valid_from, valid_to, applicable_station_id_snapshot, target_member_level_snapshot, status, issued_at, issued_by) VALUES
(1,  1,  1,  'CPN-SEED-0001', 10.00,  30.00, '2026-09-30 16:00:00.000', '2026-12-31 16:00:00.000', NULL, NULL,     'USED',     '2026-10-02 01:00:00.000', 43),
(2,  1,  2,  'CPN-SEED-0002', 10.00,  30.00, '2026-09-30 16:00:00.000', '2026-12-31 16:00:00.000', NULL, NULL,     'USED',     '2026-10-02 02:00:00.000', 43),
(3,  1,  3,  'CPN-SEED-0003', 10.00,  30.00, '2026-09-30 16:00:00.000', '2026-12-31 16:00:00.000', NULL, NULL,     'USED',     '2026-10-02 03:00:00.000', NULL),
(4,  1,  11, 'CPN-SEED-0004', 10.00,  30.00, '2026-09-30 16:00:00.000', '2026-12-31 16:00:00.000', NULL, NULL,     'USED',     '2026-10-03 01:00:00.000', NULL),
(5,  1,  12, 'CPN-SEED-0005', 10.00,  30.00, '2026-09-30 16:00:00.000', '2026-12-31 16:00:00.000', NULL, NULL,     'USED',     '2026-10-03 02:00:00.000', NULL),
(6,  1,  13, 'CPN-SEED-0006', 10.00,  30.00, '2026-09-30 16:00:00.000', '2026-12-31 16:00:00.000', NULL, NULL,     'USED',     '2026-10-03 03:00:00.000', NULL),
(7,  2,  1,  'CPN-SEED-0007', 20.00,  80.00, '2026-10-31 16:00:00.000', '2026-11-30 16:00:00.000', NULL, 'GOLD',   'USED',     '2026-11-01 01:00:00.000', 43),
(8,  2,  5,  'CPN-SEED-0008', 20.00,  80.00, '2026-10-31 16:00:00.000', '2026-11-30 16:00:00.000', NULL, 'GOLD',   'USED',     '2026-11-01 02:00:00.000', 43),
(9,  2,  8,  'CPN-SEED-0009', 20.00,  80.00, '2026-10-31 16:00:00.000', '2026-11-30 16:00:00.000', NULL, 'GOLD',   'USED',     '2026-11-01 03:00:00.000', NULL),
(10, 3,  2,  'CPN-SEED-0010', 15.00,  50.00, '2026-10-31 16:00:00.000', '2026-12-15 16:00:00.000', 1,    NULL,     'USED',     '2026-11-02 01:00:00.000', 43),
(11, 3,  6,  'CPN-SEED-0011', 15.00,  50.00, '2026-10-31 16:00:00.000', '2026-12-15 16:00:00.000', 1,    NULL,     'USED',     '2026-11-02 02:00:00.000', NULL),
(12, 3,  14, 'CPN-SEED-0012', 15.00,  50.00, '2026-10-31 16:00:00.000', '2026-12-15 16:00:00.000', 1,    NULL,     'USED',     '2026-11-02 03:00:00.000', NULL),
(13, 4,  3,  'CPN-SEED-0013',  8.00,  20.00, '2026-10-31 16:00:00.000', '2026-12-31 16:00:00.000', 2,    NULL,     'USED',     '2026-11-03 01:00:00.000', 43),
(14, 4,  7,  'CPN-SEED-0014',  8.00,  20.00, '2026-10-31 16:00:00.000', '2026-12-31 16:00:00.000', 2,    NULL,     'USED',     '2026-11-03 02:00:00.000', NULL),
(15, 4,  15, 'CPN-SEED-0015',  8.00,  20.00, '2026-10-31 16:00:00.000', '2026-12-31 16:00:00.000', 2,    NULL,     'USED',     '2026-11-03 03:00:00.000', NULL),
(16, 5,  1,  'CPN-SEED-0016', 25.00, 100.00, '2026-10-14 16:00:00.000', '2026-12-31 16:00:00.000', NULL, NULL,     'USED',     '2026-10-20 01:00:00.000', 43),
(17, 6,  1,  'CPN-SEED-0017', 12.00,  40.00, '2026-10-31 16:00:00.000', '2026-12-31 16:00:00.000', NULL, NULL,     'USED',     '2026-11-04 01:00:00.000', 43),
(18, 7,  4,  'CPN-SEED-0018', 30.00, 120.00, '2026-10-31 16:00:00.000', '2027-01-31 16:00:00.000', NULL, 'PLATINUM','USED',    '2026-11-05 01:00:00.000', 43),
(19, 7,  10, 'CPN-SEED-0019', 30.00, 120.00, '2026-10-31 16:00:00.000', '2027-01-31 16:00:00.000', NULL, 'PLATINUM','USED',    '2026-11-05 02:00:00.000', NULL),
(20, 8,  2,  'CPN-SEED-0020', 10.00,  35.00, '2026-10-31 16:00:00.000', '2026-12-31 16:00:00.000', NULL, 'SILVER', 'USED',     '2026-11-06 01:00:00.000', 43),
(21, 8,  7,  'CPN-SEED-0021', 10.00,  35.00, '2026-10-31 16:00:00.000', '2026-12-31 16:00:00.000', NULL, 'SILVER', 'UNUSED',   '2026-11-06 02:00:00.000', NULL),
(22, 8,  12, 'CPN-SEED-0022', 10.00,  35.00, '2026-10-31 16:00:00.000', '2026-12-31 16:00:00.000', NULL, 'SILVER', 'UNUSED',   '2026-11-06 03:00:00.000', NULL),
(23, 9,  1,  'CPN-SEED-0023',  5.00,   0.00, '2026-08-31 16:00:00.000', '2026-12-31 16:00:00.000', NULL, NULL,     'UNUSED',   '2026-09-05 01:00:00.000', NULL),
(24, 9,  3,  'CPN-SEED-0024',  5.00,   0.00, '2026-08-31 16:00:00.000', '2026-12-31 16:00:00.000', NULL, NULL,     'UNUSED',   '2026-09-05 02:00:00.000', NULL),
(25, 9,  5,  'CPN-SEED-0025',  5.00,   0.00, '2026-08-31 16:00:00.000', '2026-12-31 16:00:00.000', NULL, NULL,     'UNUSED',   '2026-09-05 03:00:00.000', NULL),
(26, 9,  9,  'CPN-SEED-0026',  5.00,   0.00, '2026-08-31 16:00:00.000', '2026-12-31 16:00:00.000', NULL, NULL,     'UNUSED',   '2026-09-06 01:00:00.000', NULL),
(27, 9,  11, 'CPN-SEED-0027',  5.00,   0.00, '2026-08-31 16:00:00.000', '2026-12-31 16:00:00.000', NULL, NULL,     'UNUSED',   '2026-09-06 02:00:00.000', NULL),
(28, 9,  17, 'CPN-SEED-0028',  5.00,   0.00, '2026-08-31 16:00:00.000', '2026-12-31 16:00:00.000', NULL, NULL,     'UNUSED',   '2026-09-06 03:00:00.000', NULL),
(29, 10, 2,  'CPN-SEED-0029', 11.00,  11.00, '2026-10-31 16:00:00.000', '2026-11-11 16:00:00.000', NULL, NULL,     'EXPIRED',  '2026-11-05 01:00:00.000', NULL),
(30, 10, 8,  'CPN-SEED-0030', 11.00,  11.00, '2026-10-31 16:00:00.000', '2026-11-11 16:00:00.000', NULL, NULL,     'EXPIRED',  '2026-11-05 02:00:00.000', NULL),
(31, 10, 13, 'CPN-SEED-0031', 11.00,  11.00, '2026-10-31 16:00:00.000', '2026-11-11 16:00:00.000', NULL, NULL,     'EXPIRED',  '2026-11-05 03:00:00.000', NULL),
(32, 11, 6,  'CPN-SEED-0032', 10.00,  30.00, '2026-10-31 16:00:00.000', '2026-12-31 16:00:00.000', 3,    NULL,     'UNUSED',   '2026-11-08 01:00:00.000', 43),
(33, 11, 14, 'CPN-SEED-0033', 10.00,  30.00, '2026-10-31 16:00:00.000', '2026-12-31 16:00:00.000', 3,    NULL,     'UNUSED',   '2026-11-08 02:00:00.000', NULL),
(34, 12, 2,  'CPN-SEED-0034', 20.00,  80.00, '2026-10-31 16:00:00.000', '2026-11-30 16:00:00.000', NULL, NULL,     'UNUSED',   '2026-11-09 01:00:00.000', 43),
(35, 15, 18, 'CPN-SEED-0035',  8.00,  20.00, '2026-09-30 16:00:00.000', '2026-12-31 16:00:00.000', NULL, NULL,     'REVOKED',  '2026-10-10 01:00:00.000', 43),
(36, 16, 19, 'CPN-SEED-0036',  6.00,  15.00, '2026-08-31 16:00:00.000', '2026-09-30 16:00:00.000', NULL, NULL,     'EXPIRED',  '2026-09-10 01:00:00.000', NULL),
(37, 17, 16, 'CPN-SEED-0037', 12.00,  40.00, '2026-10-31 16:00:00.000', '2026-12-31 16:00:00.000', 4,    NULL,     'UNUSED',   '2026-11-10 01:00:00.000', 43),
(38, 18, 20, 'CPN-SEED-0038', 12.00,  40.00, '2026-10-31 16:00:00.000', '2026-12-31 16:00:00.000', 5,    NULL,     'REVOKED',  '2026-11-10 02:00:00.000', 43),
(39, 19, 3,  'CPN-SEED-0039', 18.00,  60.00, '2026-10-31 16:00:00.000', '2026-12-31 16:00:00.000', NULL, NULL,     'UNUSED',   '2026-11-11 01:00:00.000', 43),
(40, 20, 17, 'CPN-SEED-0040', 10.00,  30.00, '2026-10-31 16:00:00.000', '2026-12-31 16:00:00.000', NULL, NULL,     'UNUSED',   '2026-11-12 01:00:00.000', NULL);

-- ---------------------------------------------------------------------
-- coupon_redemption 优惠券核销（20 条，一券一单）
-- 订单 9001–9010：优惠前金额 = 余额实付 + 券抵扣（与流水一致）；
-- 订单 9011–9020：第三方支付订单，仅用券抵扣。
-- ---------------------------------------------------------------------
INSERT INTO coupon_redemption (id, issue_id, order_id, redeemed_amount, order_amount_snapshot, redeemed_at, redeemed_by) VALUES
(1,  1,  9001, 10.00,  70.00, '2026-11-02 03:30:00.000', 43),
(2,  2,  9002, 10.00,  90.00, '2026-11-02 04:30:00.000', 43),
(3,  3,  9003, 10.00,  55.00, '2026-11-02 05:30:00.000', 41),
(4,  4,  9004, 10.00, 130.00, '2026-11-03 01:30:00.000', 43),
(5,  5,  9005, 10.00,  80.00, '2026-11-03 02:30:00.000', 41),
(6,  6,  9006, 10.00,  65.00, '2026-11-03 03:30:00.000', 43),
(7,  7,  9007, 20.00, 115.00, '2026-11-10 01:00:00.000', 43),
(8,  8,  9008, 20.00,  86.00, '2026-11-10 02:00:00.000', 41),
(9,  9,  9009, 20.00, 130.00, '2026-11-10 03:00:00.000', 43),
(10, 10, 9010, 15.00, 103.00, '2026-11-03 07:30:00.000', 43),
(11, 11, 9011, 15.00,  66.00, '2026-11-04 01:00:00.000', 41),
(12, 12, 9012, 15.00,  52.00, '2026-11-04 02:00:00.000', 43),
(13, 13, 9013,  8.00,  42.00, '2026-11-04 03:00:00.000', 43),
(14, 14, 9014,  8.00,  38.00, '2026-11-04 04:00:00.000', 41),
(15, 15, 9015,  8.00,  25.00, '2026-11-04 05:00:00.000', 43),
(16, 16, 9016, 25.00, 150.00, '2026-11-05 04:00:00.000', 43),
(17, 17, 9017, 12.00,  58.00, '2026-11-05 05:00:00.000', 41),
(18, 18, 9018, 30.00, 200.00, '2026-11-06 05:00:00.000', 43),
(19, 19, 9019, 30.00, 135.00, '2026-11-06 06:00:00.000', 43),
(20, 20, 9020, 10.00,  66.00, '2026-11-07 02:00:00.000', 41);