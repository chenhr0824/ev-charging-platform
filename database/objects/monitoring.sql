-- =====================================================================
-- C 设备监控与故障工单模块（monitoring）数据库对象脚本
-- 负责人：安家成
-- 依据：docs/monitoring/数据库设计.md 第 9 章（数据库对象候选）
--       docs/shared/总体数据库设计.md V1.1
-- 日期：2026-11-16
--
-- 目标版本：MySQL Community Server 8.4 LTS
-- 执行前提：已执行 database/schema/monitoring.sql 建好六张表。
-- 执行方式：mysql -u root -p -D ev_charging -e "source database/objects/monitoring.sql"
--
-- 本脚本可重复执行：视图用 CREATE OR REPLACE，存储过程与触发器先 DROP。
--
-- 说明：
-- 1. 所有视图只引用本模块六张表，不 JOIN A/D 的表，因此在 A/D 的 schema
--    尚未就位时也能独立创建和执行。
-- 2. 触发器只检查 maintenance_work_order 的状态跳转，不自动写事件；
--    业务服务和独立演示过程各自追加操作事件，避免重复记录。
-- 3. 独立 SQL 演示与 HTTP 均依赖统一账号权限表，不允许缺配置时跳过授权。
-- =====================================================================

-- 应用写业务事件，触发器只校验状态跳转，因此可与 Service 同时安装。
-- 存储过程供独立 SQL 演示使用；HTTP 流程调用 Java Service，不嵌套过程事务。
-- ---------------------------------------------------------------------
-- 一、视图（5 个）
-- ---------------------------------------------------------------------

-- 1) 未关闭告警明细：桩枪、等级、状态、响应截止与当前活动工单
CREATE OR REPLACE VIEW v_active_alarm_detail AS
SELECT
  a.id                       AS alarm_id,
  a.alarm_code,
  a.alarm_level,
  a.station_id_snapshot,
  a.pile_id,
  a.gun_id,
  a.status,
  a.occurred_at,
  a.response_deadline,
  a.acknowledged_at,
  a.escalation_level,
  a.escalated_at,
  TIMESTAMPDIFF(MINUTE, a.occurred_at, UTC_TIMESTAMP(3)) AS elapsed_minutes,
  w.id                       AS active_work_order_id,
  w.work_order_no,
  w.assignee_account_id,
  w.status                   AS work_order_status
FROM device_alarm a
LEFT JOIN maintenance_work_order w
       ON w.active_alarm_id = a.id
WHERE a.status IN ('OPEN', 'ACKNOWLEDGED', 'PROCESSING');

-- 2) 超时未响应告警：已过 response_deadline 但仍未确认
CREATE OR REPLACE VIEW v_alarm_sla_overdue AS
SELECT
  a.id          AS alarm_id,
  a.alarm_code,
  a.alarm_level,
  a.pile_id,
  a.gun_id,
  a.occurred_at,
  a.response_deadline,
  TIMESTAMPDIFF(MINUTE, a.response_deadline, UTC_TIMESTAMP(3)) AS overdue_minutes,
  a.escalation_level
FROM device_alarm a
WHERE a.status = 'OPEN'
  AND a.acknowledged_at IS NULL
  AND a.response_deadline < UTC_TIMESTAMP(3);

-- 3) 工单时间线：按工单还原派单、接单、到场、修复、复核、关闭
CREATE OR REPLACE VIEW v_work_order_timeline AS
SELECT
  e.work_order_id,
  w.work_order_no,
  w.alarm_id,
  e.event_type,
  e.from_status,
  e.to_status,
  e.actor_account_id,
  e.event_at,
  e.content
FROM work_order_event e
JOIN maintenance_work_order w ON w.id = e.work_order_id;

-- 4) 每桩最新采集：支撑离线判定与设备实时状态展示
CREATE OR REPLACE VIEW v_pile_latest_reading AS
SELECT
  x.pile_id,
  x.gun_id,
  x.collected_at,
  x.output_voltage_v,
  x.output_current_a,
  x.power_kw,
  x.module_temp_c,
  x.offline_duration_s,
  x.fault_code
FROM (
  SELECT
    r.pile_id, r.gun_id, r.collected_at,
    r.output_voltage_v, r.output_current_a, r.power_kw,
    r.module_temp_c, r.offline_duration_s, r.fault_code,
    ROW_NUMBER() OVER (PARTITION BY r.pile_id ORDER BY r.collected_at DESC, r.id DESC) AS rn
  FROM monitor_reading r
) x
WHERE x.rn = 1;

-- 5) 告警工单汇总：每个告警派了几次单、闭环几张
CREATE OR REPLACE VIEW v_alarm_work_order_summary AS
SELECT
  a.id            AS alarm_id,
  a.alarm_code,
  a.alarm_level,
  a.status        AS alarm_status,
  COUNT(w.id)     AS work_order_count,
  SUM(CASE WHEN w.status = 'CLOSED' THEN 1 ELSE 0 END) AS closed_order_count,
  SUM(CASE WHEN w.status = 'CANCELLED' THEN 1 ELSE 0 END) AS cancelled_order_count,
  MIN(w.assigned_at) AS first_assigned_at,
  MAX(w.assigned_at) AS last_assigned_at
FROM device_alarm a
LEFT JOIN maintenance_work_order w ON w.alarm_id = a.id
GROUP BY a.id, a.alarm_code, a.alarm_level, a.status;

-- ---------------------------------------------------------------------
-- 二、存储过程（3 个）
-- ---------------------------------------------------------------------

DROP PROCEDURE IF EXISTS sp_acknowledge_alarm;
DROP PROCEDURE IF EXISTS sp_assign_work_order;
DROP PROCEDURE IF EXISTS sp_start_recovery_check;

DELIMITER $$

-- 1) 确认响应告警：仅 OPEN 可确认，写首次响应时间并追加事件
CREATE PROCEDURE sp_acknowledge_alarm(
  IN  p_alarm_id         BIGINT UNSIGNED,
  IN  p_actor_account_id BIGINT UNSIGNED,
  IN  p_note             VARCHAR(500)
)
BEGIN
  DECLARE v_status VARCHAR(20) DEFAULT NULL;

  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    ROLLBACK;
    RESIGNAL;
  END;

  START TRANSACTION;

  BEGIN
    DECLARE CONTINUE HANDLER FOR NOT FOUND SET v_status = NULL;
    SELECT status INTO v_status
      FROM device_alarm
     WHERE id = p_alarm_id
       FOR UPDATE;
  END;

  IF v_status IS NULL THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '告警不存在';
  END IF;

  IF v_status <> 'OPEN' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '只有 OPEN 状态的告警可以确认响应';
  END IF;

  UPDATE device_alarm
     SET status          = 'ACKNOWLEDGED',
         acknowledged_at = UTC_TIMESTAMP(3)
   WHERE id = p_alarm_id;

  INSERT INTO alarm_event (alarm_id, event_type, actor_account_id, event_at, content)
  VALUES (p_alarm_id, 'ACKNOWLEDGED', p_actor_account_id, UTC_TIMESTAMP(3), p_note);

  COMMIT;
END$$

-- 2) 派发维修工单：校验告警状态、活动工单唯一性、受派人员角色
CREATE PROCEDURE sp_assign_work_order(
  IN  p_alarm_id            BIGINT UNSIGNED,
  IN  p_assignee_account_id BIGINT UNSIGNED,
  IN  p_operator_account_id BIGINT UNSIGNED,
  IN  p_work_order_no       VARCHAR(32),
  OUT p_work_order_id       BIGINT UNSIGNED
)
BEGIN
  DECLARE v_alarm_status   VARCHAR(20) DEFAULT NULL;
  DECLARE v_active_count   INT DEFAULT 0;
  DECLARE v_role_ok        INT DEFAULT 0;

  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    ROLLBACK;
    RESIGNAL;
  END;

  START TRANSACTION;

  BEGIN
    DECLARE CONTINUE HANDLER FOR NOT FOUND SET v_alarm_status = NULL;
    SELECT status INTO v_alarm_status
      FROM device_alarm
     WHERE id = p_alarm_id
       FOR UPDATE;
  END;

  IF v_alarm_status IS NULL THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '告警不存在';
  END IF;

  IF v_alarm_status IN ('RECOVERED', 'CLOSED') THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '已恢复或已关闭的告警不能派单';
  END IF;

  SELECT COUNT(*) INTO v_active_count
    FROM maintenance_work_order
   WHERE active_alarm_id = p_alarm_id;

  IF v_active_count > 0 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '该告警已存在活动工单，不能重复派单';
  END IF;

  -- 统一库已经具备 D 的账号权限表，缺失配置时不能降级放行。
  SELECT COUNT(*) INTO v_role_ok FROM sys_user_role ur
    JOIN sys_role r ON r.id=ur.role_id AND r.status='ACTIVE'
    JOIN sys_account a ON a.id=ur.account_id AND a.status='ACTIVE'
    WHERE ur.account_id=p_operator_account_id
      AND r.role_code IN ('OPS','OPS_ENGINEER','ADMIN','PLATFORM_ADMIN');
  IF v_role_ok=0 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='派单人需要有效的 OPS 或 ADMIN 角色';
  END IF;
  SELECT COUNT(*) INTO v_role_ok FROM sys_account
    WHERE id=p_assignee_account_id AND status='ACTIVE' AND account_type='STAFF';
  IF v_role_ok=0 THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='受派人必须是有效后台账号';
  END IF;

  INSERT INTO maintenance_work_order
    (work_order_no, alarm_id, assignee_account_id, assigned_at, status)
  VALUES
    (p_work_order_no, p_alarm_id, p_assignee_account_id, UTC_TIMESTAMP(3), 'ASSIGNED');

  SET p_work_order_id = LAST_INSERT_ID();

  INSERT INTO work_order_event
    (work_order_id, event_type, from_status, to_status, actor_account_id, event_at, content)
  VALUES
    (p_work_order_id, 'CREATED', NULL, 'ASSIGNED', p_operator_account_id, UTC_TIMESTAMP(3), '创建工单并派单');

  -- 有活动工单即视为处理中；首次派单顺带补记响应时间
  UPDATE device_alarm
     SET acknowledged_at = COALESCE(acknowledged_at, UTC_TIMESTAMP(3)),
         status          = 'PROCESSING'
   WHERE id = p_alarm_id
     AND status IN ('OPEN', 'ACKNOWLEDGED');

  COMMIT;
END$$


-- ---------------------------------------------------------------------
-- sp_start_recovery_check：工单复核通过后开始恢复观察
--   校验告警处于 PROCESSING，写入观察起点，追加 RECOVERY_CHECK_STARTED 事件
-- ---------------------------------------------------------------------
CREATE PROCEDURE sp_start_recovery_check(
  IN  p_alarm_id         BIGINT UNSIGNED,
  IN  p_actor_account_id BIGINT UNSIGNED
)
BEGIN
  DECLARE v_status    VARCHAR(20) DEFAULT NULL;
  DECLARE v_check_min INT DEFAULT NULL;

  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    ROLLBACK;
    RESIGNAL;
  END;

  START TRANSACTION;

  BEGIN
    DECLARE CONTINUE HANDLER FOR NOT FOUND SET v_status = NULL;
    SELECT status, recovery_check_minutes INTO v_status, v_check_min
      FROM device_alarm
     WHERE id = p_alarm_id
       FOR UPDATE;
  END;

  IF v_status IS NULL THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '告警不存在';
  END IF;

  IF v_status <> 'PROCESSING' THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '只有 PROCESSING 状态的告警可以开始恢复观察';
  END IF;

  IF NOT EXISTS (SELECT 1 FROM maintenance_work_order WHERE alarm_id=p_alarm_id AND status='VERIFIED') THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='工单尚未复核，不能开始观察';
  END IF;

  UPDATE device_alarm
     SET recovery_check_started_at = UTC_TIMESTAMP(3)
   WHERE id = p_alarm_id;

  INSERT INTO alarm_event (alarm_id, event_type, actor_account_id, event_at, content)
  VALUES (p_alarm_id, 'RECOVERY_CHECK_STARTED', p_actor_account_id, UTC_TIMESTAMP(3),
          CONCAT('工单复核通过，开始 ', v_check_min, ' 分钟恢复观察'));

  COMMIT;
END$$

DELIMITER ;

-- ---------------------------------------------------------------------
-- 三、触发器（1 个）
-- ---------------------------------------------------------------------

DROP TRIGGER IF EXISTS trg_work_order_status_event;
DROP TRIGGER IF EXISTS trg_work_order_transition_guard;
DELIMITER $$
-- 数据库兜底：禁止跳步；事件由应用写入，保留真实操作人和说明。
CREATE TRIGGER trg_work_order_transition_guard
BEFORE UPDATE ON maintenance_work_order
FOR EACH ROW
BEGIN
  IF NEW.status <> OLD.status AND NOT (
       (OLD.status = 'ASSIGNED' AND NEW.status = 'ACCEPTED')
    OR (OLD.status = 'ACCEPTED' AND NEW.status = 'ARRIVED')
    OR (OLD.status = 'ARRIVED' AND NEW.status = 'REPAIRED')
    OR (OLD.status = 'REPAIRED' AND NEW.status = 'VERIFIED')
    OR (OLD.status = 'VERIFIED' AND NEW.status = 'CLOSED')
    OR (OLD.status IN ('ASSIGNED','ACCEPTED','ARRIVED','REPAIRED','VERIFIED') AND NEW.status = 'CANCELLED')
  ) THEN
    SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = '工单状态不能跳步或修改终态';
  END IF;
END$$
DELIMITER ;

-- =====================================================================
-- 对象清单
--   视图   v_active_alarm_detail / v_alarm_sla_overdue / v_work_order_timeline
--          v_pile_latest_reading / v_alarm_work_order_summary
--   过程   sp_acknowledge_alarm / sp_assign_work_order / sp_start_recovery_check
--   触发器 trg_work_order_transition_guard
-- =====================================================================
