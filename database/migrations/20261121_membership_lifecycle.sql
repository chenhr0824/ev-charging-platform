-- Select the target database before running. Existing seed members are not enrolled automatically.
CREATE TABLE IF NOT EXISTS membership_onboarding (
  user_id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
  welcome_issue_id BIGINT UNSIGNED NULL UNIQUE,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  CONSTRAINT fk_onboarding_member FOREIGN KEY (user_id) REFERENCES member_user(id),
  CONSTRAINT fk_onboarding_issue FOREIGN KEY (welcome_issue_id) REFERENCES coupon_issue(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS membership_verification (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT UNSIGNED NOT NULL,
  name_cipher VARBINARY(256) NOT NULL,
  name_mask VARCHAR(64) NOT NULL,
  document_cipher VARBINARY(256) NOT NULL,
  document_mask VARCHAR(64) NOT NULL,
  document_hash CHAR(64) NOT NULL,
  status VARCHAR(20) NOT NULL,
  submitted_at DATETIME(3) NOT NULL,
  reviewed_at DATETIME(3) NULL,
  reviewed_by BIGINT UNSIGNED NULL,
  review_note VARCHAR(255) NULL,
  KEY idx_verification_user (user_id, id),
  KEY idx_verification_status (status, id),
  CONSTRAINT fk_verification_member FOREIGN KEY (user_id) REFERENCES member_user(id),
  CONSTRAINT fk_verification_reviewer FOREIGN KEY (reviewed_by) REFERENCES sys_account(id),
  CONSTRAINT chk_verification_status CHECK (status IN ('PENDING','VERIFIED','REJECTED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS membership_welcome_config (
  id TINYINT NOT NULL PRIMARY KEY,
  activity_id BIGINT UNSIGNED NULL,
  CONSTRAINT chk_welcome_singleton CHECK (id = 1),
  CONSTRAINT fk_welcome_activity FOREIGN KEY (activity_id) REFERENCES coupon_activity(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
INSERT INTO membership_welcome_config(id, activity_id) VALUES (1, NULL)
  ON DUPLICATE KEY UPDATE id=id;

CREATE TABLE IF NOT EXISTS membership_fleet_invitation (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT UNSIGNED NOT NULL,
  fleet_id BIGINT UNSIGNED NOT NULL,
  status VARCHAR(20) NOT NULL,
  created_by BIGINT UNSIGNED NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  resolved_at DATETIME(3) NULL,
  pending_user_id BIGINT UNSIGNED GENERATED ALWAYS AS (IF(status = 'PENDING', user_id, NULL)) STORED,
  UNIQUE KEY uk_fleet_invitation_pending (pending_user_id),
  CONSTRAINT fk_fleet_invitation_member FOREIGN KEY (user_id) REFERENCES member_user(id),
  CONSTRAINT fk_fleet_invitation_fleet FOREIGN KEY (fleet_id) REFERENCES fleet(id),
  CONSTRAINT fk_fleet_invitation_actor FOREIGN KEY (created_by) REFERENCES sys_account(id),
  CONSTRAINT chk_fleet_invitation_status CHECK (status IN ('PENDING','ACCEPTED','DECLINED','CANCELLED'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

CREATE TABLE IF NOT EXISTS membership_fleet_history (
  id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
  user_id BIGINT UNSIGNED NOT NULL,
  from_fleet_id BIGINT UNSIGNED NULL,
  to_fleet_id BIGINT UNSIGNED NULL,
  actor_account_id BIGINT UNSIGNED NOT NULL,
  created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
  KEY idx_fleet_history_member (user_id, id),
  CONSTRAINT fk_fleet_history_member FOREIGN KEY (user_id) REFERENCES member_user(id),
  CONSTRAINT fk_fleet_history_from FOREIGN KEY (from_fleet_id) REFERENCES fleet(id),
  CONSTRAINT fk_fleet_history_to FOREIGN KEY (to_fleet_id) REFERENCES fleet(id),
  CONSTRAINT fk_fleet_history_actor FOREIGN KEY (actor_account_id) REFERENCES sys_account(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
