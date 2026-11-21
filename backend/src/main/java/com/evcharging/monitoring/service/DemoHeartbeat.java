package com.evcharging.monitoring.service;

import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

@Profile("demo")
@Component
@ConditionalOnProperty(name = "app.demo.heartbeat", havingValue = "true")
public class DemoHeartbeat {
    private final JdbcTemplate db;
    private final HeartbeatService heartbeat;

    public DemoHeartbeat(JdbcTemplate db, HeartbeatService heartbeat) {
        this.db = db;
        this.heartbeat = heartbeat;
    }

    @Scheduled(fixedDelay = 30000)
    public void report() {
        var ids = db.queryForList("""
                SELECT id FROM charging_pile WHERE model='DEMO-120' AND enabled=1
                  AND retired_at IS NULL AND pile_code=CONCAT('PILE', LPAD(id,3,'0'))
                  AND id BETWEEN 1 AND 10 ORDER BY id
                """, Long.class);
        ids.forEach(heartbeat::record);
    }
}
