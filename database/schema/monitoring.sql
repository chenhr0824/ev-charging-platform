-- =====================================================================
-- C 设备监控与故障工单模块（monitoring）建表脚本
-- 负责人：安家成
-- 依据：docs/monitoring/数据库设计.md（关系模式与范式判定见第 6 章）
--       docs/shared/总体数据库设计.md V1.1
-- 日期：2026-11-16
--
-- 目标版本：MySQL Community Server 8.4 LTS
-- 执行方式：先执行 database/init.sql 创建并选中 ev_charging，
--           再 SOURCE database/schema/monitoring.sql；
--           或在独立测试库中 USE 目标库后直接执行本脚本。
-- 约定：InnoDB、utf8mb4、小写下划线命名；普通表主键 id BIGINT UNSIGNED 自增；
--       时间点 DATETIME(3) 存 UTC，业务时区在应用层转换为 Asia/Shanghai；
--       枚举存英文大写代码；本模块不处理金额。
--
-- 说明：
-- 1. monitor_reading 为按月分区的运行数据表。MySQL 要求分区表的每个唯一键
--    （含主键）都包含分区列，因此主键为 (id, collected_at)，且不建外键。
-- 2. 分区已预建至 2027-12 并保留 pmax 兜底分区，避免插入未来数据时报
--    ERROR 1526。生产环境应由定时任务按月提前创建分区并归档历史分区。
-- 3. 跨模块外键（指向 A 的 station/charging_pile/charging_gun 与 D 的
--    sys_account）集中放在文件末尾并注释：需等 A、D 的 schema 就位后执行。
-- =====================================================================

-- ---------------------------------------------------------------------
-- 1. alarm_rule 告警规则
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS alarm_rule (
  id                        BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '规则ID',
  alarm_code                VARCHAR(32)     NOT NULL COMMENT '告警码，如 PILE_OFFLINE、TEMP_OVER',
  alarm_name                VARCHAR(100)    NOT NULL COMMENT '告警名称',
  alarm_level               VARCHAR(20)     NOT NULL COMMENT '告警等级：INFO/WARNING/MAJOR/CRITICAL',
  response_minutes          INT             NOT NULL COMMENT '首次响应时限（分钟）',
  offline_threshold_seconds INT             NULL     COMMENT '离线判定阈值（秒），仅 PILE_OFFLINE 使用，固定 120',
  escalate_after_minutes    INT             NOT NULL COMMENT '首次响应超时后的升级间隔（分钟）',
  recovery_check_minutes    INT             NOT NULL COMMENT '连续正常观察时长（分钟）',
  enabled                   TINYINT(1)      NOT NULL DEFAULT 1 COMMENT '1 启用，0 停用',
  description               VARCHAR(255)    NULL     COMMENT '规则说明与处理要求',
  created_at                DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
  updated_at                DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                                            ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
  PRIMARY KEY (id),
  UNIQUE KEY uk_alarm_rule_code (alarm_code),
  KEY idx_alarm_rule_level (alarm_level),
  KEY idx_alarm_rule_enabled (enabled),
  CONSTRAINT chk_alarm_rule_level    CHECK (alarm_level IN ('INFO', 'WARNING', 'MAJOR', 'CRITICAL')),
  CONSTRAINT chk_alarm_rule_response CHECK (response_minutes > 0),
  CONSTRAINT chk_alarm_rule_escalate CHECK (escalate_after_minutes > 0),
  CONSTRAINT chk_alarm_rule_recovery CHECK (recovery_check_minutes > 0),
  CONSTRAINT chk_alarm_rule_offline  CHECK (offline_threshold_seconds IS NULL OR offline_threshold_seconds > 0),
  CONSTRAINT chk_alarm_rule_enabled  CHECK (enabled IN (0, 1)),
  -- 告警码参与 active_alarm_key 的字符串拼接，禁止含分隔冒号以避免键歧义
  CONSTRAINT chk_alarm_rule_code     CHECK (alarm_code NOT LIKE '%:%')
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '告警规则';

-- ---------------------------------------------------------------------
-- 2. monitor_reading 运行数据（按月分区，无外键）
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS monitor_reading (
  id                 BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '采集记录ID',
  pile_id            BIGINT UNSIGNED NOT NULL COMMENT '充电桩ID，A 的逻辑引用，应用层校验',
  gun_id             BIGINT UNSIGNED NULL     COMMENT '充电枪ID，A 的逻辑引用；桩级采集为空',
  gun_key            BIGINT UNSIGNED GENERATED ALWAYS AS (COALESCE(gun_id, 0)) STORED
                     COMMENT '枪级幂等键，仅用于唯一索引，不作为业务字段',
  collected_at       DATETIME(3)     NOT NULL COMMENT '采集时间（UTC），分区键',
  output_voltage_v   DECIMAL(8, 2)   NULL     COMMENT '输出电压（V）',
  output_current_a   DECIMAL(8, 2)   NULL     COMMENT '输出电流（A）',
  power_kw           DECIMAL(8, 2)   NULL     COMMENT '输出功率（kW）',
  module_temp_c      DECIMAL(5, 2)   NULL     COMMENT '模块温度（℃）',
  offline_duration_s INT             NULL     COMMENT '离线时长（秒）',
  fault_code         VARCHAR(32)     NULL     COMMENT '设备故障码，正常采集为空',
  created_at         DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '入库时间（UTC）',
  PRIMARY KEY (id, collected_at, pile_id),
  UNIQUE KEY uk_reading_sample (pile_id, gun_key, collected_at),
  KEY idx_reading_pile_time (pile_id, collected_at),
  KEY idx_reading_gun_time (gun_id, collected_at),
  KEY idx_reading_fault_time (fault_code, collected_at),
  CONSTRAINT chk_reading_voltage CHECK (output_voltage_v IS NULL OR output_voltage_v >= 0),
  CONSTRAINT chk_reading_current CHECK (output_current_a IS NULL OR output_current_a >= 0),
  CONSTRAINT chk_reading_power   CHECK (power_kw IS NULL OR power_kw >= 0),
  CONSTRAINT chk_reading_temp    CHECK (module_temp_c IS NULL OR (module_temp_c >= -40 AND module_temp_c <= 150)),
  CONSTRAINT chk_reading_offline CHECK (offline_duration_s IS NULL OR offline_duration_s >= 0),
  -- 排除完全空白的采集记录
  CONSTRAINT chk_reading_not_empty CHECK (
    output_voltage_v IS NOT NULL OR output_current_a IS NOT NULL OR power_kw IS NOT NULL
    OR module_temp_c IS NOT NULL OR offline_duration_s IS NOT NULL OR fault_code IS NOT NULL
  )
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '运行数据（按月分区，每月按桩号分四个子分区）'
PARTITION BY RANGE COLUMNS (collected_at)
SUBPARTITION BY HASH(pile_id) SUBPARTITIONS 4 (
  PARTITION p202601 VALUES LESS THAN ('2026-02-01 00:00:00'),
  PARTITION p202602 VALUES LESS THAN ('2026-03-01 00:00:00'),
  PARTITION p202603 VALUES LESS THAN ('2026-04-01 00:00:00'),
  PARTITION p202604 VALUES LESS THAN ('2026-05-01 00:00:00'),
  PARTITION p202605 VALUES LESS THAN ('2026-06-01 00:00:00'),
  PARTITION p202606 VALUES LESS THAN ('2026-07-01 00:00:00'),
  PARTITION p202607 VALUES LESS THAN ('2026-08-01 00:00:00'),
  PARTITION p202608 VALUES LESS THAN ('2026-09-01 00:00:00'),
  PARTITION p202609 VALUES LESS THAN ('2026-10-01 00:00:00'),
  PARTITION p202610 VALUES LESS THAN ('2026-11-01 00:00:00'),
  PARTITION p202611 VALUES LESS THAN ('2026-12-01 00:00:00'),
  PARTITION p202612 VALUES LESS THAN ('2027-01-01 00:00:00'),
  PARTITION p202701 VALUES LESS THAN ('2027-02-01 00:00:00'),
  PARTITION p202702 VALUES LESS THAN ('2027-03-01 00:00:00'),
  PARTITION p202703 VALUES LESS THAN ('2027-04-01 00:00:00'),
  PARTITION p202704 VALUES LESS THAN ('2027-05-01 00:00:00'),
  PARTITION p202705 VALUES LESS THAN ('2027-06-01 00:00:00'),
  PARTITION p202706 VALUES LESS THAN ('2027-07-01 00:00:00'),
  PARTITION p202707 VALUES LESS THAN ('2027-08-01 00:00:00'),
  PARTITION p202708 VALUES LESS THAN ('2027-09-01 00:00:00'),
  PARTITION p202709 VALUES LESS THAN ('2027-10-01 00:00:00'),
  PARTITION p202710 VALUES LESS THAN ('2027-11-01 00:00:00'),
  PARTITION p202711 VALUES LESS THAN ('2027-12-01 00:00:00'),
  PARTITION p202712 VALUES LESS THAN ('2028-01-01 00:00:00'),
  PARTITION pmax    VALUES LESS THAN (MAXVALUE)
);

-- ---------------------------------------------------------------------
-- 3. device_alarm 设备告警
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS device_alarm (
  id                        BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '告警ID',
  alarm_code                VARCHAR(32)     NOT NULL COMMENT '告警码，生成时从规则快照',
  rule_id                   BIGINT UNSIGNED NOT NULL COMMENT '告警规则ID',
  station_id_snapshot       BIGINT UNSIGNED NOT NULL COMMENT '告警发生时的场站快照，生成时从设备归属读取',
  pile_id                   BIGINT UNSIGNED NOT NULL COMMENT '充电桩ID',
  gun_id                    BIGINT UNSIGNED NULL     COMMENT '充电枪ID；桩级告警为空',
  alarm_level               VARCHAR(20)     NOT NULL COMMENT '告警等级，生成时从规则快照',
  occurred_at               DATETIME(3)     NOT NULL COMMENT '告警发生时间（UTC）',
  response_deadline         DATETIME(3)     NOT NULL COMMENT '首次响应截止时间（UTC）',
  recovery_check_minutes    INT             NOT NULL COMMENT '恢复观察时长（分钟），生成时从规则快照',
  acknowledged_at           DATETIME(3)     NULL     COMMENT '首次响应时间（UTC）',
  recovery_check_started_at DATETIME(3)     NULL     COMMENT '恢复观察开始时间（UTC）',
  recovered_at              DATETIME(3)     NULL     COMMENT '告警恢复时间（UTC）',
  closed_at                 DATETIME(3)     NULL     COMMENT '告警关闭时间（UTC）',
  status                    VARCHAR(20)     NOT NULL COMMENT '告警状态',
  escalation_level          INT             NOT NULL DEFAULT 0 COMMENT '升级次数，每次超时升级加 1',
  escalated_at              DATETIME(3)     NULL     COMMENT '最近升级时间（UTC）',
  active_alarm_key          VARCHAR(128)    GENERATED ALWAYS AS (
                              CASE WHEN status IN ('OPEN', 'ACKNOWLEDGED', 'PROCESSING')
                                   THEN CONCAT(pile_id, ':', COALESCE(gun_id, 0), ':', alarm_code)
                                   ELSE NULL END
                            ) STORED COMMENT '活动告警唯一键，非活动状态为 NULL',
  created_at                DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
  updated_at                DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                                            ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
  PRIMARY KEY (id),
  UNIQUE KEY uk_device_alarm_active (active_alarm_key),
  KEY idx_alarm_status_level (status, alarm_level),
  KEY idx_alarm_pile_time (pile_id, occurred_at),
  KEY idx_alarm_response_deadline (status, response_deadline),
  KEY idx_alarm_gun (gun_id),
  KEY idx_alarm_station (station_id_snapshot),
  CONSTRAINT fk_alarm_rule FOREIGN KEY (rule_id) REFERENCES alarm_rule (id),
  CONSTRAINT chk_alarm_level      CHECK (alarm_level IN ('INFO', 'WARNING', 'MAJOR', 'CRITICAL')),
  CONSTRAINT chk_alarm_status     CHECK (status IN ('OPEN', 'ACKNOWLEDGED', 'PROCESSING', 'RECOVERED', 'CLOSED')),
  CONSTRAINT chk_alarm_deadline   CHECK (response_deadline > occurred_at),
  CONSTRAINT chk_alarm_recovery   CHECK (recovery_check_minutes > 0),
  CONSTRAINT chk_alarm_escalation CHECK (escalation_level >= 0),
  CONSTRAINT chk_alarm_recovered  CHECK (recovered_at IS NULL OR recovered_at > occurred_at),
  CONSTRAINT chk_alarm_recovery_start CHECK (recovery_check_started_at IS NULL OR recovery_check_started_at >= occurred_at),
  -- 状态与时间字段的一致性
  CONSTRAINT chk_alarm_state_times CHECK (
       (status IN ('OPEN', 'ACKNOWLEDGED', 'PROCESSING') AND recovered_at IS NULL AND closed_at IS NULL)
    OR (status = 'RECOVERED' AND recovered_at IS NOT NULL AND closed_at IS NULL)
    OR (status = 'CLOSED' AND recovered_at IS NOT NULL AND closed_at IS NOT NULL AND closed_at >= recovered_at)
  ),
  -- ACKNOWLEDGED 及之后状态必须已响应
  CONSTRAINT chk_alarm_ack_time CHECK (status = 'OPEN' OR acknowledged_at IS NOT NULL),
  -- 恢复观察开始时间只允许出现在 PROCESSING 及之后
  CONSTRAINT chk_alarm_recovery_start_state CHECK (
    recovery_check_started_at IS NULL OR status IN ('PROCESSING', 'RECOVERED', 'CLOSED')
  )
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '设备告警';

-- ---------------------------------------------------------------------
-- 4. alarm_event 告警事件
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS alarm_event (
  id               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '事件ID',
  alarm_id         BIGINT UNSIGNED NOT NULL COMMENT '告警ID',
  event_type       VARCHAR(32)     NOT NULL COMMENT '事件类型',
  actor_account_id BIGINT UNSIGNED NULL     COMMENT '操作账号ID，系统事件为空',
  event_at         DATETIME(3)     NOT NULL COMMENT '事件发生时间（UTC）',
  content          VARCHAR(500)    NULL     COMMENT '事件说明：升级原因、恢复说明等',
  created_at       DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '入库时间（UTC）',
  PRIMARY KEY (id),
  KEY idx_alarm_event_alarm_time (alarm_id, event_at),
  KEY idx_alarm_event_type (event_type),
  CONSTRAINT fk_alarm_event_alarm FOREIGN KEY (alarm_id) REFERENCES device_alarm (id),
  CONSTRAINT chk_alarm_event_type CHECK (
    event_type IN ('CREATED', 'ACKNOWLEDGED', 'ESCALATED', 'RECOVERY_CHECK_STARTED', 'RECOVERED', 'CLOSED', 'REMARK')
  )
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '告警事件';

-- ---------------------------------------------------------------------
-- 5. maintenance_work_order 维修工单
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS maintenance_work_order (
  id                  BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '工单ID',
  work_order_no       VARCHAR(32)     NOT NULL COMMENT '工单编号',
  alarm_id            BIGINT UNSIGNED NOT NULL COMMENT '告警ID',
  assignee_account_id BIGINT UNSIGNED NOT NULL COMMENT '维修人员账号ID，须持有 OPS_ENGINEER 角色',
  assigned_at         DATETIME(3)     NOT NULL COMMENT '派单时间（UTC）',
  accepted_at         DATETIME(3)     NULL     COMMENT '接单时间（UTC）',
  arrived_at          DATETIME(3)     NULL     COMMENT '到场时间（UTC）',
  repaired_at         DATETIME(3)     NULL     COMMENT '修复时间（UTC）',
  verified_at         DATETIME(3)     NULL     COMMENT '复核通过时间（UTC）',
  closed_at           DATETIME(3)     NULL     COMMENT '工单闭环时间（UTC）',
  replaced_parts      VARCHAR(500)    NULL     COMMENT '更换备件，多个用分隔符',
  repair_result       VARCHAR(500)    NULL     COMMENT '处理结果与复核结论',
  status              VARCHAR(20)     NOT NULL COMMENT '工单状态',
  active_alarm_id     BIGINT UNSIGNED GENERATED ALWAYS AS (
                        CASE WHEN status IN ('ASSIGNED', 'ACCEPTED', 'ARRIVED', 'REPAIRED', 'VERIFIED')
                             THEN alarm_id
                             ELSE NULL END
                      ) STORED COMMENT '活动工单唯一键，CLOSED/CANCELLED 后为 NULL',
  created_at          DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '创建时间（UTC）',
  updated_at          DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3)
                                      ON UPDATE CURRENT_TIMESTAMP(3) COMMENT '更新时间（UTC）',
  PRIMARY KEY (id),
  UNIQUE KEY uk_work_order_no (work_order_no),
  UNIQUE KEY uk_work_order_active (active_alarm_id),
  KEY idx_work_order_alarm_status (alarm_id, status),
  KEY idx_work_order_assignee_status (assignee_account_id, status),
  KEY idx_work_order_assigned_at (assigned_at),
  CONSTRAINT fk_work_order_alarm FOREIGN KEY (alarm_id) REFERENCES device_alarm (id),
  CONSTRAINT chk_work_order_no CHECK (work_order_no <> ''),
  CONSTRAINT chk_work_order_status CHECK (
    status IN ('ASSIGNED', 'ACCEPTED', 'ARRIVED', 'REPAIRED', 'VERIFIED', 'CLOSED', 'CANCELLED')
  ),
  -- 时间节点按业务顺序递增，缺失节点只允许出现在后续节点为空时
  CONSTRAINT chk_work_order_time_order CHECK (
       (accepted_at IS NULL OR accepted_at >= assigned_at)
   AND (arrived_at  IS NULL OR (accepted_at IS NOT NULL AND arrived_at  >= accepted_at))
   AND (repaired_at IS NULL OR (arrived_at  IS NOT NULL AND repaired_at >= arrived_at))
   AND (verified_at IS NULL OR (repaired_at IS NOT NULL AND verified_at >= repaired_at))
   AND (closed_at   IS NULL OR (verified_at IS NOT NULL AND closed_at   >= verified_at))
  ),
  CONSTRAINT chk_work_order_verified CHECK (status NOT IN ('VERIFIED', 'CLOSED') OR verified_at IS NOT NULL),
  CONSTRAINT chk_work_order_closed   CHECK (status <> 'CLOSED' OR closed_at IS NOT NULL)
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '维修工单';

-- ---------------------------------------------------------------------
-- 6. work_order_event 工单事件
-- ---------------------------------------------------------------------
CREATE TABLE IF NOT EXISTS work_order_event (
  id               BIGINT UNSIGNED NOT NULL AUTO_INCREMENT COMMENT '事件ID',
  work_order_id    BIGINT UNSIGNED NOT NULL COMMENT '工单ID',
  event_type       VARCHAR(32)     NOT NULL COMMENT '事件类型',
  from_status      VARCHAR(20)     NULL     COMMENT '变化前状态，首次创建为空',
  to_status        VARCHAR(20)     NULL     COMMENT '变化后状态，备注类事件可为空',
  actor_account_id BIGINT UNSIGNED NULL     COMMENT '操作账号ID，系统自动事件为空',
  event_at         DATETIME(3)     NOT NULL COMMENT '事件发生时间（UTC）',
  content          VARCHAR(500)    NULL     COMMENT '事件说明：改派原因、维修记录、复核结论等',
  created_at       DATETIME(3)     NOT NULL DEFAULT CURRENT_TIMESTAMP(3) COMMENT '入库时间（UTC）',
  PRIMARY KEY (id),
  KEY idx_work_order_event_order_time (work_order_id, event_at),
  KEY idx_work_order_event_type (event_type),
  CONSTRAINT fk_work_order_event_order FOREIGN KEY (work_order_id) REFERENCES maintenance_work_order (id),
  CONSTRAINT chk_work_order_event_type CHECK (
    event_type IN ('CREATED', 'ACCEPTED', 'ARRIVED', 'REPAIRED', 'VERIFIED', 'CLOSED', 'REASSIGNED', 'REMARK')
  )
) ENGINE = InnoDB DEFAULT CHARSET = utf8mb4 COLLATE = utf8mb4_0900_ai_ci COMMENT = '工单事件';

-- =====================================================================
-- 跨模块外键（默认注释）
--
-- 依赖：A 的 station / charging_pile / charging_gun，
--       D 的 sys_account。
-- 待 A、D 的 schema 就位后，取消下列注释并执行即可。
-- monitor_reading 不建外键：分区表不支持外键，改由应用层写入前校验。
-- =====================================================================
--
-- ALTER TABLE device_alarm
--   ADD CONSTRAINT fk_alarm_station FOREIGN KEY (station_id_snapshot) REFERENCES station (id),
--   ADD CONSTRAINT fk_alarm_pile    FOREIGN KEY (pile_id)             REFERENCES charging_pile (id),
--   ADD CONSTRAINT fk_alarm_gun     FOREIGN KEY (gun_id)              REFERENCES charging_gun (id);
--
-- ALTER TABLE alarm_event
--   ADD CONSTRAINT fk_alarm_event_actor FOREIGN KEY (actor_account_id) REFERENCES sys_account (id);
--
-- ALTER TABLE maintenance_work_order
--   ADD CONSTRAINT fk_work_order_assignee FOREIGN KEY (assignee_account_id) REFERENCES sys_account (id);
--
-- ALTER TABLE work_order_event
--   ADD CONSTRAINT fk_work_order_event_actor FOREIGN KEY (actor_account_id) REFERENCES sys_account (id);
-- =====================================================================
