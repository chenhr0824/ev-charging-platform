CREATE TABLE IF NOT EXISTS settlement_action_log (
    id BIGINT UNSIGNED NOT NULL AUTO_INCREMENT PRIMARY KEY,
    resource_type VARCHAR(32) NOT NULL,
    resource_id BIGINT UNSIGNED NOT NULL,
    action_type VARCHAR(32) NOT NULL,
    reason VARCHAR(500) NOT NULL,
    actor_account_id BIGINT UNSIGNED NOT NULL,
    created_at DATETIME(3) NOT NULL DEFAULT CURRENT_TIMESTAMP(3),
    INDEX (resource_type,resource_id),
    FOREIGN KEY (actor_account_id) REFERENCES sys_account(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;

CREATE TABLE IF NOT EXISTS settlement_line_source (
    line_id BIGINT UNSIGNED PRIMARY KEY,
    source_facts JSON NOT NULL,
    FOREIGN KEY (line_id) REFERENCES settlement_line(id)
) ENGINE=InnoDB DEFAULT CHARSET=utf8mb4;
