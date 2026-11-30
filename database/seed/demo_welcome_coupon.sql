-- Select the demo database after installing 20261121_membership_enrollment.sql.
INSERT INTO coupon_activity (
  activity_name, campaign_key, face_value, threshold_amount, valid_from, valid_to,
  total_quota, issued_count, status, created_by
)
SELECT '新车主首充券', 'WELCOME', 5.00, 10.00, '2020-01-01', '2099-01-01',
       100000, 0, 'ACTIVE', staff.id
FROM sys_account staff
WHERE staff.username = 'demo_staff_04' AND staff.account_type = 'STAFF'
  AND NOT EXISTS (SELECT 1 FROM coupon_activity WHERE campaign_key = 'WELCOME')
ON DUPLICATE KEY UPDATE campaign_key = coupon_activity.campaign_key;
