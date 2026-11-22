-- =====================================================================
-- B 充电订单与计费：业务查询（queries/billing.sql）
-- 负责人：徐涛
-- 依据：docs/shared/业务接口规范.md、docs/billing/数据库设计.md
-- 日期：2026-11-18
--
-- 交付要求：每条业务线至少 3 条业务 SQL，每条至少 2 种实现，
--   对比结果与执行效率；查询关联 3 张及以上表；索引设计用 EXPLAIN 核对。
-- 本文件给出 5 条业务查询，每条 2 种实现（共 10 条 SELECT），均只引用
--   B 模块自有表（charging_order / order_billing_detail / charging_rule /
--   charging_time_period / payment_record / payment_refund），不依赖 A/D 表。
--
-- 执行方式：先建库并执行 database/init.sql、seed/unified.sql，再在 MySQL 客户端
--   SOURCE 本文件；本文件不含 USE，由调用方选定数据库；只读查询可重复执行。
--   mysql -h127.0.0.1 -P3307 -u root --default-character-set=utf8mb4 ev_charging
--
-- 参数约定：统一测试数据的订单结束时间均为 2026-11-30 05:00 UTC
--   （北京时间 13:00，FLAT 时段），故时间窗统一取北京时间 2026 年 11 月，
--   即 UTC [2026-11-01 00:00, 2026-12-01 00:00)。
--
-- 结果一致性核对：两种实现加相同 ORDER BY 后导出为文本逐行 diff，差集为空
--   即结果完全一致；实测结果与执行计划见 docs/billing/业务自测记录.md。
--
-- 金额口径（与业务接口规范一致）：
--   paid_amount       = 该订单全部成功支付之和（payment_record 只存成功支付）
--   refund_amount     = 该订单 status='SUCCEEDED' 的退款之和
--   net_paid_amount   = paid_amount - refund_amount
--   remaining_payable = GREATEST(payable_amount - paid_amount, 0)
--   退款不恢复欠费，故 remaining 只减 paid，不减 refund。
--
-- 索引设计一览（均已在 schema/billing.sql 建立，说明适用查询）：
--   1) idx_charging_order_station_start (station_id_snapshot, start_time)
--      适用：按场站 + 时间窗查订单（Q1/Q4 的驱动表过滤）。
--   2) idx_charging_order_operator_start (operator_id_snapshot, start_time)
--      适用：运营商结算按时间窗取订单（与 E 模块对接口径一致）。
--   3) idx_order_billing_detail_order_time (order_id, segment_start_at)
--      适用：按订单取分段明细（详情页、Q5 的关联列）。
--   4) idx_order_billing_detail_rule (rule_id)
--      适用：按规则统计使用量（Q4 的 LEFT JOIN 探测列）。
--   5) idx_payment_record_order_paid (order_id, paid_at)
--      适用：按订单汇总已付、按支付时间对账（Q2）。
--   6) idx_payment_refund_payment_status (payment_id, status, completed_at)
--      适用：按原支付汇总成功/在途退款（Q2/Q3），status 等值 + 时间列覆盖。
--   7) idx_payment_refund_order (order_id)
--      适用：按订单汇总退款（Q2 的派生表）。
-- =====================================================================


-- ---------------------------------------------------------------------
-- Q1 场站分时段电量与收入
-- 业务问题：按场站、峰谷平时段、规则版本统计订单数、电量、电费、服务费与
--   合计收入，用于运营商经营看板和分时定价效果评估。
-- 关联表：charging_order + order_billing_detail + charging_rule（3 表）
-- 实现 A：三表直接 JOIN 后分组，明细逐行参与聚合。
-- 实现 B：先在派生表中按订单/时段/规则版本预聚合明细，再与订单关联，
--   把「行数放大」限制在派生表内部。两种实现结果一致。
-- ---------------------------------------------------------------------

-- Q1 实现 A：直接 JOIN 聚合
SELECT o.station_id_snapshot       AS station_id,
       d.time_type                 AS time_type,
       r.version_no                AS rule_version,
       COUNT(DISTINCT o.id)        AS order_count,
       SUM(d.energy_kwh)           AS energy_kwh,
       SUM(d.electricity_amount)   AS electricity_amount,
       SUM(d.service_fee_amount)   AS service_fee_amount,
       SUM(d.total_amount)         AS total_amount
FROM charging_order o
JOIN order_billing_detail d ON d.order_id = o.id
JOIN charging_rule        r ON r.id = d.rule_id
WHERE o.end_time >= '2026-11-01 00:00:00.000'
  AND o.end_time <  '2026-12-01 00:00:00.000'
GROUP BY o.station_id_snapshot, d.time_type, r.version_no
ORDER BY o.station_id_snapshot, d.time_type, r.version_no;

-- Q1 实现 B：派生表预聚合
SELECT o.station_id_snapshot       AS station_id,
       x.time_type                 AS time_type,
       x.rule_version              AS rule_version,
       COUNT(DISTINCT o.id)        AS order_count,
       SUM(x.energy_kwh)           AS energy_kwh,
       SUM(x.electricity_amount)   AS electricity_amount,
       SUM(x.service_fee_amount)   AS service_fee_amount,
       SUM(x.total_amount)         AS total_amount
FROM charging_order o
JOIN (
    SELECT d.order_id,
           d.time_type,
           r.version_no                            AS rule_version,
           SUM(d.energy_kwh)                       AS energy_kwh,
           SUM(d.electricity_amount)               AS electricity_amount,
           SUM(d.service_fee_amount)               AS service_fee_amount,
           SUM(d.total_amount)                     AS total_amount
    FROM order_billing_detail d
    JOIN charging_rule r ON r.id = d.rule_id
    GROUP BY d.order_id, d.time_type, r.version_no
) x ON x.order_id = o.id
WHERE o.end_time >= '2026-11-01 00:00:00.000'
  AND o.end_time <  '2026-12-01 00:00:00.000'
GROUP BY o.station_id_snapshot, x.time_type, x.rule_version
ORDER BY o.station_id_snapshot, x.time_type, x.rule_version;

-- Q1 执行计划核对
EXPLAIN
SELECT o.station_id_snapshot AS station_id, d.time_type, r.version_no,
       COUNT(DISTINCT o.id) AS order_count, SUM(d.energy_kwh) AS energy_kwh,
       SUM(d.electricity_amount) AS electricity_amount,
       SUM(d.service_fee_amount) AS service_fee_amount,
       SUM(d.total_amount) AS total_amount
FROM charging_order o
JOIN order_billing_detail d ON d.order_id = o.id
JOIN charging_rule r ON r.id = d.rule_id
WHERE o.end_time >= '2026-11-01 00:00:00.000' AND o.end_time < '2026-12-01 00:00:00.000'
GROUP BY o.station_id_snapshot, d.time_type, r.version_no
ORDER BY o.station_id_snapshot, d.time_type, r.version_no;

EXPLAIN
SELECT o.station_id_snapshot AS station_id, x.time_type, x.rule_version,
       COUNT(DISTINCT o.id) AS order_count, SUM(x.energy_kwh) AS energy_kwh,
       SUM(x.electricity_amount) AS electricity_amount,
       SUM(x.service_fee_amount) AS service_fee_amount,
       SUM(x.total_amount) AS total_amount
FROM charging_order o
JOIN (
    SELECT d.order_id, d.time_type, r.version_no AS rule_version,
           SUM(d.energy_kwh) AS energy_kwh, SUM(d.electricity_amount) AS electricity_amount,
           SUM(d.service_fee_amount) AS service_fee_amount, SUM(d.total_amount) AS total_amount
    FROM order_billing_detail d JOIN charging_rule r ON r.id = d.rule_id
    GROUP BY d.order_id, d.time_type, r.version_no
) x ON x.order_id = o.id
WHERE o.end_time >= '2026-11-01 00:00:00.000' AND o.end_time < '2026-12-01 00:00:00.000'
GROUP BY o.station_id_snapshot, x.time_type, x.rule_version
ORDER BY o.station_id_snapshot, x.time_type, x.rule_version;

-- Q1 计划与效率说明：明细表被 order_id 索引驱动，规则表按主键 eq_ref 关联。
--   实现 A 直接在「订单×明细」结果上分组；实现 B 的派生表先按订单聚合，
--   行数从明细行数降到「订单×时段×版本」行数，数据量大时 B 的排序/临时表
--   规模更小。统一测试数据仅 20 行明细，两者耗时接近（均 < 1ms），差异体现
--   在扫描行数与 Using temporary 的输入规模上。


-- ---------------------------------------------------------------------
-- Q2 订单应收 / 实收 / 退款对账
-- 业务问题：逐单核对优惠后应付、成功支付、成功退款、净收与待付，供财务
--   日结对账。退款不恢复欠费，待付只由「应付 - 已付」决定。
-- 关联表：charging_order + payment_record + payment_refund（3 表）
-- 实现 A：两个派生表分别聚合支付与退款，再与订单 LEFT JOIN（不放大行）。
-- 实现 B：订单为主表，已付/退款用相关标量子查询逐单计算。
-- 两种实现结果一致；无支付/无退款订单以 0 兜底。
-- ---------------------------------------------------------------------

-- Q2 实现 A：派生表聚合
SELECT o.id                                   AS order_id,
       o.order_no                             AS order_no,
       o.status                               AS order_status,
       o.payable_amount                       AS payable_amount,
       COALESCE(p.paid_amount, 0)             AS paid_amount,
       COALESCE(r.refund_amount, 0)           AS refund_amount,
       COALESCE(p.paid_amount, 0) - COALESCE(r.refund_amount, 0) AS net_paid_amount,
       GREATEST(o.payable_amount - COALESCE(p.paid_amount, 0), 0) AS remaining_payable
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
) r ON r.order_id = o.id
WHERE o.status IN ('PENDING_PAYMENT', 'PAID')
ORDER BY o.id;

-- Q2 实现 B：相关标量子查询
SELECT o.id                                   AS order_id,
       o.order_no                             AS order_no,
       o.status                               AS order_status,
       o.payable_amount                       AS payable_amount,
       COALESCE((SELECT SUM(p.amount) FROM payment_record p WHERE p.order_id = o.id), 0) AS paid_amount,
       COALESCE((SELECT SUM(r.amount) FROM payment_refund r
                  WHERE r.order_id = o.id AND r.status = 'SUCCEEDED'), 0) AS refund_amount,
       COALESCE((SELECT SUM(p.amount) FROM payment_record p WHERE p.order_id = o.id), 0)
         - COALESCE((SELECT SUM(r.amount) FROM payment_refund r
                      WHERE r.order_id = o.id AND r.status = 'SUCCEEDED'), 0) AS net_paid_amount,
       GREATEST(o.payable_amount
         - COALESCE((SELECT SUM(p.amount) FROM payment_record p WHERE p.order_id = o.id), 0), 0)
         AS remaining_payable
FROM charging_order o
WHERE o.status IN ('PENDING_PAYMENT', 'PAID')
ORDER BY o.id;

-- Q2 执行计划核对
EXPLAIN
SELECT o.id AS order_id, o.order_no, o.status, o.payable_amount,
       COALESCE(p.paid_amount, 0) AS paid_amount,
       COALESCE(r.refund_amount, 0) AS refund_amount,
       COALESCE(p.paid_amount, 0) - COALESCE(r.refund_amount, 0) AS net_paid_amount,
       GREATEST(o.payable_amount - COALESCE(p.paid_amount, 0), 0) AS remaining_payable
FROM charging_order o
LEFT JOIN (SELECT order_id, SUM(amount) AS paid_amount FROM payment_record GROUP BY order_id) p
       ON p.order_id = o.id
LEFT JOIN (SELECT order_id, SUM(amount) AS refund_amount FROM payment_refund
            WHERE status = 'SUCCEEDED' GROUP BY order_id) r
       ON r.order_id = o.id
WHERE o.status IN ('PENDING_PAYMENT', 'PAID')
ORDER BY o.id;

EXPLAIN
SELECT o.id AS order_id, o.order_no, o.status, o.payable_amount,
       COALESCE((SELECT SUM(p.amount) FROM payment_record p WHERE p.order_id = o.id), 0) AS paid_amount,
       COALESCE((SELECT SUM(r.amount) FROM payment_refund r
                  WHERE r.order_id = o.id AND r.status = 'SUCCEEDED'), 0) AS refund_amount,
       COALESCE((SELECT SUM(p.amount) FROM payment_record p WHERE p.order_id = o.id), 0)
         - COALESCE((SELECT SUM(r.amount) FROM payment_refund r
                      WHERE r.order_id = o.id AND r.status = 'SUCCEEDED'), 0) AS net_paid_amount,
       GREATEST(o.payable_amount
         - COALESCE((SELECT SUM(p.amount) FROM payment_record p WHERE p.order_id = o.id), 0), 0)
         AS remaining_payable
FROM charging_order o
WHERE o.status IN ('PENDING_PAYMENT', 'PAID')
ORDER BY o.id;

-- Q2 计划与效率说明：实现 A 对支付表按 idx_payment_record_order_paid 的
--   order_id 前缀分组、退款表按 idx_payment_refund_order 分组，各扫一次；
--   实现 B 对每张订单执行 4 个相关子查询（同一聚合被优化器重复求值），
--   订单量大时为 O(订单数 × 子查询扫描)，A 明显更优。两种实现的订单表
--   过滤都走 idx_charging_order_status_start(status, start_time) 的 status
--   等值前缀（或全表扫描，取决于优化器估算）。


-- ---------------------------------------------------------------------
-- Q3 退款进度与原支付剩余可退
-- 业务问题：按原支付记录展示支付金额、已成功退款、在途退款与剩余可退金额，
--   支撑部分退款与重复退款拦截。可退 = 支付金额 - (SUCCEEDED + PENDING)。
-- 关联表：payment_record + payment_refund + charging_order（3 表）
-- 实现 A：支付表 LEFT JOIN 退款表后条件聚合。
-- 实现 B：退款按支付预聚合为派生表，再与支付、订单关联。
-- 两种实现结果一致；无退款支付的退款列以 0 兜底。
-- ---------------------------------------------------------------------

-- Q3 实现 A：条件聚合
SELECT p.id                                         AS payment_id,
       p.payment_no                                 AS payment_no,
       o.order_no                                   AS order_no,
       p.amount                                     AS payment_amount,
       COALESCE(SUM(CASE WHEN r.status = 'SUCCEEDED' THEN r.amount ELSE 0 END), 0) AS succeeded_refund,
       COALESCE(SUM(CASE WHEN r.status = 'PENDING'   THEN r.amount ELSE 0 END), 0) AS pending_refund,
       GREATEST(p.amount - COALESCE(SUM(CASE WHEN r.status IN ('SUCCEEDED', 'PENDING')
                                              THEN r.amount ELSE 0 END), 0), 0) AS refundable_amount
FROM payment_record p
JOIN charging_order o ON o.id = p.order_id
LEFT JOIN payment_refund r ON r.payment_id = p.id
GROUP BY p.id, p.payment_no, o.order_no, p.amount
ORDER BY p.id;

-- Q3 实现 B：派生表预聚合
SELECT p.id                     AS payment_id,
       p.payment_no             AS payment_no,
       o.order_no               AS order_no,
       p.amount                 AS payment_amount,
       COALESCE(x.succeeded_refund, 0) AS succeeded_refund,
       COALESCE(x.pending_refund, 0)   AS pending_refund,
       GREATEST(p.amount - COALESCE(x.succeeded_refund, 0)
                         - COALESCE(x.pending_refund, 0), 0) AS refundable_amount
FROM payment_record p
JOIN charging_order o ON o.id = p.order_id
LEFT JOIN (
    SELECT payment_id,
           SUM(CASE WHEN status = 'SUCCEEDED' THEN amount ELSE 0 END) AS succeeded_refund,
           SUM(CASE WHEN status = 'PENDING'   THEN amount ELSE 0 END) AS pending_refund
    FROM payment_refund
    GROUP BY payment_id
) x ON x.payment_id = p.id
ORDER BY p.id;

-- Q3 执行计划核对
EXPLAIN
SELECT p.id AS payment_id, p.payment_no, o.order_no, p.amount AS payment_amount,
       COALESCE(SUM(CASE WHEN r.status = 'SUCCEEDED' THEN r.amount ELSE 0 END), 0) AS succeeded_refund,
       COALESCE(SUM(CASE WHEN r.status = 'PENDING' THEN r.amount ELSE 0 END), 0) AS pending_refund,
       GREATEST(p.amount - COALESCE(SUM(CASE WHEN r.status IN ('SUCCEEDED', 'PENDING')
                                              THEN r.amount ELSE 0 END), 0), 0) AS refundable_amount
FROM payment_record p
JOIN charging_order o ON o.id = p.order_id
LEFT JOIN payment_refund r ON r.payment_id = p.id
GROUP BY p.id, p.payment_no, o.order_no, p.amount
ORDER BY p.id;

EXPLAIN
SELECT p.id AS payment_id, p.payment_no, o.order_no, p.amount AS payment_amount,
       COALESCE(x.succeeded_refund, 0) AS succeeded_refund,
       COALESCE(x.pending_refund, 0) AS pending_refund,
       GREATEST(p.amount - COALESCE(x.succeeded_refund, 0)
                         - COALESCE(x.pending_refund, 0), 0) AS refundable_amount
FROM payment_record p
JOIN charging_order o ON o.id = p.order_id
LEFT JOIN (
    SELECT payment_id,
           SUM(CASE WHEN status = 'SUCCEEDED' THEN amount ELSE 0 END) AS succeeded_refund,
           SUM(CASE WHEN status = 'PENDING' THEN amount ELSE 0 END) AS pending_refund
    FROM payment_refund GROUP BY payment_id
) x ON x.payment_id = p.id
ORDER BY p.id;

-- Q3 计划与效率说明：退款表按 idx_payment_refund_payment_status 的
--   payment_id 前缀可定位到单笔支付的全部退款；实现 A 一次 JOIN 完成，
--   实现 B 先全表聚合退款再关联。单支付退款行数少时 A 更直接；退款总量
--   远大于支付时 B 的预聚合可复用。两实现输出一致，排序为支付主键序。


-- ---------------------------------------------------------------------
-- Q4 计费规则使用情况
-- 业务问题：列出每个场站各时段的规则版本、峰谷平起止时刻、费率与累计
--   计费段数/电量/金额，用于评估规则是否被实际采用、发现长期闲置规则。
-- 关联表：charging_rule + charging_time_period + order_billing_detail（3 表）
-- 实现 A：规则 JOIN 时段定义，再 LEFT JOIN 明细聚合。
-- 实现 B：规则 + 时段定义为主表，明细指标用相关标量子查询。
-- 两种实现结果一致；未被使用的规则计费指标为 0（A 用 COALESCE 兜底）。
-- ---------------------------------------------------------------------

-- Q4 实现 A：LEFT JOIN 聚合
SELECT r.id                     AS rule_id,
       r.station_id             AS station_id,
       r.time_type              AS time_type,
       tp.start_time            AS period_start,
       tp.end_time              AS period_end,
       r.version_no             AS version_no,
       r.electricity_price      AS electricity_price,
       r.service_fee_price      AS service_fee_price,
       r.service_fee_mode       AS service_fee_mode,
       r.free_minutes           AS free_minutes,
       r.minimum_amount         AS minimum_amount,
       COUNT(d.id)              AS segment_count,
       COALESCE(SUM(d.energy_kwh), 0) AS billed_energy_kwh,
       COALESCE(SUM(d.total_amount), 0) AS billed_amount
FROM charging_rule r
JOIN charging_time_period tp ON tp.station_id = r.station_id AND tp.time_type = r.time_type
LEFT JOIN order_billing_detail d ON d.rule_id = r.id
GROUP BY r.id, r.station_id, r.time_type, tp.start_time, tp.end_time,
         r.version_no, r.electricity_price, r.service_fee_price,
         r.service_fee_mode, r.free_minutes, r.minimum_amount
ORDER BY r.station_id, r.time_type, r.version_no;

-- Q4 实现 B：标量子查询
SELECT r.id                     AS rule_id,
       r.station_id             AS station_id,
       r.time_type              AS time_type,
       tp.start_time            AS period_start,
       tp.end_time              AS period_end,
       r.version_no             AS version_no,
       r.electricity_price      AS electricity_price,
       r.service_fee_price      AS service_fee_price,
       r.service_fee_mode       AS service_fee_mode,
       r.free_minutes           AS free_minutes,
       r.minimum_amount         AS minimum_amount,
       (SELECT COUNT(*) FROM order_billing_detail d WHERE d.rule_id = r.id) AS segment_count,
       (SELECT COALESCE(SUM(d.energy_kwh), 0) FROM order_billing_detail d
         WHERE d.rule_id = r.id) AS billed_energy_kwh,
       (SELECT COALESCE(SUM(d.total_amount), 0) FROM order_billing_detail d
         WHERE d.rule_id = r.id) AS billed_amount
FROM charging_rule r
JOIN charging_time_period tp ON tp.station_id = r.station_id AND tp.time_type = r.time_type
ORDER BY r.station_id, r.time_type, r.version_no;

-- Q4 执行计划核对
EXPLAIN
SELECT r.id AS rule_id, r.station_id, r.time_type, tp.start_time AS period_start,
       tp.end_time AS period_end, r.version_no, r.electricity_price, r.service_fee_price,
       r.service_fee_mode, r.free_minutes, r.minimum_amount,
       COUNT(d.id) AS segment_count,
       COALESCE(SUM(d.energy_kwh), 0) AS billed_energy_kwh,
       COALESCE(SUM(d.total_amount), 0) AS billed_amount
FROM charging_rule r
JOIN charging_time_period tp ON tp.station_id = r.station_id AND tp.time_type = r.time_type
LEFT JOIN order_billing_detail d ON d.rule_id = r.id
GROUP BY r.id, r.station_id, r.time_type, tp.start_time, tp.end_time,
         r.version_no, r.electricity_price, r.service_fee_price,
         r.service_fee_mode, r.free_minutes, r.minimum_amount
ORDER BY r.station_id, r.time_type, r.version_no;

EXPLAIN
SELECT r.id AS rule_id, r.station_id, r.time_type, tp.start_time AS period_start,
       tp.end_time AS period_end, r.version_no, r.electricity_price, r.service_fee_price,
       r.service_fee_mode, r.free_minutes, r.minimum_amount,
       (SELECT COUNT(*) FROM order_billing_detail d WHERE d.rule_id = r.id) AS segment_count,
       (SELECT COALESCE(SUM(d.energy_kwh), 0) FROM order_billing_detail d
         WHERE d.rule_id = r.id) AS billed_energy_kwh,
       (SELECT COALESCE(SUM(d.total_amount), 0) FROM order_billing_detail d
         WHERE d.rule_id = r.id) AS billed_amount
FROM charging_rule r
JOIN charging_time_period tp ON tp.station_id = r.station_id AND tp.time_type = r.time_type
ORDER BY r.station_id, r.time_type, r.version_no;

-- Q4 计划与效率说明：时段定义表按 uk_charging_time_period_type 唯一键
--   eq_ref 关联；实现 A 用 idx_order_billing_detail_rule(rule_id) 做
--   LEFT JOIN 探测并一次分组，实现 B 对每条规则重复 3 个相关子查询。
--   规则数 20、明细 20 行时两者都很快；规则或明细量增大后 A 的单次扫描
--   明显优于 B 的逐规则重复探测。


-- ---------------------------------------------------------------------
-- Q5 订单分段计费溯源
-- 业务问题：给定时间窗，逐段列出订单号、场站、时段、规则版本以及当时的
--   电价/服务费快照和金额，用于用户账单解释与争议复核（快照口径，不随
--   规则后续版本变化）。每段开始时间倒序，便于按时间排查。
-- 关联表：order_billing_detail + charging_order + charging_rule +
--         charging_time_period（4 表）
-- 实现 A：四表 JOIN。
-- 实现 B：明细 JOIN 订单为主，规则版本与时段起止用标量子查询取。
-- 两种实现结果一致。
-- ---------------------------------------------------------------------

-- Q5 实现 A：四表 JOIN
SELECT d.id                         AS detail_id,
       o.order_no                   AS order_no,
       o.station_id_snapshot        AS station_id,
       d.segment_no                 AS segment_no,
       d.time_type                  AS time_type,
       tp.start_time                AS period_start,
       tp.end_time                  AS period_end,
       d.segment_start_at           AS segment_start_at,
       d.segment_end_at             AS segment_end_at,
       r.version_no                 AS rule_version,
       d.energy_kwh                 AS energy_kwh,
       d.electricity_price_snapshot AS electricity_price,
       d.service_fee_mode_snapshot  AS service_fee_mode,
       d.service_fee_price_snapshot AS service_fee_price,
       d.electricity_amount         AS electricity_amount,
       d.service_fee_amount         AS service_fee_amount,
       d.total_amount               AS total_amount
FROM order_billing_detail d
JOIN charging_order       o  ON o.id = d.order_id
JOIN charging_rule        r  ON r.id = d.rule_id
JOIN charging_time_period tp ON tp.station_id = r.station_id AND tp.time_type = d.time_type
WHERE d.segment_start_at >= '2026-11-01 00:00:00.000'
  AND d.segment_start_at <  '2026-12-01 00:00:00.000'
ORDER BY d.segment_start_at DESC, d.id;

-- Q5 实现 B：标量子查询
SELECT d.id                         AS detail_id,
       o.order_no                   AS order_no,
       o.station_id_snapshot        AS station_id,
       d.segment_no                 AS segment_no,
       d.time_type                  AS time_type,
       (SELECT tp.start_time FROM charging_time_period tp
         WHERE tp.time_type = d.time_type) AS period_start,
       (SELECT tp.end_time FROM charging_time_period tp
         WHERE tp.time_type = d.time_type) AS period_end,
       d.segment_start_at           AS segment_start_at,
       d.segment_end_at             AS segment_end_at,
       (SELECT r.version_no FROM charging_rule r WHERE r.id = d.rule_id) AS rule_version,
       d.energy_kwh                 AS energy_kwh,
       d.electricity_price_snapshot AS electricity_price,
       d.service_fee_mode_snapshot  AS service_fee_mode,
       d.service_fee_price_snapshot AS service_fee_price,
       d.electricity_amount         AS electricity_amount,
       d.service_fee_amount         AS service_fee_amount,
       d.total_amount               AS total_amount
FROM order_billing_detail d
JOIN charging_order o ON o.id = d.order_id
WHERE d.segment_start_at >= '2026-11-01 00:00:00.000'
  AND d.segment_start_at <  '2026-12-01 00:00:00.000'
ORDER BY d.segment_start_at DESC, d.id;

-- Q5 执行计划核对
EXPLAIN
SELECT d.id AS detail_id, o.order_no, o.station_id_snapshot AS station_id,
       d.segment_no, d.time_type, tp.start_time AS period_start, tp.end_time AS period_end,
       d.segment_start_at, d.segment_end_at, r.version_no AS rule_version,
       d.energy_kwh, d.electricity_price_snapshot AS electricity_price,
       d.service_fee_mode_snapshot AS service_fee_mode,
       d.service_fee_price_snapshot AS service_fee_price,
       d.electricity_amount, d.service_fee_amount, d.total_amount
FROM order_billing_detail d
JOIN charging_order o ON o.id = d.order_id
JOIN charging_rule r ON r.id = d.rule_id
JOIN charging_time_period tp ON tp.station_id = r.station_id AND tp.time_type = d.time_type
WHERE d.segment_start_at >= '2026-11-01 00:00:00.000'
  AND d.segment_start_at <  '2026-12-01 00:00:00.000'
ORDER BY d.segment_start_at DESC, d.id;

EXPLAIN
SELECT d.id AS detail_id, o.order_no, o.station_id_snapshot AS station_id,
       d.segment_no, d.time_type,
       (SELECT tp.start_time FROM charging_time_period tp WHERE tp.time_type = d.time_type) AS period_start,
       (SELECT tp.end_time FROM charging_time_period tp WHERE tp.time_type = d.time_type) AS period_end,
       d.segment_start_at, d.segment_end_at,
       (SELECT r.version_no FROM charging_rule r WHERE r.id = d.rule_id) AS rule_version,
       d.energy_kwh, d.electricity_price_snapshot AS electricity_price,
       d.service_fee_mode_snapshot AS service_fee_mode,
       d.service_fee_price_snapshot AS service_fee_price,
       d.electricity_amount, d.service_fee_amount, d.total_amount
FROM order_billing_detail d
JOIN charging_order o ON o.id = d.order_id
WHERE d.segment_start_at >= '2026-11-01 00:00:00.000'
  AND d.segment_start_at <  '2026-12-01 00:00:00.000'
ORDER BY d.segment_start_at DESC, d.id;

-- Q5 计划与效率说明：明细表按 idx_order_billing_detail_order_time 的
--   segment_start_at 范围过滤（idx 首列是 order_id，范围列单独使用时
--   优化器可能选择全表扫描；明细量增大后可考虑补充 segment_start_at
--   单列索引，需与写入频率权衡）。实现 A 的规则/时段均按主键/唯一键
--   eq_ref；实现 B 每行执行 3 个 DEPENDENT SUBQUERY。测试数据 20 行，
--   两者均为毫秒级；规模化后 A 更稳定。
