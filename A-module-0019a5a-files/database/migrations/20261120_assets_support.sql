-- Install after database/init.sql and 20261119_assets_event_receipt.sql.
-- Use the database selected by the caller.

CREATE TABLE IF NOT EXISTS asset_change_applied_snapshot (
    request_id BIGINT UNSIGNED NOT NULL PRIMARY KEY,
    after_data JSON NOT NULL,
    CONSTRAINT fk_asset_applied_snapshot_request FOREIGN KEY (request_id)
        REFERENCES asset_change_request(id) ON DELETE RESTRICT ON UPDATE RESTRICT
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;

DROP PROCEDURE IF EXISTS sp_install_assets_support_20261120;
DELIMITER $$
CREATE PROCEDURE sp_install_assets_support_20261120()
BEGIN
    -- MySQL applies this ALTER atomically. Existing receipts stay readable and
    -- legacy receipts without a known event time do not advance the watermark.
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.columns
        WHERE table_schema = DATABASE() AND table_name = 'asset_event_receipt'
          AND column_name = 'event_occurred_at'
    ) THEN
        ALTER TABLE asset_event_receipt
            DROP INDEX uk_asset_event_receipt,
            ADD COLUMN event_occurred_at DATETIME(3) NULL,
            ADD UNIQUE INDEX uk_asset_event_receipt_gun (source_module, source_event_id, gun_id),
            ADD UNIQUE INDEX uk_asset_event_receipt_pile (source_module, source_event_id, pile_id),
            ADD INDEX idx_asset_event_gun_time (gun_id, source_module, event_occurred_at),
            ADD INDEX idx_asset_event_pile_time (pile_id, source_module, event_occurred_at);
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.statistics
        WHERE table_schema = DATABASE() AND table_name = 'operator'
          AND index_name = 'idx_operator_enabled_id'
    ) THEN
        CREATE INDEX idx_operator_enabled_id ON operator(enabled, id);
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.statistics
        WHERE table_schema = DATABASE() AND table_name = 'station'
          AND index_name = 'idx_station_status_id'
    ) THEN
        CREATE INDEX idx_station_status_id ON station(status, id);
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.statistics
        WHERE table_schema = DATABASE() AND table_name = 'charging_gun'
          AND index_name = 'idx_gun_pile_status_id'
    ) THEN
        CREATE INDEX idx_gun_pile_status_id ON charging_gun(pile_id, status, id);
    END IF;

    -- The locking query reads this index in gun ID order without a filesort.
    IF NOT EXISTS (
        SELECT 1 FROM information_schema.statistics
        WHERE table_schema = DATABASE() AND table_name = 'charging_gun'
          AND index_name = 'idx_gun_pile_id'
    ) THEN
        CREATE INDEX idx_gun_pile_id ON charging_gun(pile_id, id);
    END IF;

    IF NOT EXISTS (
        SELECT 1 FROM information_schema.statistics
        WHERE table_schema = DATABASE() AND table_name = 'charging_pile'
          AND index_name = 'idx_pile_warranty_due'
    ) THEN
        CREATE INDEX idx_pile_warranty_due ON charging_pile(retired_at, warranty_expires_on);
    END IF;
END$$
DELIMITER ;
CALL sp_install_assets_support_20261120();
DROP PROCEDURE sp_install_assets_support_20261120;
