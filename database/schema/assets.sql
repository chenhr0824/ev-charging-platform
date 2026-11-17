
-- ============================================================
-- A模块：场站与充电设施（assets）
-- 项目：新能源汽车充电桩运营服务平台
--
-- 数据库：ev_charging
-- 存储引擎：InnoDB
-- 字符集：utf8mb4
-- 排序规则：utf8mb4_0900_ai_ci
-- 时间标准：UTC
--
-- 执行要求：
-- 1. 先执行 database/init.sql 创建并选择 ev_charging
-- 2. 再执行本文件
-- 3. 本文件只负责A模块建表及模块内部外键
-- 4. D模块sys_account跨模块外键留待统一整合
--
-- 建表顺序：
-- operator
-- station
-- charging_pile
-- charging_gun
-- pile_status_history
-- gun_status_history
-- pile_acceptance
-- asset_change_request
-- ============================================================


-- 设置数据库会话时区为UTC
SET time_zone = '+00:00';


-- ============================================================
-- 1. 运营商表 operator
-- 一行代表一个运营商
-- ============================================================

CREATE TABLE IF NOT EXISTS `operator` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT
        COMMENT '运营商内部标识',

    `operator_code` VARCHAR(32) NOT NULL
        COMMENT '运营商业务编号，应用层统一大写',

    `operator_name` VARCHAR(100) NOT NULL
        COMMENT '运营商名称',

    `contact_name` VARCHAR(50) NULL
        COMMENT '联系人姓名',

    `contact_phone_cipher` VARBINARY(256) NULL
        COMMENT '联系电话密文，由应用层加密',

    `contact_phone_mask` VARCHAR(32) NULL
        COMMENT '联系电话脱敏展示值',

    `address` VARCHAR(255) NULL
        COMMENT '联系地址',

    `enabled` TINYINT NOT NULL DEFAULT 0
        COMMENT '管理状态：0停用，1启用',

    `remark` VARCHAR(500) NULL
        COMMENT '补充说明',

    `created_at` DATETIME(3) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(3)
        COMMENT '创建时间，UTC',

    `updated_at` DATETIME(3) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3)
        COMMENT '最后更新时间，UTC',

    PRIMARY KEY (`id`),

    CONSTRAINT `uk_operator_code`
        UNIQUE (`operator_code`),

    CONSTRAINT `chk_operator_code_not_blank`
        CHECK (CHAR_LENGTH(TRIM(`operator_code`)) > 0),

    CONSTRAINT `chk_operator_name_not_blank`
        CHECK (CHAR_LENGTH(TRIM(`operator_name`)) > 0),

    CONSTRAINT `chk_operator_enabled`
        CHECK (`enabled` IN (0, 1)),

    CONSTRAINT `chk_operator_phone_pair`
        CHECK (
            (`contact_phone_cipher` IS NULL
             AND `contact_phone_mask` IS NULL)
            OR
            (`contact_phone_cipher` IS NOT NULL
             AND `contact_phone_mask` IS NOT NULL)
        )
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '运营商档案';


-- ============================================================
-- 2. 场站表 station
-- 一行代表一个充电场站，每个场站属于一个运营商
-- ============================================================

CREATE TABLE IF NOT EXISTS `station` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT
        COMMENT '场站内部标识',

    `station_code` VARCHAR(32) NOT NULL
        COMMENT '场站业务编号，应用层统一大写',

    `operator_id` BIGINT UNSIGNED NOT NULL
        COMMENT '所属运营商ID',

    `station_name` VARCHAR(100) NOT NULL
        COMMENT '场站名称',

    `address` VARCHAR(255) NOT NULL
        COMMENT '详细地址',

    `longitude` DECIMAL(10,7) NOT NULL
        COMMENT '经度',

    `latitude` DECIMAL(10,7) NOT NULL
        COMMENT '纬度',

    `parking_spaces` INT NOT NULL
        COMMENT '场站车位总数',

    `business_hours` VARCHAR(255) NOT NULL
        COMMENT '营业时间说明，仅用于展示',

    `parking_fee_standard` VARCHAR(500) NOT NULL
        COMMENT '停车费标准，仅用于展示',

    `status` VARCHAR(20) NOT NULL DEFAULT 'PREPARING'
        COMMENT 'PREPARING筹备，OPERATING运营，SUSPENDED暂停，RETIRED退役',

    `contact_phone_cipher` VARBINARY(256) NULL
        COMMENT '联系电话密文',

    `contact_phone_mask` VARCHAR(32) NULL
        COMMENT '联系电话脱敏值',

    `remark` VARCHAR(500) NULL
        COMMENT '补充说明',

    `created_at` DATETIME(3) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(3)
        COMMENT '创建时间，UTC',

    `updated_at` DATETIME(3) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3)
        COMMENT '最后更新时间，UTC',

    PRIMARY KEY (`id`),

    CONSTRAINT `uk_station_code`
        UNIQUE (`station_code`),

    INDEX `idx_station_operator_status` (`operator_id`, `status`),

    CONSTRAINT `fk_station_operator`
        FOREIGN KEY (`operator_id`)
        REFERENCES `operator` (`id`)
        ON DELETE RESTRICT ON UPDATE RESTRICT,

    CONSTRAINT `chk_station_code`
        CHECK (CHAR_LENGTH(TRIM(`station_code`)) > 0),

    CONSTRAINT `chk_station_name`
        CHECK (CHAR_LENGTH(TRIM(`station_name`)) > 0),

    CONSTRAINT `chk_station_address`
        CHECK (CHAR_LENGTH(TRIM(`address`)) > 0),

    CONSTRAINT `chk_station_longitude`
        CHECK (`longitude` BETWEEN -180 AND 180),

    CONSTRAINT `chk_station_latitude`
        CHECK (`latitude` BETWEEN -90 AND 90),

    CONSTRAINT `chk_station_parking_spaces`
        CHECK (`parking_spaces` >= 0),

    CONSTRAINT `chk_station_business_hours`
        CHECK (CHAR_LENGTH(TRIM(`business_hours`)) > 0),

    CONSTRAINT `chk_station_parking_fee`
        CHECK (CHAR_LENGTH(TRIM(`parking_fee_standard`)) > 0),

    CONSTRAINT `chk_station_status`
        CHECK (`status` IN (
            'PREPARING', 'OPERATING', 'SUSPENDED', 'RETIRED'
        )),

    CONSTRAINT `chk_station_phone_pair`
        CHECK (
            (`contact_phone_cipher` IS NULL
             AND `contact_phone_mask` IS NULL)
            OR
            (`contact_phone_cipher` IS NOT NULL
             AND `contact_phone_mask` IS NOT NULL)
        )
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '充电场站档案';


-- ============================================================
-- 3. 充电桩表 charging_pile
-- 一行代表一台充电桩
-- ============================================================

CREATE TABLE IF NOT EXISTS `charging_pile` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT
        COMMENT '充电桩内部标识',

    `pile_code` VARCHAR(64) NOT NULL
        COMMENT '全局唯一桩业务编号',

    `station_id` BIGINT UNSIGNED NOT NULL
        COMMENT '所属场站ID',

    `model` VARCHAR(100) NOT NULL
        COMMENT '设备型号',

    `rated_power_kw` DECIMAL(8,2) NOT NULL
        COMMENT '整桩额定功率，kW',

    `gun_capacity` SMALLINT NOT NULL
        COMMENT '允许配置的枪接口数量',

    `communication_protocol` VARCHAR(64) NOT NULL
        COMMENT '通信协议及版本',

    `commissioned_on` DATE NULL
        COMMENT '投运日期',

    `warranty_expires_on` DATE NOT NULL
        COMMENT '质保截止日期',

    `status` VARCHAR(20) NOT NULL DEFAULT 'OFFLINE'
        COMMENT 'IDLE空闲，OCCUPIED占用，FAULT故障，OFFLINE离线',

    `last_heartbeat_at` DATETIME(3) NULL
        COMMENT '最近有效心跳接收时间，UTC',

    `monitoring_started_at` DATETIME(3) NULL
        COMMENT '本轮开始通信监控时间，UTC',

    `enabled` TINYINT NOT NULL DEFAULT 0
        COMMENT '管理状态：0停用，1启用',

    `retired_at` DATETIME(3) NULL
        COMMENT '正式退役时间，UTC',

    `version` BIGINT NOT NULL DEFAULT 0
        COMMENT '并发控制版本号，由业务原子递增',

    `remark` VARCHAR(500) NULL
        COMMENT '补充说明',

    `created_at` DATETIME(3) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(3)
        COMMENT '创建时间，UTC',

    `updated_at` DATETIME(3) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3)
        COMMENT '最后更新时间，UTC',

    PRIMARY KEY (`id`),

    CONSTRAINT `uk_pile_code`
        UNIQUE (`pile_code`),

    INDEX `idx_pile_station_status` (`station_id`, `status`),

    INDEX `idx_pile_heartbeat` (`last_heartbeat_at`, `id`),

    CONSTRAINT `fk_pile_station`
        FOREIGN KEY (`station_id`)
        REFERENCES `station` (`id`)
        ON DELETE RESTRICT ON UPDATE RESTRICT,

    CONSTRAINT `chk_pile_code`
        CHECK (CHAR_LENGTH(TRIM(`pile_code`)) > 0),

    CONSTRAINT `chk_pile_model`
        CHECK (CHAR_LENGTH(TRIM(`model`)) > 0),

    CONSTRAINT `chk_pile_power`
        CHECK (`rated_power_kw` > 0),

    CONSTRAINT `chk_pile_capacity`
        CHECK (`gun_capacity` > 0),

    CONSTRAINT `chk_pile_protocol`
        CHECK (CHAR_LENGTH(TRIM(`communication_protocol`)) > 0),

    CONSTRAINT `chk_pile_warranty`
        CHECK (
            `commissioned_on` IS NULL
            OR `warranty_expires_on` >= `commissioned_on`
        ),

    CONSTRAINT `chk_pile_status`
        CHECK (`status` IN ('IDLE', 'OCCUPIED', 'FAULT', 'OFFLINE')),

    CONSTRAINT `chk_pile_enabled`
        CHECK (`enabled` IN (0, 1)),

    CONSTRAINT `chk_pile_retired`
        CHECK (`retired_at` IS NULL OR `enabled` = 0),

    CONSTRAINT `chk_pile_version`
        CHECK (`version` >= 0)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '充电桩档案及当前状态';


-- ============================================================
-- 4. 充电枪表 charging_gun
-- 一行代表一把充电枪
-- ============================================================

CREATE TABLE IF NOT EXISTS `charging_gun` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT
        COMMENT '充电枪内部标识',

    `gun_code` VARCHAR(64) NOT NULL
        COMMENT '全局唯一枪业务编号',

    `pile_id` BIGINT UNSIGNED NOT NULL
        COMMENT '所属充电桩ID',

    `gun_no` SMALLINT NOT NULL
        COMMENT '桩内枪序号，从1开始',

    `gun_type` VARCHAR(16) NOT NULL
        COMMENT 'DC_FAST直流快充，AC_SLOW交流慢充',

    `interface_standard` VARCHAR(100) NOT NULL
        COMMENT '接口标准及版本',

    `max_power_kw` DECIMAL(8,2) NOT NULL
        COMMENT '单枪最大功率，kW',

    `status` VARCHAR(20) NOT NULL DEFAULT 'OFFLINE'
        COMMENT 'IDLE空闲，OCCUPIED占用，FAULT故障，OFFLINE离线',

    `enabled` TINYINT NOT NULL DEFAULT 0
        COMMENT '管理状态：0停用，1启用',

    `retired_at` DATETIME(3) NULL
        COMMENT '正式退役时间，UTC',

    `version` BIGINT NOT NULL DEFAULT 0
        COMMENT '并发控制版本号，由业务原子递增',

    `remark` VARCHAR(500) NULL
        COMMENT '补充说明',

    `created_at` DATETIME(3) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(3)
        COMMENT '创建时间，UTC',

    `updated_at` DATETIME(3) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3)
        COMMENT '最后更新时间，UTC',

    PRIMARY KEY (`id`),

    CONSTRAINT `uk_gun_code`
        UNIQUE (`gun_code`),

    CONSTRAINT `uk_gun_pile_no`
        UNIQUE (`pile_id`, `gun_no`),

    CONSTRAINT `fk_gun_pile`
        FOREIGN KEY (`pile_id`)
        REFERENCES `charging_pile` (`id`)
        ON DELETE RESTRICT ON UPDATE RESTRICT,

    CONSTRAINT `chk_gun_code`
        CHECK (CHAR_LENGTH(TRIM(`gun_code`)) > 0),

    CONSTRAINT `chk_gun_no`
        CHECK (`gun_no` > 0),

    CONSTRAINT `chk_gun_type`
        CHECK (`gun_type` IN ('DC_FAST', 'AC_SLOW')),

    CONSTRAINT `chk_gun_interface`
        CHECK (CHAR_LENGTH(TRIM(`interface_standard`)) > 0),

    CONSTRAINT `chk_gun_power`
        CHECK (`max_power_kw` > 0),

    CONSTRAINT `chk_gun_status`
        CHECK (`status` IN ('IDLE', 'OCCUPIED', 'FAULT', 'OFFLINE')),

    CONSTRAINT `chk_gun_enabled`
        CHECK (`enabled` IN (0, 1)),

    CONSTRAINT `chk_gun_retired`
        CHECK (`retired_at` IS NULL OR `enabled` = 0),

    CONSTRAINT `chk_gun_version`
        CHECK (`version` >= 0)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '充电枪档案及当前状态';


-- ============================================================
-- 5. 桩状态历史表 pile_status_history
-- 一行代表一次已生效的桩状态变化
-- ============================================================

CREATE TABLE IF NOT EXISTS `pile_status_history` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT
        COMMENT '历史记录ID',

    `pile_id` BIGINT UNSIGNED NOT NULL
        COMMENT '对应充电桩ID',

    `old_status` VARCHAR(20) NULL
        COMMENT '变化前状态，初始化时为空',

    `new_status` VARCHAR(20) NOT NULL
        COMMENT '变化后状态',

    `occurred_at` DATETIME(3) NOT NULL
        COMMENT '业务事件时间，UTC',

    `recorded_at` DATETIME(3) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(3)
        COMMENT '入库时间，UTC',

    `source_module` VARCHAR(32) NOT NULL
        COMMENT '来源模块：ASSETS/BILLING/MONITORING',

    `source_event_id` VARCHAR(64) NOT NULL
        COMMENT '逻辑事件标识，重试不变',

    `reason` VARCHAR(255) NOT NULL
        COMMENT '状态变化原因',

    `actor_account_id` BIGINT UNSIGNED NULL
        COMMENT '人工操作账号ID，待关联D模块sys_account；系统事件为空',

    PRIMARY KEY (`id`),

    CONSTRAINT `uk_pile_history_event`
        UNIQUE (`source_module`, `source_event_id`, `pile_id`),

    INDEX `idx_pile_history_time`
        (`pile_id`, `occurred_at`, `id`),

    INDEX `idx_pile_history_actor`
        (`actor_account_id`),

    CONSTRAINT `fk_pile_history_pile`
        FOREIGN KEY (`pile_id`)
        REFERENCES `charging_pile` (`id`)
        ON DELETE RESTRICT ON UPDATE RESTRICT,

    CONSTRAINT `chk_pile_history_old`
        CHECK (
            `old_status` IS NULL
            OR `old_status` IN ('IDLE', 'OCCUPIED', 'FAULT', 'OFFLINE')
        ),

    CONSTRAINT `chk_pile_history_new`
        CHECK (`new_status` IN ('IDLE', 'OCCUPIED', 'FAULT', 'OFFLINE')),

    CONSTRAINT `chk_pile_history_changed`
        CHECK (`old_status` IS NULL OR `old_status` <> `new_status`),

    CONSTRAINT `chk_pile_history_source`
        CHECK (`source_module` IN ('ASSETS', 'BILLING', 'MONITORING')),

    CONSTRAINT `chk_pile_history_event`
        CHECK (CHAR_LENGTH(TRIM(`source_event_id`)) > 0),

    CONSTRAINT `chk_pile_history_reason`
        CHECK (CHAR_LENGTH(TRIM(`reason`)) > 0)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '充电桩状态变化历史';


-- ============================================================
-- 6. 枪状态历史表 gun_status_history
-- 一行代表一次已生效的枪状态变化
-- ============================================================

CREATE TABLE IF NOT EXISTS `gun_status_history` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT
        COMMENT '历史记录ID',

    `gun_id` BIGINT UNSIGNED NOT NULL
        COMMENT '对应充电枪ID',

    `old_status` VARCHAR(20) NULL
        COMMENT '变化前状态，初始化时为空',

    `new_status` VARCHAR(20) NOT NULL
        COMMENT '变化后状态',

    `occurred_at` DATETIME(3) NOT NULL
        COMMENT '业务事件时间，UTC',

    `recorded_at` DATETIME(3) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(3)
        COMMENT '入库时间，UTC',

    `source_module` VARCHAR(32) NOT NULL
        COMMENT '来源模块：ASSETS/BILLING/MONITORING',

    `source_event_id` VARCHAR(64) NOT NULL
        COMMENT '逻辑事件标识，重试不变',

    `reason` VARCHAR(255) NOT NULL
        COMMENT '状态变化原因',

    `actor_account_id` BIGINT UNSIGNED NULL
        COMMENT '人工操作账号ID，待关联D模块sys_account；系统事件为空',

    PRIMARY KEY (`id`),

    CONSTRAINT `uk_gun_history_event`
        UNIQUE (`source_module`, `source_event_id`, `gun_id`),

    INDEX `idx_gun_history_time`
        (`gun_id`, `occurred_at`, `id`),

    INDEX `idx_gun_history_actor`
        (`actor_account_id`),

    CONSTRAINT `fk_gun_history_gun`
        FOREIGN KEY (`gun_id`)
        REFERENCES `charging_gun` (`id`)
        ON DELETE RESTRICT ON UPDATE RESTRICT,

    CONSTRAINT `chk_gun_history_old`
        CHECK (
            `old_status` IS NULL
            OR `old_status` IN ('IDLE', 'OCCUPIED', 'FAULT', 'OFFLINE')
        ),

    CONSTRAINT `chk_gun_history_new`
        CHECK (`new_status` IN ('IDLE', 'OCCUPIED', 'FAULT', 'OFFLINE')),

    CONSTRAINT `chk_gun_history_changed`
        CHECK (`old_status` IS NULL OR `old_status` <> `new_status`),

    CONSTRAINT `chk_gun_history_source`
        CHECK (`source_module` IN ('ASSETS', 'BILLING', 'MONITORING')),

    CONSTRAINT `chk_gun_history_event`
        CHECK (CHAR_LENGTH(TRIM(`source_event_id`)) > 0),

    CONSTRAINT `chk_gun_history_reason`
        CHECK (CHAR_LENGTH(TRIM(`reason`)) > 0)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '充电枪状态变化历史';


-- ============================================================
-- 7. 设备联调验收记录表 pile_acceptance
-- 一行代表一次充电桩及其配置枪的验收
-- ============================================================

CREATE TABLE IF NOT EXISTS `pile_acceptance` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT
        COMMENT '验收记录ID',

    `pile_id` BIGINT UNSIGNED NOT NULL
        COMMENT '被验收充电桩ID',

    `protocol_test_result` VARCHAR(16) NOT NULL
        COMMENT '协议联调结果：PASS/FAIL',

    `protocol_tested_at` DATETIME(3) NOT NULL
        COMMENT '协议联调完成时间，UTC',

    `acceptance_result` VARCHAR(16) NOT NULL
        COMMENT '整体验收结果：PASS/FAIL',

    `config_snapshot` JSON NOT NULL
        COMMENT '当次设备及枪配置快照，不保存密码密钥',

    `inspector_account_id` BIGINT UNSIGNED NOT NULL
        COMMENT '验收人账号ID，待关联D模块sys_account',

    `accepted_at` DATETIME(3) NOT NULL
        COMMENT '实际验收时间，UTC',

    `notes` VARCHAR(1000) NOT NULL
        COMMENT '核对项目、结果及失败原因',

    `created_at` DATETIME(3) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(3)
        COMMENT '入库时间，UTC',

    PRIMARY KEY (`id`),

    INDEX `idx_acceptance_pile_time`
        (`pile_id`, `accepted_at`, `id`),

    INDEX `idx_acceptance_inspector`
        (`inspector_account_id`),

    CONSTRAINT `fk_acceptance_pile`
        FOREIGN KEY (`pile_id`)
        REFERENCES `charging_pile` (`id`)
        ON DELETE RESTRICT ON UPDATE RESTRICT,

    CONSTRAINT `chk_acceptance_protocol`
        CHECK (`protocol_test_result` IN ('PASS', 'FAIL')),

    CONSTRAINT `chk_acceptance_result`
        CHECK (`acceptance_result` IN ('PASS', 'FAIL')),

    CONSTRAINT `chk_acceptance_pass`
        CHECK (
            `acceptance_result` <> 'PASS'
            OR `protocol_test_result` = 'PASS'
        ),

    CONSTRAINT `chk_acceptance_time`
        CHECK (`protocol_tested_at` <= `accepted_at`),

    CONSTRAINT `chk_acceptance_notes`
        CHECK (CHAR_LENGTH(TRIM(`notes`)) > 0)
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '设备协议联调及现场验收记录';


-- ============================================================
-- 8. 设施档案变更申请表 asset_change_request
-- 一行代表对一个场站、桩或枪的变更申请
-- ============================================================

CREATE TABLE IF NOT EXISTS `asset_change_request` (
    `id` BIGINT UNSIGNED NOT NULL AUTO_INCREMENT
        COMMENT '变更申请ID',

    `station_id` BIGINT UNSIGNED NULL
        COMMENT '目标场站，与桩ID、枪ID三选一',

    `pile_id` BIGINT UNSIGNED NULL
        COMMENT '目标充电桩，与场站ID、枪ID三选一',

    `gun_id` BIGINT UNSIGNED NULL
        COMMENT '目标充电枪，与场站ID、桩ID三选一',

    `change_type` VARCHAR(20) NOT NULL
        COMMENT 'MODIFY/RETROFIT/MIGRATE/RETIRE/DISABLE/ENABLE',

    `before_data` JSON NOT NULL
        COMMENT '提交时受影响字段的原值快照',

    `requested_data` JSON NOT NULL
        COMMENT '申请的新值，由业务校验后应用',

    `reason` VARCHAR(500) NOT NULL
        COMMENT '申请原因及现场核对说明',

    `applicant_account_id` BIGINT UNSIGNED NOT NULL
        COMMENT '申请人账号ID，待关联D模块sys_account',

    `submitted_at` DATETIME(3) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(3)
        COMMENT '提交时间，UTC',

    `status` VARCHAR(20) NOT NULL DEFAULT 'PENDING'
        COMMENT 'PENDING待审核，REJECTED拒绝，APPLIED已生效',

    `reviewer_account_id` BIGINT UNSIGNED NULL
        COMMENT '审核人账号ID，待关联D模块sys_account',

    `reviewed_at` DATETIME(3) NULL
        COMMENT '审核时间，UTC',

    `review_comment` VARCHAR(500) NULL
        COMMENT '审核说明，拒绝时必填',

    `applied_at` DATETIME(3) NULL
        COMMENT '变更生效时间，UTC',

    `updated_at` DATETIME(3) NOT NULL
        DEFAULT CURRENT_TIMESTAMP(3)
        ON UPDATE CURRENT_TIMESTAMP(3)
        COMMENT '最后更新时间，UTC',

    PRIMARY KEY (`id`),

    INDEX `idx_change_station` (`station_id`),

    INDEX `idx_change_pile` (`pile_id`),

    INDEX `idx_change_gun` (`gun_id`),

    INDEX `idx_change_status_time`
        (`status`, `submitted_at`, `id`),

    INDEX `idx_change_applicant` (`applicant_account_id`),

    INDEX `idx_change_reviewer` (`reviewer_account_id`),

    CONSTRAINT `fk_change_station`
        FOREIGN KEY (`station_id`)
        REFERENCES `station` (`id`)
        ON DELETE RESTRICT ON UPDATE RESTRICT,

    CONSTRAINT `fk_change_pile`
        FOREIGN KEY (`pile_id`)
        REFERENCES `charging_pile` (`id`)
        ON DELETE RESTRICT ON UPDATE RESTRICT,

    CONSTRAINT `fk_change_gun`
        FOREIGN KEY (`gun_id`)
        REFERENCES `charging_gun` (`id`)
        ON DELETE RESTRICT ON UPDATE RESTRICT,

    -- 三个目标必须恰好填写一个
    CONSTRAINT `chk_change_one_target`
        CHECK (
            (`station_id` IS NOT NULL)
            + (`pile_id` IS NOT NULL)
            + (`gun_id` IS NOT NULL) = 1
        ),

    CONSTRAINT `chk_change_type`
        CHECK (`change_type` IN (
            'MODIFY', 'RETROFIT', 'MIGRATE',
            'RETIRE', 'DISABLE', 'ENABLE'
        )),

    CONSTRAINT `chk_change_reason`
        CHECK (CHAR_LENGTH(TRIM(`reason`)) > 0),

    CONSTRAINT `chk_change_status`
        CHECK (`status` IN ('PENDING', 'REJECTED', 'APPLIED')),

    -- 申请人与审核人不能是同一个人
    CONSTRAINT `chk_change_different_accounts`
        CHECK (
            `reviewer_account_id` IS NULL
            OR `reviewer_account_id` <> `applicant_account_id`
        ),

    -- 状态与审核字段必须相互匹配
    CONSTRAINT `chk_change_review_fields`
        CHECK (
            (
                `status` = 'PENDING'
                AND `reviewer_account_id` IS NULL
                AND `reviewed_at` IS NULL
                AND `applied_at` IS NULL
            )
            OR
            (
                `status` = 'REJECTED'
                AND `reviewer_account_id` IS NOT NULL
                AND `reviewed_at` IS NOT NULL
                AND `review_comment` IS NOT NULL
                AND CHAR_LENGTH(TRIM(`review_comment`)) > 0
                AND `applied_at` IS NULL
            )
            OR
            (
                `status` = 'APPLIED'
                AND `reviewer_account_id` IS NOT NULL
                AND `reviewed_at` IS NOT NULL
                AND `applied_at` IS NOT NULL
            )
        ),

    CONSTRAINT `chk_change_review_time`
        CHECK (
            `reviewed_at` IS NULL
            OR `reviewed_at` >= `submitted_at`
        ),

    CONSTRAINT `chk_change_apply_time`
        CHECK (
            `applied_at` IS NULL
            OR (
                `reviewed_at` IS NOT NULL
                AND `applied_at` >= `reviewed_at`
            )
        )
) ENGINE = InnoDB
  DEFAULT CHARSET = utf8mb4
  COLLATE = utf8mb4_0900_ai_ci
  COMMENT = '设施档案变更申请及审核记录';


-- ============================================================
-- 9. 执行结果检查
-- 应返回A模块8张数据表
-- ============================================================

SELECT
    TABLE_NAME AS `表名`,
    TABLE_COMMENT AS `说明`
FROM information_schema.TABLES
WHERE TABLE_SCHEMA = DATABASE()
  AND TABLE_TYPE = 'BASE TABLE'
  AND TABLE_NAME IN (
      'operator',
      'station',
      'charging_pile',
      'charging_gun',
      'pile_status_history',
      'gun_status_history',
      'pile_acceptance',
      'asset_change_request'
  )
ORDER BY TABLE_NAME;


-- ============================================================
-- 10. A模块内部外键检查
-- ============================================================

SELECT
    TABLE_NAME AS `当前表`,
    COLUMN_NAME AS `外键字段`,
    REFERENCED_TABLE_NAME AS `引用表`,
    REFERENCED_COLUMN_NAME AS `引用字段`,
    CONSTRAINT_NAME AS `约束名称`
FROM information_schema.KEY_COLUMN_USAGE
WHERE TABLE_SCHEMA = DATABASE()
  AND REFERENCED_TABLE_NAME IS NOT NULL
  AND TABLE_NAME IN (
      'station',
      'charging_pile',
      'charging_gun',
      'pile_status_history',
      'gun_status_history',
      'pile_acceptance',
      'asset_change_request'
  )
ORDER BY TABLE_NAME, CONSTRAINT_NAME;


-- ============================================================
-- A模块建表脚本结束
-- ============================================================
