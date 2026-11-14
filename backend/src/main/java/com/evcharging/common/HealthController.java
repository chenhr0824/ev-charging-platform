package com.evcharging.common;

import java.util.Map;
import org.springframework.dao.DataAccessException;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
public class HealthController {
    private final HealthMapper mapper;

    public HealthController(HealthMapper mapper) {
        this.mapper = mapper;
    }

    @GetMapping("/api/health")
    public ResponseEntity<ApiResponse<Map<String, String>>> health() {
        try {
            mapper.ping();
            return ResponseEntity.ok(new ApiResponse<>("OK", "数据库连接正常", Map.of("database", "UP")));
        } catch (DataAccessException failure) {
            return ResponseEntity.status(HttpStatus.SERVICE_UNAVAILABLE)
                    .body(new ApiResponse<>("DATABASE_UNAVAILABLE", "数据库暂不可用", Map.of("database", "DOWN")));
        }
    }
}
