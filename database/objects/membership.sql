-- =====================================================================
-- D 用户与会员运营模块（membership）数据库对象：视图 / 存储过程 / 触发器
-- 负责人：刘澈
-- 依据：docs/membership/数据库设计.md V1.1 §8 候选清单
-- 日期：2026-11-16
--
-- 执行方式：在 schema/membership.sql 之后执行（种子数据前后均可）。
-- 本文件只引用 D 模块表，A/B 表合入前即可独立创建；
-- v_account_transaction_detail 的订单号（order_no）关联待 B 表合入后扩展。
-- 脚本可重复执行（视图 OR REPLACE，过程/触发器先 DROP）。
--
-- 对象清单与用途：
--   视图 v_member_account_summary        会员余额总览（脱敏手机号、等级、余额、账户状态）
--   视图 v_vehicle_current_owner         车辆当前归属（脱敏车牌、归属会员、绑定时间）
--   视图 v_user_coupon_wallet            用户券包（可用/已用/过期/撤回券及活动信息）
--   视图 v_coupon_activity_redemption_rate 活动发放量、核销量与核销率（含计数器对账）
--   视图 v_account_transaction_detail    余额流水明细（账户归属会员、关联订单/支付/退款）
--   过程 sp_redeem_coupon                优惠券核销：行锁 + 状态/有效期/门槛/场站校验，
--                                        写入核销记录并返回抵扣金额
--   过程 sp_adjust_member_balance        余额充值/人工调整：事务内更新余额并写流水，
--                                        幂等键防重，余额不足拒绝
--   触发器 trg_coupon_redemption_mark_issue_used
--                                        核销插入后自动将券实例置为 USED
-- =====================================================================

-- ---------------------------------------------------------------------
-- 视图 1：会员余额总览
-- ---------------------------------------------------------------------
CREATE OR REPLACE VIEW v_member_account_summary AS
SELECT
  u.id              AS member_id,
  a.username        AS username,
  a.phone_mask      AS phone_mask,
  u.member_level    AS member_level,
  u.real_name_status AS real_name_status,
  u.status          AS member_status,
  f.fleet_name      AS fleet_name,
  ma.balance        AS balance,
  ma.frozen_amount  AS frozen_amount,
  ma.status         AS account_status
FROM member_user u
JOIN sys_account a ON a.id = u.account_id
LEFT JOIN fleet f ON f.id = u.fleet_id
LEFT JOIN member_account ma ON ma.user_id = u.id;

-- ---------------------------------------------------------------------
-- 视图 2：车辆当前归属（无有效绑定的车辆归属列为空）
-- ---------------------------------------------------------------------
CREATE OR REPLACE VIEW v_vehicle_current_owner AS
SELECT
  v.id                   AS vehicle_id,
  v.plate_mask           AS plate_mask,
  v.model                AS model,
  v.battery_capacity_kwh AS battery_capacity_kwh,
  v.max_charge_power_kw  AS max_charge_power_kw,
  u.id                   AS owner_member_id,
  a.username             AS owner_username,
  vb.bound_at            AS bound_at
FROM member_vehicle v
LEFT JOIN vehicle_binding vb ON vb.vehicle_id = v.id AND vb.status = 'ACTIVE'
LEFT JOIN member_user u ON u.id = vb.user_id
LEFT JOIN sys_account a ON a.id = u.account_id;

-- ---------------------------------------------------------------------
-- 视图 3：用户券包
-- ---------------------------------------------------------------------
CREATE OR REPLACE VIEW v_user_coupon_wallet AS
SELECT
  i.id                             AS issue_id,
  i.user_id                        AS member_id,
  a.username                       AS username,
  i.coupon_code                    AS coupon_code,
  act.activity_name                AS activity_name,
  i.face_value_snapshot            AS face_value,
  i.threshold_snapshot             AS threshold_amount,
  i.valid_from                     AS valid_from,
  i.valid_to                       AS valid_to,
  i.applicable_station_id_snapshot AS applicable_station_id,
  i.status                         AS coupon_status
FROM coupon_issue i
JOIN coupon_activity act ON act.id = i.activity_id
JOIN member_user u ON u.id = i.user_id
JOIN sys_account a ON a.id = u.account_id;

-- ---------------------------------------------------------------------
-- 视图 4：活动发放与核销率
-- issued_count 为受控计数器，actual_issued_count 由明细重算，二者应一致；
-- 一张券至多一条核销（issue_id 唯一），LEFT JOIN 不会放大计数。
-- ---------------------------------------------------------------------
CREATE OR REPLACE VIEW v_coupon_activity_redemption_rate AS
SELECT
  a.id                       AS activity_id,
  a.activity_name            AS activity_name,
  a.status                   AS activity_status,
  a.total_quota              AS total_quota,
  a.issued_count             AS issued_count,
  COUNT(i.id)                AS actual_issued_count,
  COUNT(r.id)                AS redeemed_count,
  ROUND(COUNT(r.id) / NULLIF(COUNT(i.id), 0) * 100, 2) AS redemption_rate_pct
FROM coupon_activity a
LEFT JOIN coupon_issue i ON i.activity_id = a.id
LEFT JOIN coupon_redemption r ON r.issue_id = i.id
GROUP BY a.id, a.activity_name, a.status, a.total_quota, a.issued_count;

-- ---------------------------------------------------------------------
-- 视图 5：余额流水明细（订单号 order_no 待 B charging_order 合入后补充）
-- ---------------------------------------------------------------------
CREATE OR REPLACE VIEW v_account_transaction_detail AS
SELECT
  t.id                AS transaction_id,
  t.account_id        AS account_id,
  ma.user_id          AS member_id,
  a.username          AS username,
  t.biz_type          AS biz_type,
  t.amount            AS amount,
  t.balance_after     AS balance_after,
  t.order_id          AS order_id,
  t.payment_id        AS payment_id,
  t.payment_refund_id AS payment_refund_id,
  t.external_txn_no   AS external_txn_no,
  t.remark            AS remark,
  t.created_at        AS created_at
FROM account_transaction t
JOIN member_account ma ON ma.id = t.account_id
JOIN member_user u ON u.id = ma.user_id
JOIN sys_account a ON a.id = u.account_id;

-- ---------------------------------------------------------------------
-- 存储过程 1：优惠券核销
-- 调用：CALL sp_redeem_coupon(券实例ID, 订单ID, 订单场站ID, 订单优惠前金额,
--                            操作账号ID, @抵扣金额, @结果码, @结果说明);
-- 结果码：OK / NOT_FOUND / NOT_UNUSED / EXPIRED / BELOW_THRESHOLD /
--         STATION_MISMATCH / ORDER_ALREADY_USED / BAD_AMOUNT / ERR
-- 并发安全：先对券实例行加 FOR UPDATE 锁，唯一约束兜底防重复核销。
-- 时间比较使用 UTC_TIMESTAMP(3)，与库内 UTC 存储口径一致。
-- ---------------------------------------------------------------------
DROP PROCEDURE IF EXISTS sp_redeem_coupon;
DELIMITER $$
CREATE PROCEDURE sp_redeem_coupon(
  IN  p_issue_id        BIGINT UNSIGNED,
  IN  p_order_id        BIGINT UNSIGNED,
  IN  p_station_id      BIGINT UNSIGNED,
  IN  p_order_amount    DECIMAL(12, 2),
  IN  p_redeemed_by     BIGINT UNSIGNED,
  OUT p_redeemed_amount DECIMAL(10, 2),
  OUT p_code            VARCHAR(32),
  OUT p_message         VARCHAR(255)
)
proc_redeem: BEGIN
  DECLARE v_status      VARCHAR(20);
  DECLARE v_face        DECIMAL(10, 2);
  DECLARE v_threshold   DECIMAL(10, 2);
  DECLARE v_valid_from  DATETIME(3);
  DECLARE v_valid_to    DATETIME(3);
  DECLARE v_station     BIGINT UNSIGNED;
  DECLARE v_cnt         INT;
  DECLARE v_now         DATETIME(3);

  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    ROLLBACK;
    SET p_code = 'ERR';
    SET p_message = '核销失败，事务已回滚';
  END;

  SET p_redeemed_amount = 0.00;
  SET v_now = UTC_TIMESTAMP(3);
  START TRANSACTION;

  SELECT COUNT(*) INTO v_cnt FROM coupon_issue WHERE id = p_issue_id;
  IF v_cnt = 0 THEN
    SET p_code = 'NOT_FOUND';
    SET p_message = '优惠券不存在';
    ROLLBACK;
    LEAVE proc_redeem;
  END IF;

  SELECT status, face_value_snapshot, threshold_snapshot, valid_from, valid_to,
         applicable_station_id_snapshot
    INTO v_status, v_face, v_threshold, v_valid_from, v_valid_to, v_station
    FROM coupon_issue
   WHERE id = p_issue_id
   FOR UPDATE;

  IF v_status <> 'UNUSED' THEN
    SET p_code = 'NOT_UNUSED';
    SET p_message = CONCAT('券当前状态为 ', v_status, '，不可核销');
    ROLLBACK;
    LEAVE proc_redeem;
  END IF;

  IF v_now < v_valid_from OR v_now >= v_valid_to THEN
    SET p_code = 'EXPIRED';
    SET p_message = '券不在有效期内';
    ROLLBACK;
    LEAVE proc_redeem;
  END IF;

  IF p_order_amount IS NULL OR p_order_amount <= 0 THEN
    SET p_code = 'BAD_AMOUNT';
    SET p_message = '订单金额必须大于 0';
    ROLLBACK;
    LEAVE proc_redeem;
  END IF;

  IF p_order_amount < v_threshold THEN
    SET p_code = 'BELOW_THRESHOLD';
    SET p_message = CONCAT('订单金额未达到使用门槛 ', v_threshold);
    ROLLBACK;
    LEAVE proc_redeem;
  END IF;

  IF v_station IS NOT NULL AND (p_station_id IS NULL OR p_station_id <> v_station) THEN
    SET p_code = 'STATION_MISMATCH';
    SET p_message = CONCAT('该券仅限场站 ', v_station, ' 使用');
    ROLLBACK;
    LEAVE proc_redeem;
  END IF;

  SELECT COUNT(*) INTO v_cnt FROM coupon_redemption WHERE order_id = p_order_id;
  IF v_cnt > 0 THEN
    SET p_code = 'ORDER_ALREADY_USED';
    SET p_message = '该订单已核销过优惠券（一单一券）';
    ROLLBACK;
    LEAVE proc_redeem;
  END IF;

  SET p_redeemed_amount = LEAST(v_face, p_order_amount);

  INSERT INTO coupon_redemption
    (issue_id, order_id, redeemed_amount, order_amount_snapshot, redeemed_at, redeemed_by)
  VALUES
    (p_issue_id, p_order_id, p_redeemed_amount, p_order_amount, v_now, p_redeemed_by);

  COMMIT;
  SET p_code = 'OK';
  SET p_message = '核销成功';
END$$
DELIMITER ;

-- ---------------------------------------------------------------------
-- 存储过程 2：余额充值 / 人工调整
-- 调用：CALL sp_adjust_member_balance(会员ID, 业务类型, 金额, 幂等键,
--              外部充值流水号, 备注, @变动后余额, @结果码, @结果说明);
-- 业务类型仅支持 RECHARGE（正数，需外部流水号）与 ADJUST（非零，需备注）；
-- PAYMENT/REFUND 由 B 的订单事务调用 D 余额服务处理，不在此开放。
-- 结果码：OK / DUPLICATE / BAD_TYPE / BAD_REQUEST / NO_ACCOUNT /
--         ACCOUNT_NOT_ACTIVE / INSUFFICIENT_BALANCE / ERR
-- 幂等：同一幂等键重复提交返回已存在流水的 balance_after，不再改余额。
-- 并发安全：账户行 FOR UPDATE 锁定后检查余额，更新与流水同事务提交。
-- ---------------------------------------------------------------------
DROP PROCEDURE IF EXISTS sp_adjust_member_balance;
DELIMITER $$
CREATE PROCEDURE sp_adjust_member_balance(
  IN  p_user_id         BIGINT UNSIGNED,
  IN  p_biz_type        VARCHAR(20),
  IN  p_amount          DECIMAL(12, 2),
  IN  p_idempotency_key VARCHAR(80),
  IN  p_external_txn_no VARCHAR(64),
  IN  p_remark          VARCHAR(255),
  OUT p_balance_after   DECIMAL(12, 2),
  OUT p_code            VARCHAR(32),
  OUT p_message         VARCHAR(255)
)
proc_balance: BEGIN
  DECLARE v_account_id  BIGINT UNSIGNED;
  DECLARE v_balance     DECIMAL(12, 2);
  DECLARE v_status      VARCHAR(20);
  DECLARE v_new_balance DECIMAL(12, 2);
  DECLARE v_existing    DECIMAL(12, 2);
  DECLARE v_ext         VARCHAR(64);
  DECLARE v_cnt         INT;

  DECLARE EXIT HANDLER FOR SQLEXCEPTION
  BEGIN
    ROLLBACK;
    SET p_code = 'ERR';
    SET p_message = '余额变动失败，事务已回滚';
  END;

  SET p_balance_after = NULL;
  START TRANSACTION;

  IF p_biz_type NOT IN ('RECHARGE', 'ADJUST') THEN
    SET p_code = 'BAD_TYPE';
    SET p_message = '仅支持 RECHARGE 或 ADJUST';
    ROLLBACK;
    LEAVE proc_balance;
  END IF;

  IF p_idempotency_key IS NULL OR p_idempotency_key = '' THEN
    SET p_code = 'BAD_REQUEST';
    SET p_message = '幂等键不能为空';
    ROLLBACK;
    LEAVE proc_balance;
  END IF;

  IF p_biz_type = 'RECHARGE' AND (p_amount <= 0 OR p_external_txn_no IS NULL OR p_external_txn_no = '') THEN
    SET p_code = 'BAD_REQUEST';
    SET p_message = '充值金额须为正数且必须携带外部支付流水号';
    ROLLBACK;
    LEAVE proc_balance;
  END IF;

  IF p_biz_type = 'ADJUST' AND (p_amount = 0 OR p_remark IS NULL OR p_remark = '') THEN
    SET p_code = 'BAD_REQUEST';
    SET p_message = '调整金额不能为 0 且必须填写备注';
    ROLLBACK;
    LEAVE proc_balance;
  END IF;

  SELECT COUNT(*) INTO v_cnt FROM account_transaction WHERE idempotency_key = p_idempotency_key;
  IF v_cnt > 0 THEN
    SELECT balance_after INTO v_existing
      FROM account_transaction
     WHERE idempotency_key = p_idempotency_key
     LIMIT 1;
    COMMIT;
    SET p_code = 'DUPLICATE';
    SET p_message = '幂等键已存在，返回原流水，未重复变动余额';
    SET p_balance_after = v_existing;
    LEAVE proc_balance;
  END IF;

  SELECT COUNT(*) INTO v_cnt FROM member_account WHERE user_id = p_user_id;
  IF v_cnt = 0 THEN
    SET p_code = 'NO_ACCOUNT';
    SET p_message = '该会员没有余额账户';
    ROLLBACK;
    LEAVE proc_balance;
  END IF;

  SELECT id, balance, status
    INTO v_account_id, v_balance, v_status
    FROM member_account
   WHERE user_id = p_user_id
   FOR UPDATE;

  IF v_status <> 'ACTIVE' THEN
    SET p_code = 'ACCOUNT_NOT_ACTIVE';
    SET p_message = CONCAT('账户状态为 ', v_status, '，禁止变动余额');
    ROLLBACK;
    LEAVE proc_balance;
  END IF;

  SET v_new_balance = v_balance + p_amount;
  IF v_new_balance < 0 THEN
    SET p_code = 'INSUFFICIENT_BALANCE';
    SET p_message = '余额不足，拒绝扣减';
    ROLLBACK;
    LEAVE proc_balance;
  END IF;

  SET v_ext = IF(p_biz_type = 'RECHARGE', p_external_txn_no, NULL);

  UPDATE member_account
     SET balance = v_new_balance,
         version = version + 1
   WHERE id = v_account_id;

  INSERT INTO account_transaction
    (account_id, biz_type, idempotency_key, amount, balance_after,
     external_txn_no, remark, created_at)
  VALUES
    (v_account_id, p_biz_type, p_idempotency_key, p_amount, v_new_balance,
     v_ext, p_remark, UTC_TIMESTAMP(3));

  COMMIT;
  SET p_code = 'OK';
  SET p_message = '余额变动成功';
  SET p_balance_after = v_new_balance;
END$$
DELIMITER ;

-- ---------------------------------------------------------------------
-- 触发器：核销成功后将券实例置为 USED
-- 核销前校验由 sp_redeem_coupon / 余额服务完成；本触发器只负责状态联动，
-- 与核销记录同事务提交，失败整体回滚。余额表不设自动拦截触发器，
-- 余额只允许通过 D 的余额 Service/存储过程修改（见设计文档 §8.3）。
-- ---------------------------------------------------------------------
DROP TRIGGER IF EXISTS trg_coupon_redemption_mark_issue_used;
DELIMITER $$
CREATE TRIGGER trg_coupon_redemption_mark_issue_used
AFTER INSERT ON coupon_redemption
FOR EACH ROW
BEGIN
  UPDATE coupon_issue SET status = 'USED' WHERE id = NEW.issue_id;
END$$
DELIMITER ;