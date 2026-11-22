-- Apply after database/init.sql and before starting the A backend.
-- Persists source event outcomes, including no-op refreshes. It does not rewrite existing data.
-- Use the database selected by the caller.
CREATE TABLE IF NOT EXISTS asset_event_receipt (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    source_module VARCHAR(32) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    source_event_id VARCHAR(64) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    operation VARCHAR(16) NOT NULL,
    request_fingerprint VARCHAR(160) CHARACTER SET utf8mb4 COLLATE utf8mb4_bin NOT NULL,
    gun_id BIGINT UNSIGNED NULL,
    pile_id BIGINT UNSIGNED NULL,
    actor_account_id BIGINT UNSIGNED NULL,
    result_json JSON NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE KEY uk_asset_event_receipt (source_module, source_event_id),
    CONSTRAINT fk_asset_event_receipt_gun FOREIGN KEY (gun_id) REFERENCES charging_gun(id),
    CONSTRAINT fk_asset_event_receipt_pile FOREIGN KEY (pile_id) REFERENCES charging_pile(id),
    CONSTRAINT chk_asset_event_receipt_target CHECK ((gun_id IS NOT NULL) + (pile_id IS NOT NULL) = 1),
    CONSTRAINT fk_asset_event_receipt_actor FOREIGN KEY (actor_account_id) REFERENCES sys_account(id),
    CONSTRAINT chk_asset_event_receipt_source CHECK (source_module IN ('ASSETS','BILLING','MONITORING')),
    CONSTRAINT chk_asset_event_receipt_operation CHECK (operation IN ('CLAIM','REFRESH','PILE_REFRESH'))
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_ai_ci;
