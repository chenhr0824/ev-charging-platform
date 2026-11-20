-- 注意：本脚本的实测耗时基于模块自建样例（monitor_reading 131,040 行、
-- device_alarm 24 行）。切换到 database/seed/unified.sql 的统一数据后
-- （20 行采集、20 行告警），SQL 仍可执行，但绝对耗时与分区裁剪的收益
-- 会因数据量变小而不再显著；结论以本文件记录的实测为准。
---- =====================================================================
-- C 设备监控与故障工单模块（monitoring）业务查询脚本
-- 负责人：安家成
-- 依据：README「每条业务线至少 3 条业务 SQL，每条给出至少 2 种实现，
--       对比结果与执行效率」；任务书 3.2「查看执行计划，优化索引或语句」
-- 日期：2026-11-16
--
-- 目标版本：MySQL Community Server 8.4 LTS
-- 执行前提：schema + objects + seed 均已执行（monitor_reading 131,040 行）
-- 执行方式：mysql -u root -p -D ev_charging -e "source database/queries/monitoring.sql"
--
-- 实测环境：MySQL Community Server 9.0.1（8.4 兼容语法），
--           数据量 monitor_reading 131,040 行 / device_alarm 24 行。
-- 每组耗时为连续 3 次执行的实测值。
-- =====================================================================


-- =====================================================================
-- Q1  某桩的告警等级分布
--     场景：运维人员在设备详情页看到「这根桩出过什么严重等级的问题」。
--     业务线：设备监控与故障工单
-- =====================================================================

-- 实现 A：GROUP BY 分组聚合，每行一个等级
SELECT
  a.alarm_level,
  COUNT(*) AS alarm_count
FROM device_alarm a
WHERE a.pile_id = 1001
  AND a.occurred_at >= '2026-09-01 00:00:00.000'
GROUP BY a.alarm_level
ORDER BY FIELD(a.alarm_level, 'CRITICAL', 'MAJOR', 'WARNING', 'INFO');
-- 实测结果：CRITICAL 2 行、MAJOR 1 行
-- 特点：结果行数不定；前端需要自己补零；等级顺序要用 FIELD 显式指定。

-- 实现 B：条件聚合把四个等级压成一行
SELECT
  SUM(a.alarm_level = 'CRITICAL') AS critical_cnt,
  SUM(a.alarm_level = 'MAJOR')    AS major_cnt,
  SUM(a.alarm_level = 'WARNING')  AS warning_cnt,
  SUM(a.alarm_level = 'INFO')     AS info_cnt
FROM device_alarm a
WHERE a.pile_id = 1001
  AND a.occurred_at >= '2026-09-01 00:00:00.000';
-- 实测结果：2 / 1 / 0 / 0 —— 与实现 A 一致
-- 特点：固定一行四列，缺等级自动为 0，前端不用补零。

-- 对比结论：
--   两者扫描方式相同（都走 idx_alarm_pile_time 的 pile_id + occurred_at 前缀），
--   耗时差异可忽略。区别在结果形状：A 适合「列出存在的等级」，
--   B 适合「固定四档看板」。本项目选择 B，因为监控大屏是固定四列。

-- 执行计划（实现 A）：
--   type=ref  key=idx_alarm_pile_time  rows≈1  Extra=Using index condition
-- 说明：pile_id + occurred_at 的联合索引让 WHERE 直接定位，
--       无需回表即可完成分组（索引已覆盖两列）。


-- =====================================================================
-- Q2  超时未响应的告警清单
--     场景：值班台每 30 秒刷新一次，列出该催办的告警。
--     业务线：设备监控与故障工单
-- =====================================================================

-- 实现 A：读视图（视图内用快照的 response_deadline 判断）
SELECT *
FROM v_alarm_sla_overdue;
-- 实测：1 行（告警 1，TEMP_OVER，超时 8 分钟）
-- 执行计划：type=range  key=idx_alarm_response_deadline  rows=1
--          Extra=Using index condition; Using where
-- 说明：直接在 status + response_deadline 上走索引，命中 1 行。

-- 实现 B：JOIN 规则表，用「当前」response_minutes 重算截止时间
SELECT
  a.id,
  a.alarm_code,
  TIMESTAMPDIFF(MINUTE, a.response_deadline, UTC_TIMESTAMP(3)) AS overdue_min_by_snapshot,
  TIMESTAMPDIFF(
    MINUTE,
    DATE_ADD(a.occurred_at, INTERVAL r.response_minutes MINUTE),
    UTC_TIMESTAMP(3)
  ) AS overdue_min_by_rule
FROM device_alarm a
JOIN alarm_rule r ON r.id = a.rule_id
WHERE a.status = 'OPEN'
  AND a.acknowledged_at IS NULL
  AND DATE_ADD(a.occurred_at, INTERVAL r.response_minutes MINUTE) < UTC_TIMESTAMP(3);
-- 实测：1 行，耗时约 297 ms（多一次 JOIN 与规则表访问）

-- 对比结论：
--   两条语句在当前数据上结果相同，但语义不同。
--   B 用规则表当前值重算，规则一旦从 30 分钟改成 15 分钟，
--   三个月前的告警会「变成」超时 —— 这正是设计稿第 6.4.2 节
--   坚持把 response_deadline 快照进 device_alarm 的原因。
--   值班台必须用 A（快照口径），B 只用于规则调参前的「假如按新规则」试算。
--   索引方面 A 更优：命中 idx_alarm_response_deadline，B 还需回表关联规则。


-- =====================================================================
-- Q3  每根桩的最新采集数据与静默时长
--     场景：离线判定的定时任务，每 30 秒扫一次，找出心跳超阈值的桩。
--     业务线：设备监控与故障工单（离线告警的唯一数据来源）
-- =====================================================================

-- 实现 A：窗口函数 ROW_NUMBER 给每组打序号后取 1
WITH ranked AS (
  SELECT
    r.pile_id,
    r.collected_at,
    r.fault_code,
    ROW_NUMBER() OVER (PARTITION BY r.pile_id ORDER BY r.collected_at DESC, r.id DESC) AS rn
  FROM monitor_reading r
)
SELECT
  pile_id,
  collected_at,
  TIMESTAMPDIFF(SECOND, collected_at, UTC_TIMESTAMP(3)) AS silence_seconds,
  fault_code
FROM ranked
WHERE rn = 1
ORDER BY pile_id;
-- 实测耗时：755 / 695 / 703 ms，均值约 718 ms
-- 执行计划：对 monitor_reading 全表扫描（type=index，扫全部 25 个分区），
--           再按 pile_id 排序做窗口赋值。131,040 行全部参与排序。

-- 实现 B：GROUP BY 求最大值，再 JOIN 回主表取整行
SELECT
  r.pile_id,
  r.collected_at,
  TIMESTAMPDIFF(SECOND, r.collected_at, UTC_TIMESTAMP(3)) AS silence_seconds,
  r.fault_code
FROM monitor_reading r
JOIN (
  SELECT pile_id, MAX(collected_at) AS max_ts
  FROM monitor_reading
  GROUP BY pile_id
) t ON t.pile_id = r.pile_id AND t.max_ts = r.collected_at
ORDER BY r.pile_id;
-- 实测耗时：230 / 222 / 237 ms，均值约 230 ms
-- 执行计划：derived 表走 idx_reading_pile_time 做 MAX 聚合，
--           外层按 (pile_id, collected_at) 精确回表。

-- 对比结论：
--   B 比 A 快约 3.1 倍（230 ms vs 718 ms）。
--   原因是 MAX() 在 (pile_id, collected_at) 联合索引上可以走松散索引扫描，
--   每根桩只读索引里的最后一条，不需要把 13 万行全部排序。
--   窗口函数必须先物化全部行再排序赋值，代价随表线性增长。
--   => 离线判定任务选 B；视图 v_pile_latest_reading 保留 A 的写法，
--      因为它需要返回更多列，且只用于看板展示而非高频任务。


-- =====================================================================
-- Q4  分区裁剪：单月查询只扫对应分区
--     场景：报表按自然月统计采集量，验证「按月分区」的实际收益。
--     业务线：设备监控与故障工单（数据量最大的表）
-- =====================================================================

-- 带时间条件的单月查询
EXPLAIN
SELECT COUNT(*)
FROM monitor_reading
WHERE collected_at >= '2026-10-01 00:00:00.000'
  AND collected_at <  '2026-11-01 00:00:00.000'\G
-- 实测执行计划：
--   partitions: p202610            ← 只命中 1 个分区
--   type: range  key: idx_reading_pile_time  rows≈4959
-- 实测结果：44,640 条

-- 不带时间条件的全表查询
EXPLAIN
SELECT COUNT(*) FROM monitor_reading\G
-- 实测执行计划：
--   partitions: p202601,p202602,...,p202712,pmax   ← 25 个分区全扫
--   type: index  rows≈130491

-- 对比结论：
--   同样的 COUNT，限定月份后扫描分区从 25 个降到 1 个，
--   估算行数从 130,491 降到 4,959，约 26 倍差距。
--   因此所有面向采集表的查询都必须带 collected_at 边界，
--   这也是第 5 章的查询规范要求「时间区间左闭右开」的原因之一。
--   历史归档时可直接 DROP PARTITION，不需要 DELETE 百万行。


-- =====================================================================
-- Q5  告警响应的 SLA 统计
--     场景：月度运营报表，看各等级的平均响应时长与超时率。
--     业务线：设备监控与故障工单
-- =====================================================================

-- 实现 A：一次性分组聚合
SELECT
  a.alarm_level,
  COUNT(*)                       AS alarm_count,
  ROUND(AVG(TIMESTAMPDIFF(MINUTE, a.occurred_at, a.acknowledged_at)), 1) AS avg_response_min,
  SUM(a.acknowledged_at > a.response_deadline) AS overdue_count
FROM device_alarm a
WHERE a.acknowledged_at IS NOT NULL
GROUP BY a.alarm_level;
-- 实测结果：
--   CRITICAL  6 条  平均  4.5 分钟  超时 0
--   MAJOR     6 条  平均  8.3 分钟  超时 0
--   WARNING   5 条  平均 13.0 分钟  超时 0
--   INFO      1 条  平均 30.0 分钟  超时 0

-- 实现 B：CTE 先算每条响应时长，再分档统计
WITH response AS (
  SELECT
    a.alarm_level,
    TIMESTAMPDIFF(MINUTE, a.occurred_at, a.acknowledged_at) AS resp_min,
    (a.acknowledged_at > a.response_deadline) AS is_overdue
  FROM device_alarm a
  WHERE a.acknowledged_at IS NOT NULL
)
SELECT
  alarm_level,
  COUNT(*)                                        AS alarm_count,
  SUM(CASE WHEN resp_min <= 15 THEN 1 ELSE 0 END)  AS within_15min,
  SUM(CASE WHEN resp_min >  15 AND resp_min <= 30 THEN 1 ELSE 0 END) AS in_15_30min,
  SUM(CASE WHEN resp_min >  30 THEN 1 ELSE 0 END)  AS over_30min,
  SUM(is_overdue)                                 AS overdue_count
FROM response
GROUP BY alarm_level;
-- 实测结果：与 A 的 alarm_count 和 overdue_count 完全一致，另加了时长分档

-- 对比结论：
--   A 适合只要平均值的简洁报表；B 适合要「15 分钟内响应率」这类分档指标。
--   两者都只需扫 device_alarm 的 24 行，耗时可忽略。
--   注意 avg 用 TIMESTAMPDIFF 而非直接相减，避免 DATETIME 相减得到数值型
--   造成的精度与可读性问题。


-- =====================================================================
-- 索引设计说明（对应任务书「至少 4 个索引设计，用 EXPLAIN 核对」）
-- =====================================================================
-- 1. idx_reading_pile_time (pile_id, collected_at)
--    支撑：Q3 的每桩最新采集、Q4 的按桩按月统计、离线判定任务
--    证据：Q4 限定月份时 key=idx_reading_pile_time, partitions=p202610, rows≈4959
--
-- 2. uk_reading_sample (pile_id, gun_key, collected_at) 唯一
--    支撑：采集幂等，同一桩同一枪同一时刻只允许一条；重复上报由唯一键拒绝
--    证据：seed 重复执行时，重复 (pile_id, gun_id, collected_at) 会被直接拒绝
--
-- 3. idx_alarm_response_deadline (status, response_deadline)
--    支撑：Q2 的超时未响应扫描、v_alarm_sla_overdue 视图
--    证据：Q2 实测 key=idx_alarm_response_deadline, type=range, rows=1
--
-- 4. idx_alarm_status_level (status, alarm_level)
--    支撑：Q1 的等级分布、v_active_alarm_detail 的活动告警过滤
--    证据：按 status 过滤活动告警时走该索引前缀
--
-- 5. uk_device_alarm_active (active_alarm_key) 唯一
--    支撑：同一桩同一枪同一告警码同时只允许一条活动告警
--    证据：重复插入活动告警会被唯一索引拒绝，无需应用层加锁
--
-- 6. uk_work_order_active (active_alarm_id) 唯一
--    支撑：同一告警同时只允许一张活动工单（允许先后多次派单）
--    证据：sp_assign_work_order 先查活动工单再插入，唯一索引是最后一道防线
-- =====================================================================
