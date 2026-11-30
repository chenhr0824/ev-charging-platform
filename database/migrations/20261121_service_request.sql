CREATE TABLE IF NOT EXISTS service_request (
 id BIGINT UNSIGNED PRIMARY KEY AUTO_INCREMENT,
 kind ENUM('FAULT','REVIEW','CORPORATE','PRICE') NOT NULL,
 applicant BIGINT UNSIGNED NOT NULL,
 order_id BIGINT UNSIGNED NULL,
 fleet_id BIGINT UNSIGNED NULL,
 rating TINYINT UNSIGNED NULL,
 description VARCHAR(500) NOT NULL,
 status ENUM('PENDING','RESOLVED','APPROVED','REJECTED','PUBLISHED') NOT NULL,
 reply VARCHAR(500), reviewer BIGINT UNSIGNED, decided_at DATETIME(3),
 created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
 reviewed_order BIGINT UNSIGNED GENERATED ALWAYS AS (IF(kind='REVIEW',order_id,NULL)) STORED,
 UNIQUE KEY uk_one_review(reviewed_order),
 KEY ix_request_owner(applicant,id),
 FOREIGN KEY(applicant) REFERENCES sys_account(id),
 FOREIGN KEY(reviewer) REFERENCES sys_account(id),
 FOREIGN KEY(order_id) REFERENCES charging_order(id),
 FOREIGN KEY(fleet_id) REFERENCES fleet(id),
 CHECK ((kind IN ('FAULT','REVIEW') AND order_id IS NOT NULL AND fleet_id IS NULL)
 OR (kind IN ('CORPORATE','PRICE') AND fleet_id IS NOT NULL AND order_id IS NULL)),
 CHECK ((kind='REVIEW' AND rating IS NOT NULL AND rating BETWEEN 1 AND 5) OR (kind<>'REVIEW' AND rating IS NULL))
);
