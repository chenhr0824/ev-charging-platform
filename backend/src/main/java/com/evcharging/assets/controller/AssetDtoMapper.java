package com.evcharging.assets.controller;

import com.fasterxml.jackson.databind.ObjectMapper;
import com.evcharging.assets.service.AssetException;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.*;
import java.util.*;
import org.springframework.stereotype.Component;

@Component
public class AssetDtoMapper {
    private static final Map<String, String> FIELDS = Map.of(
        "OPERATOR", "id operator_code operator_name contact_name contact_phone_mask address enabled remark created_at updated_at",
        "STATION", "id station_code operator_id station_name address longitude latitude parking_spaces business_hours parking_fee_standard status contact_phone_mask remark created_at updated_at",
        "PILE", "id pile_code station_id model rated_power_kw gun_capacity communication_protocol commissioned_on warranty_expires_on status enabled retired_at version last_heartbeat_at monitoring_started_at remark created_at updated_at",
        "GUN", "id gun_code pile_id station_id operator_id gun_no gun_type interface_standard max_power_kw status enabled retired_at version available unavailable_reason remark created_at updated_at",
        "HISTORY", "id old_status new_status occurred_at recorded_at source_module source_event_id reason actor_account_id",
        "ACCEPTANCE", "id pile_id protocol_test_result protocol_tested_at acceptance_result config_snapshot inspector_account_id accepted_at notes",
        "CHANGE", "id target_type target_id change_type before_data requested_data after_data reason applicant_account_id submitted_at status reviewer_account_id reviewed_at review_comment applied_at"
    );
    private static final Set<String> JSON_FIELDS = Set.of("config_snapshot", "before_data", "requested_data", "after_data");
    private final ObjectMapper json;
    public AssetDtoMapper(ObjectMapper json) { this.json = json; }

    public Map<String,Object> dto(String type, Map<String,Object> row) {
        Map<String,Object> result = new LinkedHashMap<>();
        for (String field : FIELDS.get(type).split(" ")) {
            Object value = row.get(field);
            if (field.equals("target_type") && value == null) {
                value = row.get("station_id") != null ? "STATION" : row.get("pile_id") != null ? "PILE" : "GUN";
            }
            if (field.equals("target_id") && value == null) {
                value = row.get("station_id") != null ? row.get("station_id")
                        : row.get("pile_id") != null ? row.get("pile_id") : row.get("gun_id");
            }
            result.put(camel(field), convert(field, value));
        }
        return result;
    }

    @SuppressWarnings("unchecked")
    public Map<String,Object> page(String type, Map<String,Object> page) {
        return Map.of("items", ((List<Map<String,Object>>) page.get("items")).stream()
                        .map(row -> dto(type, row)).toList(),
                "total", page.get("total"), "page", page.get("page"), "pageSize", page.get("pageSize"));
    }
    private Object convert(String field, Object value) {
        if (value == null) return null;
        if (JSON_FIELDS.contains(field)) {
            if (value instanceof Map || value instanceof List || value instanceof Number || value instanceof Boolean) return value;
            try {
                String text = value instanceof byte[] bytes ? new String(bytes, StandardCharsets.UTF_8) : value.toString();
                return json.readTree(text);
            } catch (Exception e) {
                throw new AssetException(500, "INTERNAL_ERROR", "JSON 数据格式异常");
            }
        }
        if (field.equals("id") || field.endsWith("_id")) return value.toString();
        if (field.equals("enabled") || field.equals("available")) {
            return value instanceof Boolean ? value : ((Number) value).intValue() != 0;
        }
        if (value instanceof Timestamp time) return time.toLocalDateTime().atOffset(ZoneOffset.UTC).toString();
        if (value instanceof LocalDateTime time) return time.atOffset(ZoneOffset.UTC).toString();
        if (value instanceof java.sql.Date date) return date.toLocalDate().toString();
        if (value instanceof LocalDate date) return date.toString();
        if (value instanceof Instant instant) return instant.toString();
        if (value instanceof BigDecimal decimal) return decimal.toPlainString();
        return value;
    }
    public Map<String,Object> summary(Map<String,Object> row) {
        Map<String,Object> result = new LinkedHashMap<>();
        row.forEach((key,value) -> result.put(camel(key), value == null ? 0L : ((Number) value).longValue()));
        return result;
    }
    private String camel(String field) {
        StringBuilder result = new StringBuilder();
        boolean upper = false;
        for (char c : field.toCharArray()) {
            if (c == '_') upper = true;
            else { result.append(upper ? Character.toUpperCase(c) : c); upper = false; }
        }
        return result.toString();
    }
}
