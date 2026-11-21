-- Run once during a maintenance window, on the selected existing or new database.
DROP PROCEDURE IF EXISTS sp_upgrade_station_periods;
DELIMITER $$
CREATE PROCEDURE sp_upgrade_station_periods()
BEGIN
  DECLARE first_station BIGINT UNSIGNED;
  IF NOT EXISTS (SELECT 1 FROM information_schema.columns WHERE table_schema=DATABASE()
                 AND table_name='charging_time_period' AND column_name='station_id') THEN
    SELECT MIN(id) INTO first_station FROM station;
    IF first_station IS NULL AND EXISTS (SELECT 1 FROM charging_time_period) THEN
      SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='Create the first station before upgrading a populated global schedule';
    END IF;
    ALTER TABLE charging_rule DROP FOREIGN KEY fk_charging_rule_period;
    ALTER TABLE charging_time_period ADD COLUMN station_id BIGINT UNSIGNED NULL AFTER id,
      DROP INDEX uk_charging_time_period_type, ADD UNIQUE KEY uk_charging_time_period_type(station_id,time_type);
    UPDATE charging_time_period SET station_id=first_station;
    INSERT INTO charging_time_period(station_id,time_type,start_time,end_time,updated_at)
      SELECT s.id,t.time_type,t.start_time,t.end_time,t.updated_at FROM station s
      CROSS JOIN charging_time_period t WHERE t.station_id=first_station AND s.id<>first_station;
    ALTER TABLE charging_time_period MODIFY station_id BIGINT UNSIGNED NOT NULL,
      ADD CONSTRAINT fk_period_station FOREIGN KEY (station_id) REFERENCES station(id) ON DELETE CASCADE;
    ALTER TABLE charging_rule ADD CONSTRAINT fk_charging_rule_period FOREIGN KEY (station_id,time_type)
      REFERENCES charging_time_period(station_id,time_type);
  END IF;
END$$
DELIMITER ;
CALL sp_upgrade_station_periods();
DROP PROCEDURE sp_upgrade_station_periods;
DROP TRIGGER IF EXISTS trg_station_default_periods;
-- Each new station starts with a complete Shanghai-local daily schedule.
CREATE TRIGGER trg_station_default_periods AFTER INSERT ON station FOR EACH ROW
INSERT INTO charging_time_period (station_id, time_type, start_time, end_time) VALUES
    (NEW.id,'VALLEY','00:00:00','08:00:00'),
    (NEW.id,'FLAT','08:00:00','18:00:00'),
    (NEW.id,'PEAK','18:00:00','24:00:00');
