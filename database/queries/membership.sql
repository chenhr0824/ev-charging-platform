-- =====================================================================
-- D 用户与会员运营：业务查询（queries/membership.sql）
-- 对应交付要求：每条业务线至少 3 条业务 SQL，每条至少 2 种实现，
--   对比结果与执行效率；查询关联 3 张及以上表；索引设计用 EXPLAIN 核对。
-- 本文件给出 4 条业务查询，每条 2 种实现（共 8 条 SELECT），均关联 >=3 表，
--   只引用 D 模块自有表（A/B 表尚未合入，跨模块引用列不参与 JOIN）。
--
-- 执行方式：先建库并依次执行 schema/membership.sql、objects/membership.sql、
--   seed/membership.sql，再在 MySQL 客户端 SOURCE 本文件。
--   例：mysql -u root --default-character-set=utf8mb4 ev_charging
--   本文件不含 USE，由调用方选定数据库；可重复执行（只读查询 + EXPLAIN）。
--
-- 参数约定：Q2/Q3 以会员 user_id = 1 为示例（种子中该会员有 2 辆绑定车、
--   1 张当前可用券），实际使用时替换为登录会员 ID。Q3 的有效期判断用
--   UTC_TIMESTAMP(3)，结果随当前时间变化；种子券有效期覆盖 2026 年内。
--
-- 结果一致性核对方法：两种实现加相同 ORDER BY 后导出为文本逐行 diff，
--   差集为空即结果完全一致；实际 EXPLAIN 输出与 diff 证据见
--   docs/membership/查询计划与测试记录.md。
--
-- 索引设计一览（均已在 schema/membership.sql 建立，说明适用查询）：
--   1) idx_account_tx_account_time (account_id, created_at)
--      适用：按账户查流水、账户+时间范围对账（Q1 的按账户聚合前缀）。
--   2) idx_vehicle_binding_user_status (user_id, status)
--      适用：按会员查其有效绑定车辆（Q2），最左前缀 user_id 等值 + status 等值。
--   3) uk_vehicle_binding_active (active_vehicle_id)
--      适用：一辆车至多一条 ACTIVE 绑定的唯一约束；按车反查当前归属。
--   4) idx_coupon_issue_user_status_valid (user_id, status, valid_to)
--      适用：会员可用券查询（Q3），user_id/status 等值 + valid_to 范围，
--      三列复合索引与查询条件完全匹配。
--   5) idx_coupon_issue_activity (activity_id)
--      适用：按活动统计发券量/核销量（Q4 的子查询与 JOIN 关联）。
-- =====================================================================


-- ---------------------------------------------------------------------
-- Q1 会员资金流水汇总（对账口径）
-- 业务问题：列出每个会员的登录名、当前余额，以及累计充值、累计消费、
--   累计退款、累计调整净额，用于余额对账与会员资金总览。
-- 关联表：member_user + sys_account + member_account + account_transaction（4 表）
-- 实现 A：LEFT JOIN 流水后条件聚合（SUM(CASE ...)），一次扫描完成分类汇总。
-- 实现 B：先按账户派生表预聚合，再与会员/账户 JOIN，聚合与关联分离。
-- 两种实现结果一致（无流水会员各项为 0，A 用 COALESCE 兜底 NULL）。
-- ---------------------------------------------------------------------

-- Q1 实现 A：条件聚合
SELECT u.id                                   AS member_id,
       a.username                             AS username,
       ma.balance                             AS current_balance,
       COALESCE(SUM(CASE WHEN t.biz_type = 'RECHARGE' THEN t.amount  ELSE 0 END), 0) AS total_recharge,
       COALESCE(SUM(CASE WHEN t.biz_type = 'PAYMENT'  THEN -t.amount ELSE 0 END), 0) AS total_payment,
       COALESCE(SUM(CASE WHEN t.biz_type = 'REFUND'   THEN t.amount  ELSE 0 END), 0) AS total_refund,
       COALESCE(SUM(CASE WHEN t.biz_type = 'ADJUST'   THEN t.amount  ELSE 0 END), 0) AS total_adjust
FROM member_user u
JOIN sys_account     a  ON a.id = u.account_id
JOIN member_account  ma ON ma.user_id = u.id
LEFT JOIN account_transaction t ON t.account_id = ma.id
GROUP BY u.id, a.username, ma.balance
ORDER BY u.id;

-- Q1 实现 B：派生表预聚合
SELECT u.id                       AS member_id,
       a.username                 AS username,
       ma.balance                 AS current_balance,
       COALESCE(s.total_recharge, 0) AS total_recharge,
       COALESCE(s.total_payment,  0) AS total_payment,
       COALESCE(s.total_refund,   0) AS total_refund,
       COALESCE(s.total_adjust,   0) AS total_adjust
FROM member_user u
JOIN sys_account    a  ON a.id = u.account_id
JOIN member_account ma ON ma.user_id = u.id
LEFT JOIN (
    SELECT account_id,
           SUM(CASE WHEN biz_type = 'RECHARGE' THEN amount  ELSE 0 END) AS total_recharge,
           SUM(CASE WHEN biz_type = 'PAYMENT'  THEN -amount ELSE 0 END) AS total_payment,
           SUM(CASE WHEN biz_type = 'REFUND'   THEN amount  ELSE 0 END) AS total_refund,
           SUM(CASE WHEN biz_type = 'ADJUST'   THEN amount  ELSE 0 END) AS total_adjust
    FROM account_transaction
    GROUP BY account_id
) s ON s.account_id = ma.id
ORDER BY u.id;

-- Q1 执行计划核对
EXPLAIN
SELECT u.id AS member_id, a.username, ma.balance AS current_balance,
       COALESCE(SUM(CASE WHEN t.biz_type = 'RECHARGE' THEN t.amount  ELSE 0 END), 0) AS total_recharge,
       COALESCE(SUM(CASE WHEN t.biz_type = 'PAYMENT'  THEN -t.amount ELSE 0 END), 0) AS total_payment,
       COALESCE(SUM(CASE WHEN t.biz_type = 'REFUND'   THEN t.amount  ELSE 0 END), 0) AS total_refund,
       COALESCE(SUM(CASE WHEN t.biz_type = 'ADJUST'   THEN t.amount  ELSE 0 END), 0) AS total_adjust
FROM member_user u
JOIN sys_account a ON a.id = u.account_id
JOIN member_account ma ON ma.user_id = u.id
LEFT JOIN account_transaction t ON t.account_id = ma.id
GROUP BY u.id, a.username, ma.balance
ORDER BY u.id;

EXPLAIN
SELECT u.id AS member_id, a.username, ma.balance AS current_balance,
       COALESCE(s.total_recharge, 0) AS total_recharge,
       COALESCE(s.total_payment,  0) AS total_payment,
       COALESCE(s.total_refund,   0) AS total_refund,
       COALESCE(s.total_adjust,   0) AS total_adjust
FROM member_user u
JOIN sys_account a ON a.id = u.account_id
JOIN member_account ma ON ma.user_id = u.id
LEFT JOIN (
    SELECT account_id,
           SUM(CASE WHEN biz_type = 'RECHARGE' THEN amount  ELSE 0 END) AS total_recharge,
           SUM(CASE WHEN biz_type = 'PAYMENT'  THEN -amount ELSE 0 END) AS total_payment,
           SUM(CASE WHEN biz_type = 'REFUND'   THEN amount  ELSE 0 END) AS total_refund,
           SUM(CASE WHEN biz_type = 'ADJUST'   THEN amount  ELSE 0 END) AS total_adjust
    FROM account_transaction
    GROUP BY account_id
) s ON s.account_id = ma.id
ORDER BY u.id;

-- Q1 计划与效率说明：全量汇总需读取全部流水，account_transaction 行数少时
--   优化器对两种实现都倾向全表扫描（type=ALL），属预期；派生表 B 多一步
--   物化（DERIVED）。idx_account_tx_account_time 的价值体现在“按单个账户
--   或账户+时间范围”查流水时（见 Q1 变体），此时走 ref/range 而非全表扫描。
-- Q1 变体（索引适用演示）：查指定账户某时间段的流水，命中复合索引前缀。
EXPLAIN
SELECT id, biz_type, amount, balance_after, created_at
FROM account_transaction
WHERE account_id = 1
  AND created_at >= '2026-10-31 16:00:00.000'
  AND created_at <  '2026-11-30 16:00:00.000'
ORDER BY created_at;


-- ---------------------------------------------------------------------
-- Q2 指定会员当前绑定的车辆清单
-- 业务问题：车主下单前查看自己名下当前有效绑定的车辆（脱敏车牌、型号、
--   电池容量、绑定时间）。历史 ENDED 绑定不计入。
-- 关联表：vehicle_binding + member_vehicle + member_user（3 表）
-- 实现 A：JOIN 绑定表并过滤 user_id + status='ACTIVE'。
-- 实现 B：EXISTS 半连接筛出有有效绑定的车辆，绑定时间用标量子查询取。
-- 两种实现结果一致（同一会员同一车辆至多一条 ACTIVE，标量子查询 LIMIT 1 安全）。
-- ---------------------------------------------------------------------

-- Q2 实现 A：JOIN 过滤
SELECT v.id                   AS vehicle_id,
       v.plate_mask           AS plate_mask,
       v.model                AS model,
       v.battery_capacity_kwh AS battery_capacity_kwh,
       vb.bound_at            AS bound_at
FROM vehicle_binding vb
JOIN member_vehicle v ON v.id = vb.vehicle_id
JOIN member_user    u ON u.id = vb.user_id
WHERE vb.user_id = 1
  AND vb.status = 'ACTIVE'
ORDER BY v.id;

-- Q2 实现 B：EXISTS 半连接 + 标量子查询
SELECT v.id                   AS vehicle_id,
       v.plate_mask           AS plate_mask,
       v.model                AS model,
       v.battery_capacity_kwh AS battery_capacity_kwh,
       (SELECT vb.bound_at
          FROM vehicle_binding vb
         WHERE vb.vehicle_id = v.id
           AND vb.user_id = 1
           AND vb.status = 'ACTIVE'
         LIMIT 1)             AS bound_at
FROM member_vehicle v
WHERE EXISTS (SELECT 1
                FROM vehicle_binding vb
               WHERE vb.vehicle_id = v.id
                 AND vb.user_id = 1
                 AND vb.status = 'ACTIVE')
  AND EXISTS (SELECT 1 FROM member_user u WHERE u.id = 1)
ORDER BY v.id;

-- Q2 执行计划核对
EXPLAIN
SELECT v.id AS vehicle_id, v.plate_mask, v.model, v.battery_capacity_kwh, vb.bound_at
FROM vehicle_binding vb
JOIN member_vehicle v ON v.id = vb.vehicle_id
JOIN member_user u ON u.id = vb.user_id
WHERE vb.user_id = 1 AND vb.status = 'ACTIVE'
ORDER BY v.id;

EXPLAIN
SELECT v.id AS vehicle_id, v.plate_mask, v.model, v.battery_capacity_kwh,
       (SELECT vb.bound_at FROM vehicle_binding vb
         WHERE vb.vehicle_id = v.id AND vb.user_id = 1 AND vb.status = 'ACTIVE' LIMIT 1) AS bound_at
FROM member_vehicle v
WHERE EXISTS (SELECT 1 FROM vehicle_binding vb
               WHERE vb.vehicle_id = v.id AND vb.user_id = 1 AND vb.status = 'ACTIVE')
  AND EXISTS (SELECT 1 FROM member_user u WHERE u.id = 1)
ORDER BY v.id;

-- Q2 计划与效率说明：实现 A 以 idx_vehicle_binding_user_status(user_id,status)
--   做 ref 等值定位，只读该会员的绑定行，再按主键回查车辆，选择性高、扫描行少。
--   实现 B 的 EXISTS 被优化为半连接，标量子查询为 DEPENDENT SUBQUERY，
--   对每辆候选车重复探测绑定表；数据量大时 A 更优。会员数/车辆数少时两者
--   实际耗时接近，差异主要体现在访问类型与扫描行数。


-- ---------------------------------------------------------------------
-- Q3 指定会员当前可用优惠券
-- 业务问题：车主在下单页查看自己当前可用（UNUSED 且在有效期内）的券，
--   含券码、活动名、会员等级、面额、门槛、到期时间，按到期时间升序。
-- 关联表：coupon_issue + coupon_activity + member_user（3 表）
-- 实现 A：JOIN 活动表与会员表取展示字段。
-- 实现 B：只扫券表，活动名/会员等级用标量子查询取（避免 JOIN）。
-- 两种实现结果一致；有效期判断统一用 UTC_TIMESTAMP(3)，左闭右开。
-- ---------------------------------------------------------------------

-- Q3 实现 A：JOIN
SELECT i.id                  AS issue_id,
       i.coupon_code         AS coupon_code,
       act.activity_name     AS activity_name,
       u.member_level        AS member_level,
       i.face_value_snapshot AS face_value,
       i.threshold_snapshot  AS threshold_amount,
       i.valid_to            AS valid_to
FROM coupon_issue i
JOIN coupon_activity act ON act.id = i.activity_id
JOIN member_user     u   ON u.id = i.user_id
WHERE i.user_id = 1
  AND i.status = 'UNUSED'
  AND i.valid_from <= UTC_TIMESTAMP(3)
  AND i.valid_to   >  UTC_TIMESTAMP(3)
ORDER BY i.valid_to, i.id;

-- Q3 实现 B：标量子查询
SELECT i.id                  AS issue_id,
       i.coupon_code         AS coupon_code,
       (SELECT act.activity_name FROM coupon_activity act WHERE act.id = i.activity_id) AS activity_name,
       (SELECT u.member_level    FROM member_user     u   WHERE u.id = i.user_id)       AS member_level,
       i.face_value_snapshot AS face_value,
       i.threshold_snapshot  AS threshold_amount,
       i.valid_to            AS valid_to
FROM coupon_issue i
WHERE i.user_id = 1
  AND i.status = 'UNUSED'
  AND i.valid_from <= UTC_TIMESTAMP(3)
  AND i.valid_to   >  UTC_TIMESTAMP(3)
ORDER BY i.valid_to, i.id;

-- Q3 执行计划核对（含 EXPLAIN ANALYZE 实际耗时对比）
EXPLAIN
SELECT i.id AS issue_id, i.coupon_code, act.activity_name, u.member_level,
       i.face_value_snapshot AS face_value, i.threshold_snapshot AS threshold_amount, i.valid_to
FROM coupon_issue i
JOIN coupon_activity act ON act.id = i.activity_id
JOIN member_user u ON u.id = i.user_id
WHERE i.user_id = 1 AND i.status = 'UNUSED'
  AND i.valid_from <= UTC_TIMESTAMP(3) AND i.valid_to > UTC_TIMESTAMP(3)
ORDER BY i.valid_to, i.id;

EXPLAIN
SELECT i.id AS issue_id, i.coupon_code,
       (SELECT act.activity_name FROM coupon_activity act WHERE act.id = i.activity_id) AS activity_name,
       (SELECT u.member_level FROM member_user u WHERE u.id = i.user_id) AS member_level,
       i.face_value_snapshot AS face_value, i.threshold_snapshot AS threshold_amount, i.valid_to
FROM coupon_issue i
WHERE i.user_id = 1 AND i.status = 'UNUSED'
  AND i.valid_from <= UTC_TIMESTAMP(3) AND i.valid_to > UTC_TIMESTAMP(3)
ORDER BY i.valid_to, i.id;

EXPLAIN ANALYZE
SELECT i.id AS issue_id, i.coupon_code, act.activity_name, u.member_level,
       i.face_value_snapshot AS face_value, i.threshold_snapshot AS threshold_amount, i.valid_to
FROM coupon_issue i
JOIN coupon_activity act ON act.id = i.activity_id
JOIN member_user u ON u.id = i.user_id
WHERE i.user_id = 1 AND i.status = 'UNUSED'
  AND i.valid_from <= UTC_TIMESTAMP(3) AND i.valid_to > UTC_TIMESTAMP(3)
ORDER BY i.valid_to, i.id;

EXPLAIN ANALYZE
SELECT i.id AS issue_id, i.coupon_code,
       (SELECT act.activity_name FROM coupon_activity act WHERE act.id = i.activity_id) AS activity_name,
       (SELECT u.member_level FROM member_user u WHERE u.id = i.user_id) AS member_level,
       i.face_value_snapshot AS face_value, i.threshold_snapshot AS threshold_amount, i.valid_to
FROM coupon_issue i
WHERE i.user_id = 1 AND i.status = 'UNUSED'
  AND i.valid_from <= UTC_TIMESTAMP(3) AND i.valid_to > UTC_TIMESTAMP(3)
ORDER BY i.valid_to, i.id;

-- Q3 计划与效率说明：WHERE 的 user_id 等值 + status 等值 + valid_to 范围
--   与 idx_coupon_issue_user_status_valid(user_id,status,valid_to) 完全匹配，
--   两种实现的券表访问都走该复合索引（ref/range），只定位该会员的 UNUSED 券。
--   实现 A 用主键 eq_ref 关联活动/会员；实现 B 用 DEPENDENT SUBQUERY 按主键
--   逐行取活动名/等级。命中券数少时两者接近；券数多时 A 的批量 JOIN 更优。


-- ---------------------------------------------------------------------
-- Q4 优惠活动核销率排行
-- 业务问题：运营查看每个活动的发券量、核销量与核销率（%），按核销率降序，
--   用于评估活动效果。未发券活动核销率记为 NULL（NULLIF 防除零）。
-- 关联表：coupon_activity + coupon_issue + coupon_redemption（3 表）
-- 实现 A：LEFT JOIN 券与核销后 GROUP BY 条件计数。
-- 实现 B：活动表为主，发券量/核销量用相关标量子查询计数。
-- 两种实现结果一致（一券至多一次核销，COUNT(r.id) 即核销券数）。
-- ---------------------------------------------------------------------

-- Q4 实现 A：LEFT JOIN 聚合
SELECT act.id AS activity_id,
       act.activity_name,
       COUNT(i.id) AS issued_count,
       COUNT(r.id) AS redeemed_count,
       ROUND(COUNT(r.id) / NULLIF(COUNT(i.id), 0) * 100, 2) AS redemption_rate_pct
FROM coupon_activity act
LEFT JOIN coupon_issue      i ON i.activity_id = act.id
LEFT JOIN coupon_redemption r ON r.issue_id = i.id
GROUP BY act.id, act.activity_name
ORDER BY redemption_rate_pct DESC, act.id;

-- Q4 实现 B：相关标量子查询
SELECT act.id AS activity_id,
       act.activity_name,
       (SELECT COUNT(*) FROM coupon_issue i WHERE i.activity_id = act.id) AS issued_count,
       (SELECT COUNT(*) FROM coupon_issue i
          JOIN coupon_redemption r ON r.issue_id = i.id
         WHERE i.activity_id = act.id) AS redeemed_count,
       ROUND(
         (SELECT COUNT(*) FROM coupon_issue i
            JOIN coupon_redemption r ON r.issue_id = i.id
           WHERE i.activity_id = act.id)
         / NULLIF((SELECT COUNT(*) FROM coupon_issue i WHERE i.activity_id = act.id), 0)
         * 100, 2) AS redemption_rate_pct
FROM coupon_activity act
ORDER BY redemption_rate_pct DESC, act.id;

-- Q4 执行计划核对
EXPLAIN
SELECT act.id AS activity_id, act.activity_name,
       COUNT(i.id) AS issued_count, COUNT(r.id) AS redeemed_count,
       ROUND(COUNT(r.id) / NULLIF(COUNT(i.id), 0) * 100, 2) AS redemption_rate_pct
FROM coupon_activity act
LEFT JOIN coupon_issue i ON i.activity_id = act.id
LEFT JOIN coupon_redemption r ON r.issue_id = i.id
GROUP BY act.id, act.activity_name
ORDER BY redemption_rate_pct DESC, act.id;

EXPLAIN
SELECT act.id AS activity_id, act.activity_name,
       (SELECT COUNT(*) FROM coupon_issue i WHERE i.activity_id = act.id) AS issued_count,
       (SELECT COUNT(*) FROM coupon_issue i JOIN coupon_redemption r ON r.issue_id = i.id
         WHERE i.activity_id = act.id) AS redeemed_count,
       ROUND((SELECT COUNT(*) FROM coupon_issue i JOIN coupon_redemption r ON r.issue_id = i.id
               WHERE i.activity_id = act.id)
             / NULLIF((SELECT COUNT(*) FROM coupon_issue i WHERE i.activity_id = act.id), 0)
             * 100, 2) AS redemption_rate_pct
FROM coupon_activity act
ORDER BY redemption_rate_pct DESC, act.id;

-- Q4 计划与效率说明：实现 A 对券表按 idx_coupon_issue_activity(activity_id)
--   关联、核销表按 uk_coupon_redemption_issue(issue_id) 唯一关联，一次
--   JOIN + 分组完成；实现 B 对每个活动重复执行相关子查询（DEPENDENT
--   SUBQUERY），活动数多时子查询反复扫描，A 更优。核销率排序需临时表/文件排序
--   （Using temporary; Using filesort），两种实现一致。