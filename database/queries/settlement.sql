-- 每行对应一笔订单在北京时间一个自然月的实际电量、收款与退款。
-- 对照既有结算明细；包含遗漏的订单以及没有交易依据的多余明细。
WITH events AS (
    SELECT id AS order_id, end_time AS occurred_at, energy_kwh, 0 AS paid, 0 AS refunded
    FROM charging_order WHERE end_time IS NOT NULL
    UNION ALL
    SELECT order_id, paid_at, 0, amount, 0 FROM payment_record
    UNION ALL
    SELECT order_id, completed_at, 0, 0, amount FROM payment_refund WHERE status = 'SUCCEEDED'
), facts AS (
    SELECT s.id AS settlement_id, e.order_id,
           SUM(e.energy_kwh) AS energy, SUM(e.paid) AS paid, SUM(e.refunded) AS refunded
    FROM events e JOIN charging_order o ON o.id = e.order_id
    JOIN settlement s ON s.station_id = o.station_id_snapshot AND s.operator_id = o.operator_id_snapshot
      AND e.occurred_at >= s.period_start - INTERVAL 8 HOUR
      AND e.occurred_at < s.period_start + INTERVAL 1 MONTH - INTERVAL 8 HOUR
    GROUP BY s.id, e.order_id
), keys_to_check AS (
    SELECT settlement_id, order_id FROM facts
    UNION
    SELECT settlement_id, order_id FROM settlement_line
)
SELECT k.settlement_id, k.order_id,
       CASE WHEN l.id IS NULL THEN 'MISSING_LINE' WHEN f.order_id IS NULL THEN 'EXTRA_LINE'
            ELSE 'VALUE_MISMATCH' END AS difference,
       COALESCE(f.energy,0)-COALESCE(l.energy_kwh,0) AS energy_delta,
       COALESCE(f.paid,0)-COALESCE(l.paid_amount,0) AS paid_delta,
       COALESCE(f.refunded,0)-COALESCE(l.refund_amount,0) AS refund_delta
FROM keys_to_check k LEFT JOIN facts f USING (settlement_id,order_id)
LEFT JOIN settlement_line l USING (settlement_id,order_id)
WHERE f.order_id IS NULL OR l.id IS NULL OR f.energy <> l.energy_kwh
   OR f.paid <> l.paid_amount OR f.refunded <> l.refund_amount
ORDER BY k.settlement_id,k.order_id;
