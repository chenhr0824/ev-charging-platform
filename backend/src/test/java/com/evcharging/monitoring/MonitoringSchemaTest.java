package com.evcharging.monitoring;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * 建表结果验证：表、分区、生成列、唯一索引。
 * 依赖 main 的 database/init.sql 已在本机执行。
 */
@SpringBootTest
@EnabledIfSystemProperty(named = "monitoring.mysql.tests", matches = "true")
class MonitoringSchemaTest {
    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> env("TEST_DB_URL",
                "jdbc:mysql://localhost:3306/ev_charging?useSSL=false&allowPublicKeyRetrieval=true"
                        + "&serverTimezone=Asia/Shanghai&characterEncoding=UTF-8"));
        registry.add("spring.datasource.username", () -> env("TEST_DB_USER", "ev_charging_dev"));
        registry.add("spring.datasource.password", () -> env("TEST_DB_PASSWORD", "ev2026dev"));
    }

    private static String env(String key, String fallback) {
        String value = System.getenv(key);
        // 只有"未设置"才回落默认值；显式置空（如 root 无密码）保持原样
        return value == null ? fallback : value;
    }

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void sixTablesExist() {
        List<String> tables = jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables "
                        + "WHERE table_schema = DATABASE() AND table_type = 'BASE TABLE'", String.class);
        assertThat(tables).contains("alarm_rule", "monitor_reading", "device_alarm",
                "alarm_event", "maintenance_work_order", "work_order_event");
    }

    @Test
    void monitorReadingHas25PartitionsWithPmax() {
        Integer partitions = jdbc.queryForObject(
                "SELECT COUNT(DISTINCT partition_name) FROM information_schema.partitions "
                        + "WHERE table_schema = DATABASE() AND table_name = 'monitor_reading' "
                        + "AND partition_name IS NOT NULL", Integer.class);
        assertThat(partitions).isEqualTo(25);

        Integer pmax = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.partitions "
                        + "WHERE table_schema = DATABASE() AND table_name = 'monitor_reading' "
                        + "AND partition_name = 'pmax' AND partition_description = 'MAXVALUE'", Integer.class);
        assertThat(pmax).isEqualTo(4);
    }

    @Test
    void threeStoredGeneratedColumnsExist() {
        List<String> generated = jdbc.queryForList(
                "SELECT CONCAT(table_name, '.', column_name) FROM information_schema.columns "
                        + "WHERE table_schema = DATABASE() AND generation_expression <> '' "
                        + "ORDER BY table_name", String.class);
        assertThat(generated).contains("device_alarm.active_alarm_key",
                "maintenance_work_order.active_alarm_id", "monitor_reading.gun_key");
    }

    @Test
    void activeAlarmKeyOnlyExistsForOpenAlarms() {
        // 统一数据：告警 11-20 为 PROCESSING，1-10 为 CLOSED
        String openKey = jdbc.queryForObject(
                "SELECT active_alarm_key FROM device_alarm WHERE id = 11", String.class);
        assertThat(openKey).isNotNull().contains("TEMP_HIGH_11");

        String closedKey = jdbc.queryForObject(
                "SELECT active_alarm_key FROM device_alarm WHERE id = 1", String.class);
        assertThat(closedKey).isNull();
    }

    @Test
    void workOrderActiveKeyOnlyExistsForUnclosed() {
        Object openActive = jdbc.queryForObject(
                "SELECT active_alarm_id FROM maintenance_work_order WHERE id = 11", Object.class);
        assertThat(openActive).isNotNull();

        Object closedActive = jdbc.queryForObject(
                "SELECT active_alarm_id FROM maintenance_work_order WHERE id = 1", Object.class);
        assertThat(closedActive).isNull();
    }

    @Test
    void uniqueIndexesProtectIdempotency() {
        List<String> indexes = jdbc.queryForList(
                "SELECT DISTINCT index_name FROM information_schema.statistics "
                        + "WHERE table_schema = DATABASE() AND non_unique = 0", String.class);
        assertThat(indexes).contains("PRIMARY", "uk_reading_sample", "uk_device_alarm_active",
                "uk_work_order_no", "uk_work_order_active", "uk_alarm_rule_code");
    }

    @Test
    void crossModuleForeignKeysInstalledByInit() {
        List<String> fks = jdbc.queryForList(
                "SELECT constraint_name FROM information_schema.table_constraints "
                        + "WHERE table_schema = DATABASE() AND constraint_type = 'FOREIGN KEY'", String.class);
        assertThat(fks).contains("fk_alarm_station", "fk_alarm_pile", "fk_alarm_gun",
                "fk_alarm_event_actor", "fk_work_order_assignee", "fk_work_order_event_actor");
    }
}
