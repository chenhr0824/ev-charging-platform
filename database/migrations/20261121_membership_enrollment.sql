DROP PROCEDURE IF EXISTS sp_install_membership_enrollment;
DELIMITER $$
CREATE PROCEDURE sp_install_membership_enrollment()
BEGIN
  IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
      AND table_name='member_user' AND column_name='legal_name_cipher') THEN
    ALTER TABLE member_user ADD legal_name_cipher VARBINARY(512),
      ADD verification_ref_cipher VARBINARY(512), ADD reviewed_by BIGINT UNSIGNED,
      ADD reviewed_at DATETIME(3), ADD FOREIGN KEY(reviewed_by) REFERENCES sys_account(id);
  END IF;
  IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
      AND table_name='coupon_activity' AND column_name='campaign_key') THEN
    ALTER TABLE coupon_activity ADD campaign_key VARCHAR(32), ADD UNIQUE KEY uk_campaign_key(campaign_key);
  END IF;
END$$
DELIMITER ;
CALL sp_install_membership_enrollment();
DROP PROCEDURE sp_install_membership_enrollment;
