package com.evcharging.monitoring;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;

/**
 * 验证建表脚本的落地结果：表、分区、生成列、约束。
 *
 * 本模块使用 MySQL 专有的分区表与 STORED 生成列，H2 不支持，
 * 因此测试直连 MySQL 的 ev_charging 库（先执行 schema/monitoring.sql）。
 * 连接信息可用环境变量 TEST_DB_URL / TEST_DB_USER / TEST_DB_PASSWORD 覆盖。
 */
@SpringBootTest
class MonitoringSchemaTest {

    @DynamicPropertySource
    static void datasource(DynamicPropertyRegistry registry) {
        registry.add("spring.datasource.url", () -> env("TEST_DB_URL",
                "jdbc:mysql://localhost:3306/ev_charging?useSSL=false&allowPublicKeyRetrieval=true&serverTimezone=Asia/Shanghai"));
        registry.add("spring.datasource.username", () -> env("TEST_DB_USER", "ev_charging_dev"));
        registry.add("spring.datasource.password", () -> env("TEST_DB_PASSWORD", "ev2026dev"));
    }

    private static String env(String key, String fallback) {
        String value = System.getenv(key);
        return value == null || value.isBlank() ? fallback : value;
    }

    @Autowired
    private JdbcTemplate jdbc;

    @Test
    void sixTablesExist() {
        List<String> tables = jdbc.queryForList(
                "SELECT table_name FROM information_schema.tables "
                        + "WHERE table_schema = DATABASE() AND table_type = 'BASE TABLE'", String.class);
        assertThat(tables).contains(
                "alarm_rule", "monitor_reading", "device_alarm",
                "alarm_event", "maintenance_work_order", "work_order_event");
    }

    @Test
    void monitorReadingIsPartitionedMonthly() {
        Integer partitions = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.partitions "
                        + "WHERE table_schema = DATABASE() AND table_name = 'monitor_reading' "
                        + "AND partition_name IS NOT NULL", Integer.class);
        assertThat(partitions).isEqualTo(25);

        Integer pmax = jdbc.queryForObject(
                "SELECT COUNT(*) FROM information_schema.partitions "
                        + "WHERE table_schema = DATABASE() AND table_name = 'monitor_reading' "
                        + "AND partition_name = 'pmax' AND partition_description = 'MAXVALUE'", Integer.class);
        assertThat(pmax).isEqualTo(1);
    }

    @Test
    void threeStoredGeneratedColumnsExist() {
        List<String> generated = jdbc.queryForList(
                "SELECT CONCAT(table_name, '.', column_name) FROM information_schema.columns "
                        + "WHERE table_schema = DATABASE() AND generation_expression <> '' "
                        + "ORDER BY table_name", String.class);
        assertThat(generated).contains(
                "device_alarm.active_alarm_key",
                "maintenance_work_order.active_alarm_id",
                "monitor_reading.gun_key");
    }

    @Test
    void activeAlarmKeyFollowsStatus() {
        // seed 数据里 id=1 是 OPEN 状态的活动告警
        String key = jdbc.queryForObject(
                "SELECT active_alarm_key FROM device_alarm WHERE id = 1", String.class);
        assertThat(key).isNotNull().contains("TEMP_OVER");
    }

    @Test
    void uniqueIndexesProtectIdempotency() {
        List<String> indexes = jdbc.queryForList(
                "SELECT DISTINCT index_name FROM information_schema.statistics "
                        + "WHERE table_schema = DATABASE() AND non_unique = 0", String.class);
        assertThat(indexes).contains(
                "PRIMARY", "uk_reading_sample", "uk_device_alarm_active",
                "uk_work_order_no", "uk_work_order_active", "uk_alarm_rule_code");
    }
}