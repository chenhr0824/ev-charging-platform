-- Retain the selected demo's monthly boundaries when upgrading existing telemetry.
DROP PROCEDURE IF EXISTS sp_install_monitor_partitions;
DELIMITER $$
CREATE PROCEDURE sp_install_monitor_partitions()
BEGIN
  DECLARE saved_length BIGINT UNSIGNED DEFAULT @@session.group_concat_max_len;
  IF EXISTS (SELECT 1 FROM information_schema.partitions WHERE table_schema=DATABASE()
      AND table_name='monitor_reading' AND partition_method='RANGE COLUMNS' AND subpartition_method IS NULL) THEN
    SET SESSION group_concat_max_len=1048576;
    SELECT GROUP_CONCAT(CONCAT('PARTITION ',CHAR(96),REPLACE(partition_name,CHAR(96),REPEAT(CHAR(96),2)),CHAR(96),
      ' VALUES LESS THAN (',partition_description,')') ORDER BY partition_ordinal_position SEPARATOR ',')
      INTO @monitor_bounds FROM information_schema.partitions WHERE table_schema=DATABASE() AND table_name='monitor_reading';
    SET SESSION group_concat_max_len=saved_length;
    SET @monitor_ddl=CONCAT('ALTER TABLE monitor_reading DROP PRIMARY KEY, ADD PRIMARY KEY(id,collected_at,pile_id) ',
      'PARTITION BY RANGE COLUMNS(collected_at) SUBPARTITION BY HASH(pile_id) SUBPARTITIONS 4 (',@monitor_bounds,')');
    PREPARE monitor_upgrade FROM @monitor_ddl;
    EXECUTE monitor_upgrade;
    DEALLOCATE PREPARE monitor_upgrade;
  END IF;
END$$
DELIMITER ;
CALL sp_install_monitor_partitions();
DROP PROCEDURE sp_install_monitor_partitions;
