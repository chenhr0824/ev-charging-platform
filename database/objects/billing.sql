-- =====================================================================
-- B 充电订单与计费模块（billing）数据库对象：视图 / 存储过程 / 触发器
-- 负责人：徐涛
-- 依据：docs/shared/业务接口规范.md、docs/billing/数据库设计.md
-- 日期：2026-11-18
--
-- 执行方式：在 database/init.sql（或 schema/billing.sql）之后执行，
--   种子数据前后均可；本文件不含 USE，由调用方选定数据库。
--   mysql -h127.0.0.1 -P3307 -u root --default-character-set=utf8mb4 ev_charging
-- 脚本可重复执行（视图 CREATE OR REPLACE，过程/触发器先 DROP）。
-- 只引用 B 模块自有表，不依赖 A/D 表，A/D 后端未合入前即可独立演示。
--
-- 对象清单与用途：
--   视图 v_billing_order_settlement_facts   订单结算事实（应付/已付/退款/净收/待付）
--   视图 v_billing_station_period_revenue   场站自然月分时段电量与收入
--   视图 v_billing_refund_progress          原支付维度的退款进度与剩余可退
--   视图 v_billing_rule_usage               计费规则累计使用量（段数/电量/金额）
--   过程 sp_request_refund                  申请退款：行锁 + 幂等键 + 累计退款上限校验
--   触发器 trg_payment_refund_guard         退款关键字段不可变；置成功时补齐完成时间
--                                           与渠道退款交易号
--
-- 金额口径：paid = payment_record 全部之和（该表只存成功支付）；
--   refund = payment_refund.status='SUCCEEDED' 之和；
--   remaining_payable = GREATEST(payable - paid, 0)，退款不恢复欠费。
-- =====================================================================

-- ---------------------------------------------------------------------
-- 视图 1：订单结算事实
-- 支付与退款分别预聚合，避免两表直接 JOIN 造成行数相乘。
-- ---------------------------------------------------------------------
CREATE OR REPLACE VIEW v_billing_order_settlement_facts AS
SELECT
  o.id                                   AS order_id,
  o.order_no                             AS order_no,
  o.user_id                              AS user_id,
  o.vehicle_id                           AS vehicle_id,
  o.gun_id                               AS gun_id,
  o.station_id_snapshot                  AS station_id,
  o.operator_id_snapshot                 AS operator_id,
  o.fleet_id_snapshot                    AS fleet_id,
  o.status                               AS order_status,
  o.start_time                           AS start_time,
  o.end_time                             AS end_time,
  o.energy_kwh                           AS energy_kwh,
  o.total_amount                         AS total_amount,
  o.discount_amount                      AS discount_amount,
  o.payable_amount                       AS payable_amount,
  COALESCE(p.paid_amount, 0)             AS paid_amount,
  COALESCE(r.refund_amount, 0)           AS refund_amount,
  COALESCE(p.paid_amount, 0) - COALESCE(r.refund_amount, 0) AS net_paid_amount,
  GREATEST(o.payable_amount - COALESCE(p.paid_amount, 0), 0) AS remaining_payable_amount
FROM charging_order o
LEFT JOIN (
    SELECT order_id, SUM(amount) AS paid_amount
    FROM payment_record
    GROUP BY order_id
) p ON p.order_id = o.id
LEFT JOIN (
    SELECT order_id, SUM(amount) AS refund_amount
    FROM payment_refund
    WHERE status = 'SUCCEEDED'
    GROUP BY order_id
) r ON r.order_id = o.id;

-- ---------------------------------------------------------------------
-- 视图 2：场站自然月分时段电量与收入
-- end_time 按 UTC 存储，+8 小时换算为北京时间后再取自然月；
-- 仅统计已结束订单（进行中订单无 end_time，不进入收入口径）。
-- ---------------------------------------------------------------------
CREATE OR REPLACE VIEW v_billing_station_period_revenue AS
SELECT
  o.station_id_snapshot                                        AS station_id,
  DATE_FORMAT(DATE_ADD(o.end_time, INTERVAL 8 HOUR), '%Y-%m')  AS revenue_month,
  d.time_type                                                  AS time_type,
  COUNT(DISTINCT o.id)                                         AS order_count,
  SUM(d.energy_kwh)                                            AS energy_kwh,
  SUM(d.electricity_amount)                                    AS electricity_amount,
  SUM(d.service_fee_amount)                                    AS service_fee_amount,
  SUM(d.total_amount)                                          AS total_amount
FROM charging_order o
JOIN order_billing_detail d ON d.order_id = o.id
WHERE o.end_time IS NOT NULL
GROUP BY o.station_id_snapshot,
         DATE_FORMAT(DATE_ADD(o.end_time, INTERVAL 8 HOUR), '%Y-%m'),
         d.time_type;

-- ---------------------------------------------------------------------
-- 视图 3：原支付维度的退款进度
-- 剩余可退 = 支付金额 - (SUCCEEDED + PENDING)；FAILED/CANCELLED 不占用额度。
-- ---------------------------------------------------------------------
CREATE OR REPLACE VIEW v_billing_refund_progress AS
SELECT
  p.id                                          AS payment_id,
  p.payment_no                                  AS payment_no,
  p.order_id                                    AS order_id,
  o.order_no                                    AS order_no,
  p.payment_channel                             AS payment_channel,
  p.amount                                      AS payment_amount,
  COALESCE(SUM(CASE WHEN r.status = 'SUCCEEDED' THEN r.amount ELSE 0 END), 0) AS succeeded_refund_amount,
  COALESCE(SUM(CASE WHEN r.status = 'PENDING'   THEN r.amount ELSE 0 END), 0) AS pending_refund_amount,
  GREATEST(p.amount - COALESCE(SUM(CASE WHEN r.status IN ('SUCCEEDED', 'PENDING')
                                         THEN r.amount ELSE 0 END), 0), 0)     AS refundable_amount
FROM payment_record p
JOIN charging_order o ON o.id = p.order_id
LEFT JOIN payment_refund r ON r.payment_id = p.id
GROUP BY p.id, p.payment_no, p.order_id, o.order_no, p.payment_channel, p.amount;

-- ---------------------------------------------------------------------
-- 视图 4：计费规则累计使用量
-- 未被使用的规则计费指标为 0；版本规则只统计其自身明细（明细保存 rule_id）。
-- ---------------------------------------------------------------------
CREATE OR REPLACE VIEW v_billing_rule_usage AS
SELECT
  r.id                      AS rule_id,
  r.station_id              AS station_id,
  r.time_type               AS time_type,
  tp.start_time             AS period_start,
  tp.end_time               AS period_end,
  r.version_no              AS version_no,
  r.electricity_price       AS electricity_price,
  r.service_fee_price       AS service_fee_price,
  r.service_fee_mode        AS service_fee_mode,
  r.free_minutes            AS free_minutes,
  r.minimum_amount          AS minimum_amount,
  r.effective_from          AS effective_from,
  r.effective_to            AS effective_to,
  COUNT(d.id)               AS segment_count,
  COALESCE(SUM(d.energy_kwh), 0)          AS billed_energy_kwh,
  COALESCE(SUM(d.electricity_amount), 0)  AS electricity_amount,
  COALESCE(SUM(d.service_fee_amount), 0)  AS service_fee_amount,
  COALESCE(SUM(d.total_amount), 0)        AS total_amount
FROM charging_rule r
JOIN charging_time_period tp ON tp.station_id = r.station_id AND tp.time_type = r.time_type
LEFT JOIN order_billing_detail d ON d.rule_id = r.id
GROUP BY r.id, r.station_id, r.time_type, tp.start_time, tp.end_time,
         r.version_no, r.electricity_price, r.service_fee_price,
         r.service_fee_mode, r.free_minutes, r.minimum_amount,
         r.effective_from, r.effective_to;

-- ---------------------------------------------------------------------
-- 存储过程：申请退款
-- 调用：CALL sp_request_refund(支付ID, 幂等键, 退款金额, 退款原因,
--                             @退款单号, @结果码, @结果说明);
-- 结果码：OK / DUPLICATE / NOT_FOUND / BAD_REQUEST / OVER_REFUND / ERR
--
-- 并发安全：先锁订单行、再锁原支付行（与规范锁序 order → payment 一致），
--   同一支付的并发退款在此串行化；幂等键唯一索引兜底防重复提交。
-- 金额校验：PENDING + SUCCEEDED 的累计退款不得超过原支付金额。
-- 本过程只写入 PENDING 退款单；渠道退款结果由 PaymentService 回写，
--   置为 SUCCEEDED 时由 trg_payment_refund_guard 补齐完成时间/交易号。
-- 时间口径：requested_at 使用 UTC_TIMESTAMP(3)，与库内 UTC 存储一致。
-- ---------------------------------------------------------------------
DROP PROCEDURE IF EXISTS sp_request_refund;
DELIMITER $$
CREATE PROCEDURE sp_request_refund(
  IN  p_payment_id      BIGINT UNSIGNED,
  IN  p_idempotency_key VARCHAR(80),
  IN  p_amount          DECIMAL(12, 2),
  IN  p_reason          VARCHAR(255),
  OUT p_refund_no       VARCHAR(32),
  OUT p_code            VARCHAR(32),
  OUT p_message         VARCHAR(255)
)
proc_refund: BEGIN
  DECLARE v_order_id  BIGINT UNSIGNED;
  DECLARE v_pay_amount DECIMAL(12, 2);
  DECLARE v_reserved  DECIMAL(12, 2);
  DECLARE v_existing  VARCHAR(32);
  DECLARE v_cnt       INT;

  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    ROLLBACK;
    SET p_refund_no = NULL;
    SET p_code = 'ERR';
    SET p_message = '退款申请失败，事务已回滚';
  END;

  SET p_refund_no = NULL;
  START TRANSACTION;

  IF p_idempotency_key IS NULL OR p_idempotency_key = '' THEN
    SET p_code = 'BAD_REQUEST';
    SET p_message = '幂等键不能为空';
    ROLLBACK;
    LEAVE proc_refund;
  END IF;

  IF p_amount IS NULL OR p_amount <= 0 THEN
    SET p_code = 'BAD_REQUEST';
    SET p_message = '退款金额必须大于 0';
    ROLLBACK;
    LEAVE proc_refund;
  END IF;

  SELECT COUNT(*) INTO v_cnt FROM payment_record WHERE id = p_payment_id;
  IF v_cnt = 0 THEN
    SET p_code = 'NOT_FOUND';
    SET p_message = '原支付记录不存在';
    ROLLBACK;
    LEAVE proc_refund;
  END IF;

  SELECT refund_no INTO v_existing
    FROM payment_refund
   WHERE idempotency_key = p_idempotency_key
   LIMIT 1;
  IF v_existing IS NOT NULL THEN
    COMMIT;
    SET p_refund_no = v_existing;
    SET p_code = 'DUPLICATE';
    SET p_message = '幂等键已存在，返回原退款单，未重复退款';
    LEAVE proc_refund;
  END IF;

  SELECT order_id INTO v_order_id FROM payment_record WHERE id = p_payment_id;
  SELECT id INTO v_cnt FROM charging_order WHERE id = v_order_id FOR UPDATE;

  SELECT amount INTO v_pay_amount
    FROM payment_record
   WHERE id = p_payment_id
   FOR UPDATE;

  SELECT COALESCE(SUM(amount), 0) INTO v_reserved
    FROM payment_refund
   WHERE payment_id = p_payment_id
     AND status IN ('PENDING', 'SUCCEEDED');

  IF v_reserved + p_amount > v_pay_amount THEN
    SET p_code = 'OVER_REFUND';
    SET p_message = CONCAT('累计退款 ', v_reserved + p_amount,
                           ' 超过原支付金额 ', v_pay_amount);
    ROLLBACK;
    LEAVE proc_refund;
  END IF;

  SET p_refund_no = CONCAT('REF',
        DATE_FORMAT(UTC_TIMESTAMP(3), '%Y%m%d%H%i%s'),
        SUBSTRING(REPLACE(UUID(), '-', ''), 1, 8));

  INSERT INTO payment_refund
    (refund_no, idempotency_key, order_id, payment_id, transaction_no,
     amount, status, requested_at, completed_at, reason)
  VALUES
    (p_refund_no, p_idempotency_key, v_order_id, p_payment_id, NULL,
     p_amount, 'PENDING', UTC_TIMESTAMP(3), NULL, p_reason);

  COMMIT;
  SET p_code = 'OK';
  SET p_message = '退款申请已受理';
END$$
DELIMITER ;

-- ---------------------------------------------------------------------
-- 触发器：退款记录守卫
-- 1) 退款单的支付/订单/金额一旦写入不可修改（防止绕过累计上限）；
-- 2) 状态改为 SUCCEEDED 且未填完成时间时，自动补当前 UTC 时间；
-- 3) 状态改为 SUCCEEDED 且无渠道退款交易号时，补 SIMREF-<退款单号>。
-- 状态合法性、completed_at >= requested_at 等由 CHECK 约束兜底。
-- ---------------------------------------------------------------------
DROP TRIGGER IF EXISTS trg_payment_refund_guard;
DELIMITER $$
CREATE TRIGGER trg_payment_refund_guard
BEFORE UPDATE ON payment_refund
FOR EACH ROW
BEGIN
  IF NEW.payment_id <> OLD.payment_id
     OR NEW.order_id <> OLD.order_id
     OR NEW.amount <> OLD.amount THEN
    SIGNAL SQLSTATE '45000'
      SET MESSAGE_TEXT = '退款单的支付、订单与金额不可修改';
  END IF;

  IF NEW.status = 'SUCCEEDED' AND NEW.completed_at IS NULL THEN
    SET NEW.completed_at = UTC_TIMESTAMP(3);
  END IF;

  IF NEW.status = 'SUCCEEDED' AND NEW.transaction_no IS NULL THEN
    SET NEW.transaction_no = CONCAT('SIMREF-', NEW.refund_no);
  END IF;
END$$
DELIMITER ;
