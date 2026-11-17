-- E 结算与对账。先建 A 的 operator、station，B 的 charging_order 和 D 的 member_user、sys_account。
-- 在目标数据库执行，使用 InnoDB，连接时区为 UTC。

CREATE TABLE settlement (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    operator_id BIGINT UNSIGNED NOT NULL,
    station_id BIGINT UNSIGNED NOT NULL,
    period_start DATE NOT NULL,
    status VARCHAR(24) NOT NULL,
    version_no INT UNSIGNED NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE (operator_id, station_id, period_start),
    CHECK (DAYOFMONTH(period_start) = 1),
    CHECK (version_no >= 1),
    CHECK (status IN ('DRAFT','RECONCILING','PENDING_CONFIRMATION','CONFIRMED','REJECTED')),
    FOREIGN KEY (operator_id) REFERENCES `operator` (id),
    FOREIGN KEY (station_id) REFERENCES `station` (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE settlement_version (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    settlement_id BIGINT UNSIGNED NOT NULL,
    version_no INT UNSIGNED NOT NULL,
    snapshot JSON NOT NULL,
    payable_amount DECIMAL(14,2) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE (settlement_id, version_no),
    CHECK (version_no >= 1),
    CHECK (JSON_CONTAINS_PATH(snapshot, 'all', '$.lines', '$.differences', '$.adjustments') AND JSON_TYPE(snapshot->'$.lines') = 'ARRAY' AND JSON_TYPE(snapshot->'$.differences') = 'ARRAY' AND JSON_TYPE(snapshot->'$.adjustments') = 'ARRAY'),
    FOREIGN KEY (settlement_id) REFERENCES `settlement` (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE settlement_line (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    settlement_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    energy_kwh DECIMAL(14,3) NOT NULL,
    paid_amount DECIMAL(14,2) NOT NULL,
    refund_amount DECIMAL(14,2) NOT NULL,
    electric_share DECIMAL(14,2) NOT NULL,
    service_share DECIMAL(14,2) NOT NULL,
    platform_fee DECIMAL(14,2) NOT NULL,
    basis_ref VARCHAR(128) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE (settlement_id, order_id),
    CHECK (energy_kwh >= 0 AND paid_amount >= 0 AND refund_amount >= 0),
    FOREIGN KEY (settlement_id) REFERENCES `settlement` (id),
    FOREIGN KEY (order_id) REFERENCES `charging_order` (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE reconciliation_difference (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    line_id BIGINT UNSIGNED NOT NULL,
    difference_type VARCHAR(24) NOT NULL,
    amount_delta DECIMAL(14,2) NOT NULL,
    energy_delta_kwh DECIMAL(14,3) NULL,
    finding VARCHAR(500) NOT NULL,
    resolution VARCHAR(500) NULL,
    status VARCHAR(16) NOT NULL,
    found_at DATETIME(3) NOT NULL,
    resolved_at DATETIME(3) NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CHECK (difference_type IN ('ENERGY','PRICE','PAYMENT')),
    CHECK (difference_type <> 'ENERGY' OR energy_delta_kwh IS NOT NULL),
    CHECK (status IN ('OPEN','IN_REVIEW','RESOLVED','CLOSED')),
    CHECK (status NOT IN ('RESOLVED','CLOSED') OR (resolved_at IS NOT NULL AND resolution IS NOT NULL)),
    FOREIGN KEY (line_id) REFERENCES `settlement_line` (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE settlement_adjustment (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    difference_id BIGINT UNSIGNED NOT NULL,
    amount_delta DECIMAL(14,2) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    proposed_by_account_id BIGINT UNSIGNED NOT NULL,
    proposed_at DATETIME(3) NOT NULL,
    version_no INT UNSIGNED NOT NULL,
    status VARCHAR(16) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    CHECK (amount_delta <> 0 AND version_no >= 1),
    CHECK (status IN ('PROPOSED','APPLIED','VOID')),
    FOREIGN KEY (difference_id) REFERENCES `reconciliation_difference` (id),
    FOREIGN KEY (proposed_by_account_id) REFERENCES `sys_account` (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE settlement_confirmation (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    settlement_id BIGINT UNSIGNED NOT NULL,
    version_no INT UNSIGNED NOT NULL,
    party VARCHAR(12) NOT NULL,
    decision VARCHAR(8) NOT NULL,
    actor_account_id BIGINT UNSIGNED NOT NULL,
    comment VARCHAR(500) NULL,
    decided_at DATETIME(3) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE (settlement_id, version_no, party),
    CHECK (party IN ('PLATFORM','OPERATOR')),
    CHECK (decision IN ('APPROVE','REJECT')),
    CHECK (decision <> 'REJECT' OR NULLIF(TRIM(comment),'') IS NOT NULL),
    FOREIGN KEY (settlement_id, version_no) REFERENCES settlement_version (settlement_id, version_no),
    FOREIGN KEY (actor_account_id) REFERENCES `sys_account` (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE settlement_invoice (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    settlement_id BIGINT UNSIGNED NOT NULL,
    version_no INT UNSIGNED NOT NULL,
    invoice_no VARCHAR(64) NOT NULL,
    kind VARCHAR(8) NOT NULL,
    original_id BIGINT UNSIGNED NULL,
    title VARCHAR(128) NOT NULL,
    tax_no_cipher VARBINARY(256) NULL,
    tax_no_mask VARCHAR(32) NULL,
    amount DECIMAL(14,2) NOT NULL,
    issued_at DATETIME(3) NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    UNIQUE (invoice_no),
    UNIQUE (id, settlement_id),
    FOREIGN KEY (original_id, settlement_id) REFERENCES settlement_invoice (id, settlement_id),
    CHECK (amount > 0),
    CHECK ((kind = 'BLUE' AND original_id IS NULL) OR (kind = 'RED' AND original_id IS NOT NULL)),
    FOREIGN KEY (settlement_id, version_no) REFERENCES settlement_version (settlement_id, version_no)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TABLE customer_invoice_record (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    application_no VARCHAR(32) NOT NULL,
    member_user_id BIGINT UNSIGNED NOT NULL,
    order_id BIGINT UNSIGNED NOT NULL,
    invoice_no VARCHAR(64) NULL,
    kind VARCHAR(8) NOT NULL,
    blue_order_id BIGINT UNSIGNED GENERATED ALWAYS AS (IF(kind = 'BLUE', order_id, NULL)) STORED,
    original_id BIGINT UNSIGNED NULL,
    title VARCHAR(128) NOT NULL,
    tax_no_cipher VARBINARY(256) NULL,
    tax_no_mask VARCHAR(32) NULL,
    delivery_email_cipher VARBINARY(256) NOT NULL,
    delivery_email_mask VARCHAR(128) NOT NULL,
    amount DECIMAL(14,2) NOT NULL,
    status VARCHAR(16) NOT NULL,
    applied_at DATETIME(3) NOT NULL,
    issued_at DATETIME(3) NULL,
    file_reference VARCHAR(255) NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    updated_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3) ON UPDATE CURRENT_TIMESTAMP(3),
    UNIQUE (application_no),
    UNIQUE (invoice_no),
    UNIQUE (blue_order_id),
    UNIQUE (id, order_id, member_user_id),
    FOREIGN KEY (original_id, order_id, member_user_id) REFERENCES customer_invoice_record (id, order_id, member_user_id),
    CHECK (status IN ('APPLIED','PROCESSING','ISSUED','REJECTED','VOIDED')),
    CHECK (status <> 'ISSUED' OR (issued_at IS NOT NULL AND invoice_no IS NOT NULL)),
    CHECK (amount > 0),
    CHECK ((kind = 'BLUE' AND original_id IS NULL) OR (kind = 'RED' AND original_id IS NOT NULL)),
    FOREIGN KEY (member_user_id) REFERENCES `member_user` (id),
    FOREIGN KEY (order_id) REFERENCES `charging_order` (id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4 COLLATE=utf8mb4_0900_as_cs;

CREATE TRIGGER settlement_version_block_update
BEFORE UPDATE ON settlement_version FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Settlement review snapshots are immutable';

CREATE TRIGGER settlement_version_block_delete
BEFORE DELETE ON settlement_version FOR EACH ROW
SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Settlement review snapshots are immutable';
