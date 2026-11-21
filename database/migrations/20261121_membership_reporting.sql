-- Select the intended database before running this migration.
-- Reporting view only; it does not install the legacy business triggers or procedures.
CREATE OR REPLACE VIEW v_coupon_activity_redemption_rate AS
SELECT a.id AS activity_id, a.activity_name, a.status AS activity_status, a.total_quota,
       a.issued_count, COUNT(i.id) AS actual_issued_count, COUNT(r.id) AS redeemed_count,
       ROUND(COUNT(r.id) / NULLIF(COUNT(i.id), 0) * 100, 2) AS redemption_rate_pct
FROM coupon_activity a
LEFT JOIN coupon_issue i ON i.activity_id = a.id
LEFT JOIN coupon_redemption r ON r.issue_id = i.id
GROUP BY a.id, a.activity_name, a.status, a.total_quota, a.issued_count;
