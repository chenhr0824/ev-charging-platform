package com.evcharging.security;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.List;
import java.util.Map;

@ConfigurationProperties("ev-charging.security")
public record OperatorScopeProperties(Map<Long, OperatorScope> operatorScopes) {
    public OperatorScopeProperties {
        operatorScopes = operatorScopes == null ? Map.of() : Map.copyOf(operatorScopes);
    }

    public record OperatorScope(boolean allOperators, List<Long> operatorIds) {
        public OperatorScope {
            operatorIds = operatorIds == null ? List.of() : operatorIds.stream().distinct().sorted().toList();
        }
    }
}
