INSERT INTO service_request(kind,applicant,fleet_id,description,status)
SELECT 'CORPORATE',f.account_id,f.id,'演示申请：按自然月汇总车队账单','PENDING'
FROM fleet f JOIN sys_account a ON a.id=f.account_id
WHERE a.username LIKE 'demo_fleet_%' AND f.id BETWEEN 1 AND 20
AND NOT EXISTS (SELECT 1 FROM service_request r WHERE r.applicant=f.account_id AND r.description='演示申请：按自然月汇总车队账单');
