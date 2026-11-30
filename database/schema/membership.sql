-- =====================================================================
-- D 用户与会员运营模块（membership）建表脚本
-- 负责人：刘澈
-- 依据：docs/membership/数据库设计.md V1.1（P0–P1 口径已确认）
--       docs/shared/总体数据库设计.md V1.1
-- 日期：2026-11-16
--
-- 执行方式：先执行 database/init.sql 创建并选中 ev_charging，
--           再 SOURCE database/schema/membership.sql；
--           或在独立测试库中 USE 目标库后直接执行本脚本。
-- 约定：InnoDB、utf8mb4、小写下划线命名；普通表主键 id BIGINT UNSIGNED 自增；
--       时间点 DATETIME(3) 存 UTC；金额 DECIMAL 单位元；枚举存英文大写代码。
-- 跨模块外键（A station、B charging_order/payment_record/payment_refund）
-- 见文件末尾说明，待 A/B 表合入后由统一初始化脚本启用。
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. sys_account 登录账号
-- ---------------------------------------------------------------------
CREATE TABLE sys_account (
  id                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '账号ID',
  username           VARCHAR(50)     NOT NULL COMMENT '登录名',
  password_hash      VARCHAR(100)    NOT NULL COMMENT 'BCrypt密码哈希，不存明文',
  account_type       VARCHAR(20)     NOT NULL COMMENT '账号类型：OWNER/FLEET/STAFF',
  phone_cipher       VARBINARY(256)  NULL COMMENT '手机号密文，应用层加密',
  phone_mask         VARCHAR(20)     NULL COMMENT '手机号脱敏值，如138****1234',
  phone_hash         CHAR(64)        NULL COMMENT '手机号HMAC-SHA-256，唯一检索用',
  status             VARCHAR(20)     NOT NULL COMMENT '账号状态：ACTIVE/DISABLED/LOCKED',
  failed_login_count INT             NOT NULL DEFAULT 0 COMMENT '连续登录失败次数，成功后清零',
  locked_until       DATETIME(3)     NULL COMMENT '临时锁定截止时间（UTC），空为未锁定',
  last_login_at      DATETIME(3)     NULL COMMENT '最近登录时间（UTC）',
  created_at         DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
  updated_at         DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
  PRIMARY KEY (id),
  UNIQUE KEY uk_sys_account_username (username),
  UNIQUE KEY uk_sys_account_phone_hash (phone_hash),
  KEY idx_sys_account_status (status),
  CONSTRAINT chk_sys_account_type CHECK (account_type IN ('OWNER', 'FLEET', 'STAFF')),
  CONSTRAINT chk_sys_account_status CHECK (status IN ('ACTIVE', 'DISABLED', 'LOCKED')),
  CONSTRAINT chk_sys_account_failed_count CHECK (failed_login_count >= 0)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '登录账号（车主/车队/后台人员）';

-- ---------------------------------------------------------------------
-- 2. sys_role 角色
-- ---------------------------------------------------------------------
CREATE TABLE sys_role (
  id          BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '角色ID',
  role_code   VARCHAR(32)     NOT NULL COMMENT '角色编码，如PLATFORM_ADMIN/OWNER',
  role_name   VARCHAR(50)     NOT NULL COMMENT '角色中文展示名',
  description VARCHAR(255)    NULL COMMENT '职责范围说明',
  status      VARCHAR(20)     NOT NULL COMMENT '角色状态：ACTIVE/DISABLED',
  created_at  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
  updated_at  DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
  PRIMARY KEY (id),
  UNIQUE KEY uk_sys_role_role_code (role_code),
  CONSTRAINT chk_sys_role_status CHECK (status IN ('ACTIVE', 'DISABLED'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '系统角色';

-- ---------------------------------------------------------------------
-- 3. sys_permission 权限点
-- ---------------------------------------------------------------------
CREATE TABLE sys_permission (
  id              BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '权限ID',
  permission_code VARCHAR(64)     NOT NULL COMMENT '权限编码，如membership:coupon:redeem',
  permission_name VARCHAR(50)     NOT NULL COMMENT '权限中文展示名',
  resource_type   VARCHAR(20)     NOT NULL COMMENT '资源类型：MENU/API/BUTTON',
  parent_id       BIGINT UNSIGNED NULL COMMENT '父权限ID，顶级为空，仅菜单参与层级',
  route_path      VARCHAR(255)    NULL COMMENT '前端路由路径，菜单资源填写',
  component_key   VARCHAR(100)    NULL COMMENT '前端组件标识，由前端白名单解析',
  sort_order      INT             NOT NULL DEFAULT 0 COMMENT '同级显示顺序',
  http_method     VARCHAR(10)     NULL COMMENT 'API请求方法，如GET/POST',
  resource_path   VARCHAR(255)    NULL COMMENT 'API路径模板，如/api/coupons/{id}',
  description     VARCHAR(255)    NULL COMMENT '授权范围说明',
  created_at      DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
  PRIMARY KEY (id),
  UNIQUE KEY uk_sys_permission_code (permission_code),
  KEY idx_sys_permission_parent_sort (parent_id, sort_order),
  KEY idx_sys_permission_type (resource_type),
  CONSTRAINT fk_sys_permission_parent FOREIGN KEY (parent_id) REFERENCES sys_permission (id),
  CONSTRAINT chk_sys_permission_type CHECK (resource_type IN ('MENU', 'API', 'BUTTON'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '权限点（菜单/接口/按钮）';

-- ---------------------------------------------------------------------
-- 4. sys_user_role 账号角色
-- ---------------------------------------------------------------------
CREATE TABLE sys_user_role (
  account_id BIGINT UNSIGNED NOT NULL COMMENT '账号ID',
  role_id    BIGINT UNSIGNED NOT NULL COMMENT '角色ID',
  created_at DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '授权时间（UTC）',
  PRIMARY KEY (account_id, role_id),
  KEY idx_sys_user_role_role (role_id),
  CONSTRAINT fk_sys_user_role_account FOREIGN KEY (account_id) REFERENCES sys_account (id),
  CONSTRAINT fk_sys_user_role_role FOREIGN KEY (role_id) REFERENCES sys_role (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '账号与角色授予关系';

-- ---------------------------------------------------------------------
-- 5. sys_role_permission 角色权限
-- ---------------------------------------------------------------------
CREATE TABLE sys_role_permission (
  role_id       BIGINT UNSIGNED NOT NULL COMMENT '角色ID',
  permission_id BIGINT UNSIGNED NOT NULL COMMENT '权限ID',
  created_at    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '授权时间（UTC）',
  PRIMARY KEY (role_id, permission_id),
  KEY idx_sys_role_permission_perm (permission_id),
  CONSTRAINT fk_sys_role_permission_role FOREIGN KEY (role_id) REFERENCES sys_role (id),
  CONSTRAINT fk_sys_role_permission_perm FOREIGN KEY (permission_id) REFERENCES sys_permission (id)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '角色与权限授予关系';

-- ---------------------------------------------------------------------
-- 6. fleet 车队
-- ---------------------------------------------------------------------
CREATE TABLE fleet (
  id                   BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '车队ID',
  account_id           BIGINT UNSIGNED NOT NULL COMMENT '车队登录账号ID',
  fleet_name           VARCHAR(100)    NOT NULL COMMENT '企业/车队展示名',
  contact_phone_cipher VARBINARY(256)  NULL COMMENT '联系电话密文，应用层加密',
  contact_phone_mask   VARCHAR(20)     NULL COMMENT '联系电话脱敏值',
  credit_limit         DECIMAL(12, 2)  NOT NULL DEFAULT 0.00 COMMENT '车队月度消费额度上限（元）',
  status               VARCHAR(20)     NOT NULL COMMENT '车队状态：ACTIVE/DISABLED',
  created_at           DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
  updated_at           DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
  PRIMARY KEY (id),
  UNIQUE KEY uk_fleet_account (account_id),
  KEY idx_fleet_status (status),
  CONSTRAINT fk_fleet_account FOREIGN KEY (account_id) REFERENCES sys_account (id),
  CONSTRAINT chk_fleet_credit_limit CHECK (credit_limit >= 0),
  CONSTRAINT chk_fleet_status CHECK (status IN ('ACTIVE', 'DISABLED'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '企业车队';

-- ---------------------------------------------------------------------
-- 7. member_user 会员档案
-- ---------------------------------------------------------------------
CREATE TABLE member_user (
  id                   BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '会员ID，B订单引用',
  account_id           BIGINT UNSIGNED NOT NULL COMMENT '登录账号ID',
  real_name_status     VARCHAR(20)     NOT NULL COMMENT '实名状态：UNVERIFIED/PENDING/VERIFIED/REJECTED',
  member_level         VARCHAR(20)     NOT NULL COMMENT '会员等级：NORMAL/SILVER/GOLD/PLATINUM',
  register_channel     VARCHAR(20)     NOT NULL COMMENT '注册渠道：APP/WEB/WECHAT/ADMIN',
  registered_at        DATETIME(3)     NOT NULL COMMENT '业务注册时间（UTC）',
  fleet_id             BIGINT UNSIGNED NULL COMMENT '当前所属车队ID，空为个人车主，不用于回算历史',
  member_monthly_limit DECIMAL(12, 2)  NULL COMMENT '成员月度消费上限（元），空为不设个人上限',
  status               VARCHAR(20)     NOT NULL COMMENT '会员状态：ACTIVE/DISABLED',
  created_at           DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
  updated_at           DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
  PRIMARY KEY (id),
  UNIQUE KEY uk_member_user_account (account_id),
  KEY idx_member_user_fleet (fleet_id),
  KEY idx_member_user_level (member_level),
  CONSTRAINT fk_member_user_account FOREIGN KEY (account_id) REFERENCES sys_account (id),
  CONSTRAINT fk_member_user_fleet FOREIGN KEY (fleet_id) REFERENCES fleet (id),
  CONSTRAINT chk_member_user_real_name CHECK (real_name_status IN ('UNVERIFIED', 'PENDING', 'VERIFIED', 'REJECTED')),
  CONSTRAINT chk_member_user_level CHECK (member_level IN ('NORMAL', 'SILVER', 'GOLD', 'PLATINUM')),
  CONSTRAINT chk_member_user_channel CHECK (register_channel IN ('APP', 'WEB', 'WECHAT', 'ADMIN')),
  CONSTRAINT chk_member_user_limit CHECK (member_monthly_limit >= 0),
  CONSTRAINT chk_member_user_status CHECK (status IN ('ACTIVE', 'DISABLED'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '车主/会员业务档案';

-- ---------------------------------------------------------------------
-- 7.1 member_identity_review 实名审核历史
--     每次审核独立留痕；核验记录编号加密保存，申请人与审核人分列。
-- ---------------------------------------------------------------------
CREATE TABLE member_identity_review (
  id                     BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '审核记录ID',
  member_id              BIGINT UNSIGNED NOT NULL COMMENT '被审核会员ID',
  reviewer_account_id    BIGINT UNSIGNED NOT NULL COMMENT '审核人账号ID',
  decision               VARCHAR(20)     NOT NULL COMMENT '审核结论：APPROVED/REJECTED',
  verification_ref_cipher VARBINARY(512) NOT NULL COMMENT '人工核验记录编号密文',
  reviewed_at            DATETIME(3)     NOT NULL COMMENT '审核时间（UTC）',
  PRIMARY KEY (id),
  KEY idx_member_identity_review_member (member_id, reviewed_at),
  KEY idx_member_identity_review_reviewer (reviewer_account_id, reviewed_at),
  CONSTRAINT fk_member_identity_review_member FOREIGN KEY (member_id) REFERENCES member_user (id),
  CONSTRAINT fk_member_identity_review_reviewer FOREIGN KEY (reviewer_account_id) REFERENCES sys_account (id),
  CONSTRAINT chk_member_identity_review_decision CHECK (decision IN ('APPROVED', 'REJECTED'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '会员实名审核历史';

-- ---------------------------------------------------------------------
-- 8. member_vehicle 车辆档案
-- ---------------------------------------------------------------------
CREATE TABLE member_vehicle (
  id                   BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '车辆ID，B订单引用',
  plate_hash           CHAR(64)        NOT NULL COMMENT '车牌HMAC-SHA-256，唯一检索用',
  plate_cipher         VARBINARY(256)  NOT NULL COMMENT '车牌密文，应用层加密，不存明文',
  plate_mask           VARCHAR(20)     NOT NULL COMMENT '车牌脱敏值，如京A****5',
  model                VARCHAR(50)     NULL COMMENT '品牌型号展示文本',
  battery_capacity_kwh DECIMAL(6, 2)   NOT NULL COMMENT '电池容量（kWh）',
  max_charge_power_kw  DECIMAL(6, 2)   NOT NULL COMMENT '最大充电功率（kW）',
  fast_charge_supported TINYINT(1)     NOT NULL COMMENT '是否支持快充：0否/1是',
  status               VARCHAR(20)     NOT NULL COMMENT '车辆状态：ACTIVE/DISABLED',
  created_at           DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
  updated_at           DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
  PRIMARY KEY (id),
  UNIQUE KEY uk_member_vehicle_plate_hash (plate_hash),
  KEY idx_member_vehicle_status (status),
  CONSTRAINT chk_member_vehicle_battery CHECK (battery_capacity_kwh > 0),
  CONSTRAINT chk_member_vehicle_power CHECK (max_charge_power_kw > 0),
  CONSTRAINT chk_member_vehicle_fast CHECK (fast_charge_supported IN (0, 1)),
  CONSTRAINT chk_member_vehicle_status CHECK (status IN ('ACTIVE', 'DISABLED'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '车辆物理档案，当前归属由绑定表表达';

-- ---------------------------------------------------------------------
-- 9. vehicle_binding 车辆绑定
--    可空生成列 + 唯一索引：一辆车同一时点至多一条 ACTIVE 绑定；
--    一个会员可绑定多辆车；历史 ENDED 绑定保留。
-- ---------------------------------------------------------------------
CREATE TABLE vehicle_binding (
  id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '绑定记录ID',
  vehicle_id        BIGINT UNSIGNED NOT NULL COMMENT '车辆ID',
  user_id           BIGINT UNSIGNED NOT NULL COMMENT '绑定会员ID',
  bound_at          DATETIME(3)     NOT NULL COMMENT '绑定开始时间（UTC），左闭区间起点',
  unbound_at        DATETIME(3)     NULL COMMENT '解绑时间（UTC），ACTIVE必空，ENDED必填',
  status            VARCHAR(20)     NOT NULL COMMENT '绑定状态：ACTIVE/ENDED',
  active_vehicle_id BIGINT UNSIGNED GENERATED ALWAYS AS (IF(status = 'ACTIVE', vehicle_id, NULL)) STORED COMMENT '有效绑定车辆ID（生成列）',
  created_at        DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
  PRIMARY KEY (id),
  UNIQUE KEY uk_vehicle_binding_active (active_vehicle_id),
  KEY idx_vehicle_binding_vehicle_status (vehicle_id, status),
  KEY idx_vehicle_binding_user_status (user_id, status),
  CONSTRAINT fk_vehicle_binding_vehicle FOREIGN KEY (vehicle_id) REFERENCES member_vehicle (id),
  CONSTRAINT fk_vehicle_binding_user FOREIGN KEY (user_id) REFERENCES member_user (id),
  CONSTRAINT chk_vehicle_binding_status CHECK (status IN ('ACTIVE', 'ENDED')),
  CONSTRAINT chk_vehicle_binding_unbound CHECK ((status = 'ACTIVE' AND unbound_at IS NULL) OR (status = 'ENDED' AND unbound_at IS NOT NULL)),
  CONSTRAINT chk_vehicle_binding_interval CHECK (unbound_at IS NULL OR unbound_at > bound_at)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '车辆归属绑定区间';

-- ---------------------------------------------------------------------
-- 10. member_account 余额账户
-- ---------------------------------------------------------------------
CREATE TABLE member_account (
  id            BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '账户ID',
  user_id       BIGINT UNSIGNED NOT NULL COMMENT '会员ID，一人一户',
  balance       DECIMAL(12, 2)  NOT NULL DEFAULT 0.00 COMMENT '可用余额（元）',
  frozen_amount DECIMAL(12, 2)  NOT NULL DEFAULT 0.00 COMMENT '冻结金额（元）',
  version       INT             NOT NULL DEFAULT 0 COMMENT '乐观锁版本，每次余额变动加1',
  status        VARCHAR(20)     NOT NULL COMMENT '账户状态：ACTIVE/FROZEN/CLOSED',
  created_at    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
  updated_at    DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
  PRIMARY KEY (id),
  UNIQUE KEY uk_member_account_user (user_id),
  KEY idx_member_account_status (status),
  CONSTRAINT fk_member_account_user FOREIGN KEY (user_id) REFERENCES member_user (id),
  CONSTRAINT chk_member_account_balance CHECK (balance >= 0),
  CONSTRAINT chk_member_account_frozen CHECK (frozen_amount >= 0),
  CONSTRAINT chk_member_account_version CHECK (version >= 0),
  CONSTRAINT chk_member_account_status CHECK (status IN ('ACTIVE', 'FROZEN', 'CLOSED'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '会员余额账户';

-- ---------------------------------------------------------------------
-- 11. account_transaction 余额流水
--     不冗余 user_id（account_id → member_account.user_id）；
--     幂等键使用二进制排序规则，保证大小写敏感的唯一防重；
--     业务类型与订单/支付/退款引用组合由余额 Service 校验，
--     CHECK 只约束同一行可表达的金额正负规则。
--     order_id/payment_id/payment_refund_id 的跨模块外键见文件末尾。
-- ---------------------------------------------------------------------
CREATE TABLE account_transaction (
  id                BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '流水ID',
  account_id        BIGINT UNSIGNED NOT NULL COMMENT '余额账户ID',
  biz_type          VARCHAR(20)     NOT NULL COMMENT '业务类型：RECHARGE/PAYMENT/REFUND/ADJUST',
  idempotency_key   VARCHAR(80) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL COMMENT '业务幂等键，全局唯一且区分大小写',
  amount            DECIMAL(12, 2)  NOT NULL COMMENT '变动金额（元），充值/退款为正，支付为负，调整可正可负',
  balance_after     DECIMAL(12, 2)  NOT NULL COMMENT '变动后余额（元），用于对账',
  order_id          BIGINT UNSIGNED NULL COMMENT '关联充电订单ID（B charging_order.id）',
  payment_id        BIGINT UNSIGNED NULL COMMENT '关联支付记录ID（B payment_record.id）',
  payment_refund_id BIGINT UNSIGNED NULL COMMENT '关联逐笔退款ID（B payment_refund.id），REFUND必填',
  external_txn_no   VARCHAR(64)     NULL COMMENT '充值外部支付流水号，RECHARGE必填且唯一',
  remark            VARCHAR(255)    NULL COMMENT '备注，人工调整必填',
  created_at        DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '发生时间（UTC）',
  PRIMARY KEY (id),
  UNIQUE KEY uk_account_tx_idempotency (idempotency_key),
  UNIQUE KEY uk_account_tx_external_txn (external_txn_no),
  UNIQUE KEY uk_account_tx_refund (payment_refund_id),
  KEY idx_account_tx_account_time (account_id, created_at),
  KEY idx_account_tx_order (order_id),
  KEY idx_account_tx_payment (payment_id),
  CONSTRAINT fk_account_tx_account FOREIGN KEY (account_id) REFERENCES member_account (id),
  CONSTRAINT chk_account_tx_biz_type CHECK (biz_type IN ('RECHARGE', 'PAYMENT', 'REFUND', 'ADJUST')),
  CONSTRAINT chk_account_tx_amount CHECK (amount <> 0),
  CONSTRAINT chk_account_tx_balance_after CHECK (balance_after >= 0),
  CONSTRAINT chk_account_tx_sign CHECK (
    (biz_type = 'RECHARGE' AND amount > 0)
    OR (biz_type = 'PAYMENT' AND amount < 0)
    OR (biz_type = 'REFUND' AND amount > 0)
    OR (biz_type = 'ADJUST' AND amount <> 0)
  )
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '余额变动流水';

-- ---------------------------------------------------------------------
-- 12. coupon_activity 优惠活动
--     issued_count 为并发限量发券的受控计数器，与发券同事务维护；
--     applicable_station_id 的跨模块外键见文件末尾。
-- ---------------------------------------------------------------------
CREATE TABLE coupon_activity (
  id                    BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '活动ID',
  activity_name         VARCHAR(100)    NOT NULL COMMENT '活动展示名',
  face_value            DECIMAL(10, 2)  NOT NULL COMMENT '券面额（元）',
  threshold_amount      DECIMAL(10, 2)  NOT NULL DEFAULT 0.00 COMMENT '使用门槛（元）',
  applicable_station_id BIGINT UNSIGNED NULL COMMENT '单场站适用ID（A station.id），空为不限场站',
  target_member_level   VARCHAR(20)     NULL COMMENT '定向会员等级，空为不限；非空项按AND组合',
  target_fleet_id       BIGINT UNSIGNED NULL COMMENT '定向车队ID，空为不限',
  target_user_id        BIGINT UNSIGNED NULL COMMENT '定向会员ID，空为不限',
  target_rule           VARCHAR(500)    NULL COMMENT '受众规则补充说明，仅展示，不作可执行条件',
  valid_from            DATETIME(3)     NOT NULL COMMENT '有效期开始（UTC），左闭区间起点',
  valid_to              DATETIME(3)     NOT NULL COMMENT '有效期结束（UTC），必须晚于开始',
  total_quota           INT             NOT NULL COMMENT '发放总量上限',
  issued_count          INT             NOT NULL DEFAULT 0 COMMENT '已发放数量，0<=issued_count<=total_quota',
  redeem_rule           VARCHAR(500)    NULL COMMENT '核销规则说明',
  status                VARCHAR(20)     NOT NULL COMMENT '活动状态：DRAFT/ACTIVE/PAUSED/ENDED',
  created_by            BIGINT UNSIGNED NOT NULL COMMENT '创建人账号ID',
  created_at            DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
  updated_at            DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
  PRIMARY KEY (id),
  KEY idx_coupon_activity_station (applicable_station_id),
  KEY idx_coupon_activity_status_valid (status, valid_from, valid_to),
  CONSTRAINT fk_coupon_activity_fleet FOREIGN KEY (target_fleet_id) REFERENCES fleet (id),
  CONSTRAINT fk_coupon_activity_user FOREIGN KEY (target_user_id) REFERENCES member_user (id),
  CONSTRAINT fk_coupon_activity_creator FOREIGN KEY (created_by) REFERENCES sys_account (id),
  CONSTRAINT chk_coupon_activity_face CHECK (face_value > 0),
  CONSTRAINT chk_coupon_activity_threshold CHECK (threshold_amount >= 0),
  CONSTRAINT chk_coupon_activity_level CHECK (target_member_level IN ('NORMAL', 'SILVER', 'GOLD', 'PLATINUM')),
  CONSTRAINT chk_coupon_activity_valid CHECK (valid_to > valid_from),
  CONSTRAINT chk_coupon_activity_quota CHECK (total_quota > 0),
  CONSTRAINT chk_coupon_activity_issued CHECK (issued_count >= 0 AND issued_count <= total_quota),
  CONSTRAINT chk_coupon_activity_status CHECK (status IN ('DRAFT', 'ACTIVE', 'PAUSED', 'ENDED'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '优惠活动/优惠券模板';

-- ---------------------------------------------------------------------
-- 13. coupon_issue 优惠券发放
--     发放时快照券面额、门槛、有效期、适用场站和定向等级；
--     applicable_station_id_snapshot 为审计快照，不设外键。
-- ---------------------------------------------------------------------
CREATE TABLE coupon_issue (
  id                             BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '优惠券实例ID',
  activity_id                    BIGINT UNSIGNED NOT NULL COMMENT '活动ID',
  user_id                        BIGINT UNSIGNED NOT NULL COMMENT '持有会员ID',
  coupon_code                    VARCHAR(32)     NOT NULL COMMENT '券码',
  face_value_snapshot            DECIMAL(10, 2)  NOT NULL COMMENT '发放时券面额（元）',
  threshold_snapshot             DECIMAL(10, 2)  NOT NULL COMMENT '发放时使用门槛（元）',
  valid_from                     DATETIME(3)     NOT NULL COMMENT '券有效期开始（UTC），发放时快照',
  valid_to                       DATETIME(3)     NOT NULL COMMENT '券有效期结束（UTC），发放时快照',
  applicable_station_id_snapshot BIGINT UNSIGNED NULL COMMENT '发放时适用场站快照，空为不限，不设外键',
  target_member_level_snapshot   VARCHAR(20)     NULL COMMENT '发放时目标等级快照，审计用',
  status                         VARCHAR(20)     NOT NULL COMMENT '券状态：UNUSED/USED/EXPIRED/REVOKED',
  issued_at                      DATETIME(3)     NOT NULL COMMENT '业务发放时间（UTC）',
  issued_by                      BIGINT UNSIGNED NULL COMMENT '发放人账号ID，系统发放可空',
  PRIMARY KEY (id),
  UNIQUE KEY uk_coupon_issue_code (coupon_code),
  KEY idx_coupon_issue_user_status_valid (user_id, status, valid_to),
  KEY idx_coupon_issue_activity (activity_id),
  CONSTRAINT fk_coupon_issue_activity FOREIGN KEY (activity_id) REFERENCES coupon_activity (id),
  CONSTRAINT fk_coupon_issue_user FOREIGN KEY (user_id) REFERENCES member_user (id),
  CONSTRAINT fk_coupon_issue_issuer FOREIGN KEY (issued_by) REFERENCES sys_account (id),
  CONSTRAINT chk_coupon_issue_face CHECK (face_value_snapshot > 0),
  CONSTRAINT chk_coupon_issue_threshold CHECK (threshold_snapshot >= 0),
  CONSTRAINT chk_coupon_issue_valid CHECK (valid_to > valid_from),
  CONSTRAINT chk_coupon_issue_level CHECK (target_member_level_snapshot IN ('NORMAL', 'SILVER', 'GOLD', 'PLATINUM')),
  CONSTRAINT chk_coupon_issue_status CHECK (status IN ('UNUSED', 'USED', 'EXPIRED', 'REVOKED'))
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '优惠券发放实例（含规则快照）';

-- ---------------------------------------------------------------------
-- 14. coupon_redemption 优惠券核销
--     issue_id、order_id 分别唯一：一券至多核销一次，一单至多用一张券；
--     order_id 的跨模块外键见文件末尾。
-- ---------------------------------------------------------------------
CREATE TABLE coupon_redemption (
  id                    BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '核销记录ID',
  issue_id              BIGINT UNSIGNED NOT NULL COMMENT '优惠券实例ID',
  order_id              BIGINT UNSIGNED NOT NULL COMMENT '充电订单ID（B charging_order.id）',
  redeemed_amount       DECIMAL(10, 2)  NOT NULL COMMENT '实际抵扣金额（元），不超过券面额与订单金额',
  order_amount_snapshot DECIMAL(12, 2)  NOT NULL COMMENT '核销时订单优惠前金额（元），门槛校验与审计用',
  redeemed_at           DATETIME(3)     NOT NULL COMMENT '业务核销时间（UTC）',
  redeemed_by           BIGINT UNSIGNED NOT NULL COMMENT '核销操作账号ID',
  PRIMARY KEY (id),
  UNIQUE KEY uk_coupon_redemption_issue (issue_id),
  UNIQUE KEY uk_coupon_redemption_order (order_id),
  CONSTRAINT fk_coupon_redemption_issue FOREIGN KEY (issue_id) REFERENCES coupon_issue (id),
  CONSTRAINT fk_coupon_redemption_redeemer FOREIGN KEY (redeemed_by) REFERENCES sys_account (id),
  CONSTRAINT chk_coupon_redemption_amount CHECK (redeemed_amount > 0),
  CONSTRAINT chk_coupon_redemption_snapshot CHECK (order_amount_snapshot >= 0),
  CONSTRAINT chk_coupon_redemption_cap CHECK (redeemed_amount <= order_amount_snapshot)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '优惠券核销记录（一券一单）';

-- =====================================================================
-- 跨模块外键（依赖 A/B 模块表，当前尚未合入，暂不执行）
-- 依据总体数据库设计 §8：跨模块外键由统一初始化脚本在 A/B 表建成后添加。
-- A 的 station 与 B 的 charging_order/payment_record/payment_refund 合入后，
-- 取消以下注释执行，或由 init.sql 统一添加同名约束：
--
-- ALTER TABLE account_transaction
--   ADD CONSTRAINT fk_account_tx_order FOREIGN KEY (order_id) REFERENCES charging_order (id),
--   ADD CONSTRAINT fk_account_tx_payment FOREIGN KEY (payment_id) REFERENCES payment_record (id),
--   ADD CONSTRAINT fk_account_tx_refund FOREIGN KEY (payment_refund_id) REFERENCES payment_refund (id);
--
-- ALTER TABLE coupon_activity
--   ADD CONSTRAINT fk_coupon_activity_station FOREIGN KEY (applicable_station_id) REFERENCES station (id);
--
-- ALTER TABLE coupon_redemption
--   ADD CONSTRAINT fk_coupon_redemption_order FOREIGN KEY (order_id) REFERENCES charging_order (id);
-- =====================================================================