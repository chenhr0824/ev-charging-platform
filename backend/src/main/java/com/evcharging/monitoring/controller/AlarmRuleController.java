package com.evcharging.monitoring.controller;

import com.evcharging.common.ApiResponse;
import com.evcharging.monitoring.dto.PageResult;
import com.evcharging.monitoring.entity.AlarmRule;
import com.evcharging.monitoring.service.AlarmRuleService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/alarm-rules")
public class AlarmRuleController {
    private final AlarmRuleService ruleService;

    public AlarmRuleController(AlarmRuleService ruleService) {
        this.ruleService = ruleService;
    }

    @GetMapping
    public ApiResponse<PageResult<AlarmRule>> page(@RequestParam(required = false) Boolean enabled,
                                                   @RequestParam(required = false) String alarmLevel,
                                                   @RequestParam(defaultValue = "1") int page,
                                                   @RequestParam(defaultValue = "20") int pageSize) {
        return new ApiResponse<>("OK", "成功", ruleService.page(enabled, alarmLevel, page, pageSize));
    }

    @PostMapping
    public ResponseEntity<ApiResponse<AlarmRule>> create(@Valid @RequestBody AlarmRule rule) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(new ApiResponse<>("OK", "规则已创建", ruleService.create(rule)));
    }
}