-- Read-only. Select the intended ev_charging demo schema first.
SELECT DATABASE() AS target_schema, @@port AS mysql_port, VERSION() AS mysql_version, @@server_uuid AS server_id;
SELECT a.id, a.username, a.account_type, a.status,
       COALESCE(GROUP_CONCAT(DISTINCT r.role_code ORDER BY r.role_code), '') AS assigned_roles,
       COUNT(DISTINCT IF(r.status='ACTIVE' AND p.permission_code NOT LIKE 'test:action:%', p.id, NULL)) AS effective_count,
       COALESCE(GROUP_CONCAT(DISTINCT IF(r.status='ACTIVE' AND p.permission_code NOT LIKE 'test:action:%',
           p.permission_code, NULL) ORDER BY p.permission_code), '') AS effective_permissions
FROM sys_account a
LEFT JOIN sys_user_role u ON u.account_id=a.id
LEFT JOIN sys_role r ON r.id=u.role_id
LEFT JOIN sys_role_permission rp ON rp.role_id=r.id
LEFT JOIN sys_permission p ON p.id=rp.permission_id
WHERE a.id IN (1,43,44) OR a.username IN ('demo_owner_01','demo_staff_03','demo_staff_04')
GROUP BY a.id,a.username,a.account_type,a.status ORDER BY a.id;
SELECT r.role_code, COUNT(DISTINCT ur.account_id) AS other_role_members
FROM sys_role r
LEFT JOIN sys_user_role ur ON ur.role_id=r.id AND ur.account_id <>
    CASE r.role_code WHEN 'OWNER' THEN 1 WHEN 'OPS' THEN 43 WHEN 'ADMIN' THEN 44 END
WHERE r.role_code IN ('OWNER','OPS','ADMIN')
GROUP BY r.role_code ORDER BY r.role_code;
