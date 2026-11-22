-- Install after database/init.sql and the A migrations.
-- Select the target database before installing these objects.

-- Aggregate at each device grain before joining to the station.
CREATE OR REPLACE SQL SECURITY INVOKER VIEW v_station_facility_status AS
SELECT s.id AS station_id, s.station_code, s.station_name, s.status AS station_status,
       o.id AS operator_id, o.operator_code, o.operator_name,
       COALESCE(p.pile_count, 0) AS pile_count,
       COALESCE(p.idle_count, 0) AS pile_idle_count,
       COALESCE(p.occupied_count, 0) AS pile_occupied_count,
       COALESCE(p.fault_count, 0) AS pile_fault_count,
       COALESCE(p.offline_count, 0) AS pile_offline_count,
       COALESCE(g.gun_count, 0) AS gun_count,
       COALESCE(g.idle_count, 0) AS gun_idle_count,
       COALESCE(g.occupied_count, 0) AS gun_occupied_count,
       COALESCE(g.fault_count, 0) AS gun_fault_count,
       COALESCE(g.offline_count, 0) AS gun_offline_count
FROM station s
JOIN operator o ON o.id = s.operator_id
LEFT JOIN (
    SELECT station_id, COUNT(*) AS pile_count,
           SUM(status = 'IDLE') AS idle_count, SUM(status = 'OCCUPIED') AS occupied_count,
           SUM(status = 'FAULT') AS fault_count, SUM(status = 'OFFLINE') AS offline_count
    FROM charging_pile
    GROUP BY station_id
) p ON p.station_id = s.id
LEFT JOIN (
    SELECT parent.station_id, COUNT(*) AS gun_count,
           SUM(gun.status = 'IDLE') AS idle_count, SUM(gun.status = 'OCCUPIED') AS occupied_count,
           SUM(gun.status = 'FAULT') AS fault_count, SUM(gun.status = 'OFFLINE') AS offline_count
    FROM charging_gun gun
    JOIN charging_pile parent ON parent.id = gun.pile_id
    GROUP BY parent.station_id
) g ON g.station_id = s.id;

-- Read-only candidate list. The locking facade performs the definitive acceptance
-- and availability checks before opening a new order.
-- An enabled, positive C offline rule is required to establish communication.
CREATE OR REPLACE SQL SECURITY INVOKER VIEW v_available_charging_gun AS
SELECT g.id AS gun_id, g.gun_code, g.gun_no, g.gun_type, g.interface_standard, g.max_power_kw,
       p.id AS pile_id, p.pile_code, p.rated_power_kw, s.id AS station_id, s.station_code,
       s.station_name, o.id AS operator_id, o.operator_code, 1 AS available
FROM charging_gun g
JOIN charging_pile p ON p.id = g.pile_id
JOIN station s ON s.id = p.station_id
JOIN operator o ON o.id = s.operator_id
JOIN alarm_rule offline_rule ON offline_rule.alarm_code = 'PILE_OFFLINE'
                            AND offline_rule.enabled = 1
                            AND offline_rule.offline_threshold_seconds > 0
JOIN pile_acceptance a ON a.id = (
    SELECT latest.id
    FROM pile_acceptance latest
    WHERE latest.pile_id = p.id
    ORDER BY latest.accepted_at DESC, latest.id DESC
    LIMIT 1
)
WHERE g.status = 'IDLE'
  AND g.enabled = 1 AND g.retired_at IS NULL
  AND p.enabled = 1 AND p.retired_at IS NULL
  AND s.status = 'OPERATING' AND o.enabled = 1
  AND p.last_heartbeat_at >= UTC_TIMESTAMP(3) - INTERVAL offline_rule.offline_threshold_seconds SECOND
  AND p.last_heartbeat_at <= UTC_TIMESTAMP(3) + INTERVAL 1 SECOND
  AND (p.status NOT IN ('FAULT', 'OFFLINE') OR EXISTS (
      SELECT 1 FROM charging_gun sibling
      WHERE sibling.pile_id = p.id AND sibling.id <> g.id AND sibling.status = p.status
  ))
  AND a.protocol_test_result = 'PASS' AND a.acceptance_result = 'PASS'
  AND a.accepted_at <= UTC_TIMESTAMP(3)
  AND NOT EXISTS (
      SELECT 1 FROM charging_gun added
      WHERE added.pile_id = p.id AND added.created_at > a.accepted_at
  )
  AND NOT EXISTS (
      SELECT 1 FROM asset_change_request c
      LEFT JOIN charging_gun target_gun ON target_gun.id = c.gun_id
      WHERE c.status = 'APPLIED' AND c.applied_at > a.accepted_at
        AND (c.pile_id = p.id OR target_gun.pile_id = p.id
             OR JSON_UNQUOTE(JSON_EXTRACT(c.before_data, '$.pile_id')) = CAST(p.id AS CHAR))
        AND (
            c.change_type IN ('RETROFIT', 'MIGRATE')
            OR (c.change_type = 'RETIRE' AND c.gun_id IS NOT NULL)
            OR (c.change_type = 'MODIFY' AND JSON_CONTAINS_PATH(c.requested_data, 'one',
                '$.model', '$.ratedPowerKw', '$.gunCapacity', '$.communicationProtocol', '$.gunNo', '$.gunType',
                '$.interfaceStandard', '$.maxPowerKw', '$.rated_power_kw', '$.gun_capacity',
                '$.communication_protocol',
                '$.gun_no', '$.gun_type', '$.interface_standard', '$.max_power_kw'))
        )
  )
  AND NOT EXISTS (SELECT 1 FROM charging_order ord WHERE ord.active_gun_id = g.id)
  AND NOT EXISTS (
      SELECT 1 FROM device_alarm alarm
      WHERE alarm.pile_id = p.id AND (alarm.gun_id IS NULL OR alarm.gun_id = g.id)
        AND alarm.status IN ('OPEN', 'ACKNOWLEDGED', 'PROCESSING')
        AND (alarm.alarm_code = 'PILE_OFFLINE' OR alarm.alarm_level IN ('MAJOR', 'CRITICAL'))
  );

-- A migration can change current ownership. Label these live parent fields accordingly.
CREATE OR REPLACE SQL SECURITY INVOKER VIEW v_asset_status_history AS
SELECT 'PILE' AS target_type, h.pile_id AS target_id, h.id AS history_id, h.pile_id,
       p.station_id AS current_station_id, s.operator_id AS current_operator_id,
       h.old_status, h.new_status, h.occurred_at, h.recorded_at, h.source_module,
       h.source_event_id, h.reason, h.actor_account_id
FROM pile_status_history h
JOIN charging_pile p ON p.id = h.pile_id
JOIN station s ON s.id = p.station_id
UNION ALL
SELECT 'GUN', h.gun_id, h.id, g.pile_id, p.station_id, s.operator_id,
       h.old_status, h.new_status, h.occurred_at, h.recorded_at, h.source_module,
       h.source_event_id, h.reason, h.actor_account_id
FROM gun_status_history h
JOIN charging_gun g ON g.id = h.gun_id
JOIN charging_pile p ON p.id = g.pile_id
JOIN station s ON s.id = p.station_id;

-- Includes expired warranties and active warranties due in the next 30 calendar days.
CREATE OR REPLACE SQL SECURITY INVOKER VIEW v_pile_warranty_due AS
SELECT p.id AS pile_id, p.pile_code, p.model, p.station_id, s.station_name,
       s.operator_id, p.warranty_expires_on,
       DATEDIFF(p.warranty_expires_on, UTC_DATE()) AS days_remaining
FROM charging_pile p
JOIN station s ON s.id = p.station_id
WHERE p.retired_at IS NULL AND p.warranty_expires_on <= UTC_DATE() + INTERVAL 30 DAY;

DROP TRIGGER IF EXISTS trg_gun_validate_insert;
DROP TRIGGER IF EXISTS trg_gun_validate_update;
DROP TRIGGER IF EXISTS trg_pile_validate_capacity_power;
DROP PROCEDURE IF EXISTS sp_register_charging_gun;

DELIMITER $$

CREATE TRIGGER trg_gun_validate_insert
BEFORE INSERT ON charging_gun
FOR EACH ROW
BEGIN
    DECLARE parent_capacity SMALLINT DEFAULT NULL;
    DECLARE parent_power DECIMAL(8,2);
    DECLARE parent_retired_at DATETIME(3);
    SELECT gun_capacity, rated_power_kw, retired_at
      INTO parent_capacity, parent_power, parent_retired_at
      FROM charging_pile WHERE id = NEW.pile_id FOR UPDATE;

    IF parent_capacity IS NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Charging pile does not exist';
    END IF;
    IF parent_retired_at IS NOT NULL AND NEW.retired_at IS NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Charging pile is retired';
    END IF;
    -- A bounded sequence combined with uk_gun_pile_no also bounds the gun count.
    IF NEW.gun_no < 1 OR NEW.gun_no > parent_capacity THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Gun number exceeds the pile capacity';
    END IF;
    IF NEW.max_power_kw > parent_power THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Gun power exceeds the pile rating';
    END IF;
END$$

CREATE TRIGGER trg_gun_validate_update
BEFORE UPDATE ON charging_gun
FOR EACH ROW
BEGIN
    DECLARE parent_capacity SMALLINT DEFAULT NULL;
    DECLARE parent_power DECIMAL(8,2);
    DECLARE parent_retired_at DATETIME(3);
    DECLARE old_parent BIGINT UNSIGNED;

    IF NEW.pile_id <> OLD.pile_id OR NEW.gun_no <> OLD.gun_no
       OR NEW.max_power_kw <> OLD.max_power_kw THEN
        IF NEW.pile_id > OLD.pile_id THEN
            SELECT id INTO old_parent FROM charging_pile WHERE id = OLD.pile_id FOR UPDATE;
        END IF;
        SELECT gun_capacity, rated_power_kw, retired_at
          INTO parent_capacity, parent_power, parent_retired_at
          FROM charging_pile WHERE id = NEW.pile_id FOR UPDATE;
        IF NEW.pile_id < OLD.pile_id THEN
            SELECT id INTO old_parent FROM charging_pile WHERE id = OLD.pile_id FOR UPDATE;
        END IF;

        IF parent_capacity IS NULL THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Charging pile does not exist';
        END IF;
        IF NEW.pile_id <> OLD.pile_id AND parent_retired_at IS NOT NULL THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Charging pile is retired';
        END IF;
        IF NEW.gun_no < 1 OR NEW.gun_no > parent_capacity THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Gun number exceeds the pile capacity';
        END IF;
        IF NEW.max_power_kw > parent_power THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Gun power exceeds the pile rating';
        END IF;
    END IF;
END$$

CREATE TRIGGER trg_pile_validate_capacity_power
BEFORE UPDATE ON charging_pile
FOR EACH ROW
BEGIN
    DECLARE invalid_gun BIGINT UNSIGNED DEFAULT NULL;

    IF NEW.gun_capacity < OLD.gun_capacity OR NEW.rated_power_kw < OLD.rated_power_kw THEN
        SELECT id INTO invalid_gun
          FROM charging_gun
          WHERE pile_id = OLD.id AND (gun_no > NEW.gun_capacity OR max_power_kw > NEW.rated_power_kw)
          LIMIT 1 FOR UPDATE;
        IF invalid_gun IS NOT NULL THEN
            SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Existing gun exceeds the new pile capacity or rating';
        END IF;
    END IF;
END$$

-- Call inside an explicit transaction and roll back on any error. This is an
-- alternative registration entry point with its own initial history. Spring's
-- registration service performs the two writes on its existing path.
CREATE PROCEDURE sp_register_charging_gun(
    IN p_pile_id BIGINT UNSIGNED, IN p_gun_code VARCHAR(64), IN p_gun_no SMALLINT,
    IN p_gun_type VARCHAR(16), IN p_interface_standard VARCHAR(100),
    IN p_max_power_kw DECIMAL(8,2), IN p_actor_account_id BIGINT UNSIGNED,
    IN p_source_event_id VARCHAR(64), OUT p_gun_id BIGINT UNSIGNED
)
SQL SECURITY INVOKER
BEGIN
    DECLARE parent_id BIGINT UNSIGNED DEFAULT NULL;
    DECLARE registered_at DATETIME(3);
    SELECT id INTO parent_id FROM charging_pile WHERE id = p_pile_id FOR UPDATE;
    IF parent_id IS NULL THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Charging pile does not exist';
    END IF;
    IF p_actor_account_id IS NULL OR p_actor_account_id = 0
        OR p_source_event_id IS NULL OR CHAR_LENGTH(TRIM(p_source_event_id)) = 0 THEN
        SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT = 'Registration requires an actor and source event';
    END IF;

    SET registered_at = UTC_TIMESTAMP(3);
    INSERT INTO charging_gun (
        gun_code, pile_id, gun_no, gun_type, interface_standard, max_power_kw,
        status, enabled, created_at, updated_at
    ) VALUES (
        UPPER(TRIM(p_gun_code)), p_pile_id, p_gun_no, p_gun_type, TRIM(p_interface_standard),
        p_max_power_kw, 'OFFLINE', 0, registered_at, registered_at
    );
    SET p_gun_id = LAST_INSERT_ID();
    INSERT INTO gun_status_history (
        gun_id, old_status, new_status, occurred_at, recorded_at,
        source_module, source_event_id, reason, actor_account_id
    ) VALUES (
        p_gun_id, NULL, 'OFFLINE', registered_at, registered_at,
        'ASSETS', p_source_event_id, 'REGISTER_GUN', p_actor_account_id
    );
END$$

DELIMITER ;
