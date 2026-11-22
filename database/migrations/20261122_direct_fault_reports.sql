DROP PROCEDURE IF EXISTS sp_install_direct_fault_reports;
DELIMITER $$
CREATE PROCEDURE sp_install_direct_fault_reports()
BEGIN
  IF NOT EXISTS (
      SELECT 1 FROM information_schema.columns
      WHERE table_schema=DATABASE() AND table_name='service_request' AND column_name='gun_id'
  ) THEN
    ALTER TABLE service_request
      DROP CHECK service_request_chk_1,
      ADD COLUMN gun_id BIGINT UNSIGNED NULL,
      ADD COLUMN operator_id_snapshot BIGINT UNSIGNED NULL,
      ADD CONSTRAINT fk_service_request_gun FOREIGN KEY (gun_id) REFERENCES charging_gun(id),
      ADD CONSTRAINT fk_service_request_operator FOREIGN KEY (operator_id_snapshot) REFERENCES `operator`(id),
      ADD CONSTRAINT chk_service_request_subject CHECK (
        (kind='FAULT' AND fleet_id IS NULL AND (
          (order_id IS NOT NULL AND gun_id IS NULL AND operator_id_snapshot IS NULL)
          OR (order_id IS NULL AND gun_id IS NOT NULL AND operator_id_snapshot IS NOT NULL)
        ))
        OR (kind='REVIEW' AND order_id IS NOT NULL AND fleet_id IS NULL
            AND gun_id IS NULL AND operator_id_snapshot IS NULL)
        OR (kind IN ('CORPORATE','PRICE') AND fleet_id IS NOT NULL AND order_id IS NULL
            AND gun_id IS NULL AND operator_id_snapshot IS NULL)
      );
  END IF;
END$$
DELIMITER ;
CALL sp_install_direct_fault_reports();
DROP PROCEDURE sp_install_direct_fault_reports;
