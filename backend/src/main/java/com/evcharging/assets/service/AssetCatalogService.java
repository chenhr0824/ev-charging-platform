package com.evcharging.assets.service;

import com.evcharging.assets.security.AssetActor;
import com.evcharging.assets.service.facade.AssetFacade;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AssetCatalogService {
    private static final Set<String> STATION_STATUSES = Set.of("PREPARING", "OPERATING", "SUSPENDED", "RETIRED");
    private static final Set<String> DEVICE_STATUSES = Set.of("IDLE", "OCCUPIED", "FAULT", "OFFLINE");
    private final AssetRepository repository;
    private final AssetFacade facade;
    private final AssetPhoneProtector phones;

    public AssetCatalogService(AssetRepository repository, AssetFacade facade, AssetPhoneProtector phones) {
        this.repository = repository;
        this.facade = facade;
        this.phones = phones;
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String, Object> detail(String type, long id, AssetActor actor) {
        actor.require("assets:read", null);
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" WHERE ").append(alias(type)).append(".id = ?");
        args.add(id);
        scope(type, actor, where, args);
        Map<String, Object> row = repository.one(select(type) + where, args.toArray());
        if (row == null) throw new AssetException(404, "RESOURCE_NOT_FOUND", "设施不存在或不在授权范围");
        return decorate(type, row);
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String, Object> page(String type, Long parentId, Map<String, String> params, AssetActor actor) {
        actor.require("assets:read", null);
        Set<String> accepted = switch (type) {
            case "OPERATOR" -> Set.of("keyword", "enabled", "page", "pageSize");
            case "STATION" -> Set.of("operatorId", "status", "keyword", "page", "pageSize");
            case "PILE" -> Set.of("status", "enabled", "page", "pageSize");
            case "GUN" -> Set.of("status", "available", "page", "pageSize");
            default -> throw invalid("不支持的资产类型");
        };
        only(params, accepted);
        int page = pageNumber(params.getOrDefault("page", "1"), Integer.MAX_VALUE, "page");
        int size = pageNumber(params.getOrDefault("pageSize", "20"), 100, "pageSize");
        if (parentId != null) detail("STATION", parentId, actor);
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" WHERE 1 = 1");
        scope(type, actor, where, args);
        String alias = alias(type);
        if (parentId != null) {
            where.append(" AND p.station_id = ?");
            args.add(parentId);
        }
        if (params.containsKey("operatorId")) {
            where.append(" AND s.operator_id = ?");
            args.add(id(params.get("operatorId"), "operatorId"));
        }
        if (params.containsKey("status")) {
            String state = params.get("status");
            if (!(type.equals("STATION") ? STATION_STATUSES : DEVICE_STATUSES).contains(state)) {
                throw invalid("status 不合法");
            }
            where.append(" AND ").append(alias).append(".status = ?");
            args.add(state);
        }
        if (params.containsKey("enabled")) {
            where.append(" AND ").append(alias).append(".enabled = ?");
            args.add(bool(params.get("enabled"), "enabled") ? 1 : 0);
        }
        String keyword = params.get("keyword");
        if (keyword != null && !keyword.isBlank()) {
            keyword = text(keyword, 255, "keyword", false).trim();
            String prefix = type.equals("OPERATOR") ? "operator" : "station";
            where.append(" AND (LOCATE(?, ").append(alias).append('.').append(prefix)
                    .append("_name) > 0 OR LOCATE(?, ").append(alias).append('.').append(prefix)
                    .append("_code) > 0 OR LOCATE(?, ").append(alias).append(".address) > 0)");
            args.add(keyword);
            args.add(keyword);
            args.add(keyword);
        }
        String sql = select(type) + where + " ORDER BY " + alias + ".created_at DESC, " + alias + ".id DESC";
        long offset = ((long) page - 1) * size;
        if (type.equals("GUN") && params.containsKey("available")) {
            boolean available = bool(params.get("available"), "available");
            List<Map<String, Object>> rows = repository.query(sql, args.toArray()).stream()
                    .map(row -> decorate("GUN", row))
                    .filter(row -> Boolean.valueOf(available).equals(row.get("available"))).toList();
            List<Map<String, Object>> slice = rows.stream().skip(offset).limit(size).toList();
            return pageResult(slice, rows.size(), page, size);
        }
        long count = repository.count("SELECT COUNT(*) FROM (" + select(type) + where + ") matches", args.toArray());
        args.add(size);
        args.add(offset);
        List<Map<String, Object>> rows = repository.query(sql + " LIMIT ? OFFSET ?", args.toArray()).stream()
                .map(row -> decorate(type, row)).toList();
        return pageResult(rows, count, page, size);
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> create(String type, Map<String, Object> body, AssetActor actor) {
        actor.require("assets:write", null);
        Map<String, Object> values = new LinkedHashMap<>();
        switch (type) {
            case "OPERATOR" -> {
                only(body, Set.of("operatorCode", "operatorName", "contactName", "contactPhone", "address", "remark"));
                if (!actor.allOperators()) throw new AssetException(403, "FORBIDDEN", "新建运营商需要全平台授权");
                values.put("operator_code", text(body.get("operatorCode"), 32, "operatorCode", false).trim().toUpperCase(Locale.ROOT));
                values.put("operator_name", text(body.get("operatorName"), 100, "operatorName", false));
                copyText(body, values, "contactName", "contact_name", 50);
                copyText(body, values, "address", "address", 255);
                copyText(body, values, "remark", "remark", 500);
                if (body.containsKey("contactPhone")) phones.apply(values, body.get("contactPhone"));
                values.put("enabled", 0);
            }
            case "STATION" -> {
                only(body, Set.of("stationCode", "operatorId", "stationName", "address", "longitude", "latitude",
                        "parkingSpaces", "businessHours", "parkingFeeStandard", "contactPhone", "remark"));
                long operatorId = id(body.get("operatorId"), "operatorId");
                actor.requireOperator(operatorId);
                repository.get("operator", operatorId, true);
                values.put("operator_id", operatorId);
                values.put("station_code", text(body.get("stationCode"), 32, "stationCode", false).trim().toUpperCase(Locale.ROOT));
                values.put("station_name", text(body.get("stationName"), 100, "stationName", false));
                values.put("address", text(body.get("address"), 255, "address", false));
                values.put("longitude", decimal(body.get("longitude"), 7, new BigDecimal("-180"), new BigDecimal("180"), "longitude"));
                values.put("latitude", decimal(body.get("latitude"), 7, new BigDecimal("-90"), new BigDecimal("90"), "latitude"));
                values.put("parking_spaces", integer(body.get("parkingSpaces"), 0, Integer.MAX_VALUE, "parkingSpaces"));
                values.put("business_hours", text(body.get("businessHours"), 255, "businessHours", false));
                values.put("parking_fee_standard", text(body.get("parkingFeeStandard"), 500, "parkingFeeStandard", false));
                if (body.containsKey("contactPhone")) phones.apply(values, body.get("contactPhone"));
                copyText(body, values, "remark", "remark", 500);
                values.put("status", "PREPARING");
            }
            case "PILE" -> {
                only(body, Set.of("pileCode", "stationId", "model", "ratedPowerKw", "gunCapacity", "communicationProtocol",
                        "warrantyExpiresOn", "commissionedOn", "remark"));
                long stationId = id(body.get("stationId"), "stationId");
                Map<String, Object> station = lockStation(stationId);
                actor.requireOperator(number(station, "operator_id"));
                if ("RETIRED".equals(station.get("status"))) {
                    throw new AssetException(409, "INVALID_STATE", "退役场站不能新增充电桩");
                }
                values.put("station_id", stationId);
                values.put("pile_code", text(body.get("pileCode"), 64, "pileCode", false).trim().toUpperCase(Locale.ROOT));
                values.put("model", text(body.get("model"), 100, "model", false));
                values.put("rated_power_kw", positivePower(body.get("ratedPowerKw"), "ratedPowerKw"));
                values.put("gun_capacity", integer(body.get("gunCapacity"), 1, 32767, "gunCapacity"));
                values.put("communication_protocol", text(body.get("communicationProtocol"), 64, "communicationProtocol", false));
                LocalDate warranty = date(body.get("warrantyExpiresOn"), "warrantyExpiresOn", false);
                LocalDate commissioned = date(body.get("commissionedOn"), "commissionedOn", true);
                if (commissioned != null && (commissioned.isAfter(LocalDate.now(ZoneOffset.UTC))
                        || warranty.isBefore(commissioned))) {
                    throw invalid("投运日期不得晚于今天或质保截止日期");
                }
                values.put("warranty_expires_on", warranty);
                values.put("commissioned_on", commissioned);
                copyText(body, values, "remark", "remark", 500);
                values.put("status", "OFFLINE");
                values.put("enabled", 0);
                values.put("version", 0);
            }
            case "GUN" -> {
                only(body, Set.of("gunCode", "pileId", "gunNo", "gunType", "interfaceStandard", "maxPowerKw", "remark"));
                long pileId = id(body.get("pileId"), "pileId");
                Map<String, Object> initialPile = repository.get("charging_pile", pileId, false);
                long stationId = number(initialPile, "station_id");
                Map<String, Object> station = lockStation(stationId);
                Map<String, Object> pile = repository.get("charging_pile", pileId, true);
                if (number(pile, "station_id") != stationId) {
                    throw new AssetException(409, "VERSION_CONFLICT", "充电桩归属已变化，请重试");
                }
                actor.requireOperator(number(station, "operator_id"));
                if (pile.get("retired_at") != null || "RETIRED".equals(station.get("status"))) {
                    throw new AssetException(409, "INVALID_STATE", "退役设施不能新增充电枪");
                }
                List<Map<String, Object>> guns = repository.query(
                        "SELECT gun_no FROM charging_gun WHERE pile_id=? ORDER BY id FOR UPDATE", pileId);
                int gunNo = integer(body.get("gunNo"), 1, 32767, "gunNo");
                BigDecimal power = positivePower(body.get("maxPowerKw"), "maxPowerKw");
                long capacity = number(pile, "gun_capacity");
                if (guns.size() >= capacity || gunNo > capacity
                        || power.compareTo(new BigDecimal(pile.get("rated_power_kw").toString())) > 0) {
                    throw new AssetException(409, "INVALID_STATE", "充电枪数量、序号或功率超过桩配置");
                }
                if (guns.stream().anyMatch(gun -> number(gun, "gun_no") == gunNo)) {
                    throw new AssetException(409, "STATE_CONFLICT", "充电枪序号已存在");
                }
                values.put("pile_id", pileId);
                values.put("gun_code", text(body.get("gunCode"), 64, "gunCode", false).trim().toUpperCase(Locale.ROOT));
                values.put("gun_no", gunNo);
                String gunType = text(body.get("gunType"), 16, "gunType", false);
                if (!Set.of("DC_FAST", "AC_SLOW").contains(gunType)) throw invalid("gunType 不合法");
                values.put("gun_type", gunType);
                values.put("interface_standard", text(body.get("interfaceStandard"), 100, "interfaceStandard", false));
                values.put("max_power_kw", power);
                copyText(body, values, "remark", "remark", 500);
                values.put("status", "OFFLINE");
                values.put("enabled", 0);
                values.put("version", 0);
            }
            default -> throw invalid("不支持的资产类型");
        }
        long id = repository.insert(table(type), values);
        Map<String, Object> row = repository.get(table(type), id, false);
        if (type.equals("PILE") || type.equals("GUN")) {
            String asset = type.toLowerCase(Locale.ROOT);
            repository.insert(asset + "_status_history", Map.of(
                    asset + "_id", id, "new_status", "OFFLINE", "occurred_at", row.get("created_at"),
                    "source_module", "ASSETS", "source_event_id", "CATALOG-" + type + "-" + id,
                    "reason", "设备建档", "actor_account_id", actor.accountId()));
        }
        if (type.equals("GUN")) {
            Map<String, Object> pile = repository.get("charging_pile", number(row, "pile_id"), false);
            row.put("station_id", pile.get("station_id"));
            row.put("operator_id", repository.get("station", number(pile, "station_id"), false).get("operator_id"));
        }
        return decorate(type, row);
    }

    private Map<String, Object> lockStation(long stationId) {
        long operatorId = number(repository.get("station", stationId, false), "operator_id");
        repository.get("operator", operatorId, true);
        Map<String, Object> station = repository.get("station", stationId, true);
        if (number(station, "operator_id") != operatorId) {
            throw new AssetException(409, "VERSION_CONFLICT", "场站归属已变化，请重试");
        }
        return station;
    }

    @Transactional(isolation = Isolation.READ_COMMITTED)
    public Map<String, Object> updateOperator(long operatorId, Map<String, Object> body, AssetActor actor) {
        actor.require("assets:review", operatorId);
        only(body, Set.of("operatorName", "contactName", "contactPhone", "address", "enabled", "remark"));
        if (body.isEmpty()) throw invalid("至少提供一个修改字段");
        repository.get("operator", operatorId, true);
        Map<String, Object> values = new LinkedHashMap<>();
        if (body.containsKey("operatorName")) values.put("operator_name", text(body.get("operatorName"), 100, "operatorName", false));
        copyText(body, values, "contactName", "contact_name", 50);
        copyText(body, values, "address", "address", 255);
        copyText(body, values, "remark", "remark", 500);
        if (body.containsKey("contactPhone")) phones.apply(values, body.get("contactPhone"));
        if (body.containsKey("enabled")) {
            if (!(body.get("enabled") instanceof Boolean enabled)) throw invalid("enabled 必须为布尔值");
            if (!enabled) {
                repository.query("SELECT p.id FROM charging_pile p JOIN station s ON s.id=p.station_id "
                        + "WHERE s.operator_id=? ORDER BY p.id FOR UPDATE", operatorId);
                long active = repository.count("SELECT COUNT(*) FROM charging_order co "
                        + "JOIN charging_gun g ON g.id=co.gun_id JOIN charging_pile p ON p.id=g.pile_id "
                        + "JOIN station s ON s.id=p.station_id WHERE s.operator_id=? AND co.status='CHARGING'", operatorId);
                if (active > 0) throw new AssetException(409, "ACTIVE_ORDER_EXISTS", "存在充电中的订单，无法停用运营商");
            }
            values.put("enabled", enabled ? 1 : 0);
        }
        values.put("updated_at", LocalDateTime.now(ZoneOffset.UTC));
        repository.update("operator", operatorId, values);
        return decorate("OPERATOR", repository.get("operator", operatorId, false));
    }

    @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
    public Map<String, Object> summary(Map<String, String> params, AssetActor actor) {
        actor.require("assets:read", null);
        only(params, Set.of("operatorId", "stationId"));
        List<Object> args = new ArrayList<>();
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        scope("STATION", actor, where, args);
        if (params.containsKey("operatorId")) {
            where.append(" AND s.operator_id=?");
            args.add(id(params.get("operatorId"), "operatorId"));
        }
        if (params.containsKey("stationId")) {
            where.append(" AND s.id=?");
            args.add(id(params.get("stationId"), "stationId"));
        }
        Map<String, Object> summary = repository.one("SELECT COUNT(DISTINCT s.id) station_count, "
                + "COUNT(DISTINCT p.id) pile_count, COUNT(g.id) gun_count, "
                + "COALESCE(SUM(CASE WHEN g.status='IDLE' THEN 1 ELSE 0 END),0) idle_gun_count, "
                + "COALESCE(SUM(CASE WHEN g.status='OCCUPIED' THEN 1 ELSE 0 END),0) occupied_gun_count, "
                + "COALESCE(SUM(CASE WHEN g.status='FAULT' THEN 1 ELSE 0 END),0) fault_gun_count, "
                + "COALESCE(SUM(CASE WHEN g.status='OFFLINE' THEN 1 ELSE 0 END),0) offline_gun_count "
                + "FROM station s JOIN `operator` o ON o.id=s.operator_id "
                + "LEFT JOIN charging_pile p ON p.station_id=s.id LEFT JOIN charging_gun g ON g.pile_id=p.id "
                + where, args.toArray());
        return summary;
    }

    private String select(String type) {
        return switch (type) {
            case "OPERATOR" -> "SELECT o.* FROM `operator` o";
            case "STATION" -> "SELECT s.* FROM station s JOIN `operator` o ON o.id=s.operator_id";
            case "PILE" -> "SELECT p.* FROM charging_pile p JOIN station s ON s.id=p.station_id JOIN `operator` o ON o.id=s.operator_id";
            case "GUN" -> "SELECT g.*,p.station_id,s.operator_id FROM charging_gun g "
                    + "JOIN charging_pile p ON p.id=g.pile_id JOIN station s ON s.id=p.station_id JOIN `operator` o ON o.id=s.operator_id";
            default -> throw invalid("不支持的资产类型");
        };
    }

    private String table(String type) {
        return switch (type) {
            case "OPERATOR" -> "operator";
            case "STATION" -> "station";
            case "PILE" -> "charging_pile";
            case "GUN" -> "charging_gun";
            default -> throw invalid("不支持的资产类型");
        };
    }

    private String alias(String type) {
        return switch (type) {
            case "OPERATOR" -> "o";
            case "STATION" -> "s";
            case "PILE" -> "p";
            case "GUN" -> "g";
            default -> throw invalid("不支持的资产类型");
        };
    }

    private void scope(String type, AssetActor actor, StringBuilder where, List<Object> args) {
        if (actor.publicReader()) {
            where.append(" AND o.enabled=1");
            if (!type.equals("OPERATOR")) where.append(" AND s.status='OPERATING'");
            return;
        }
        if (actor.allOperators()) return;
        if (actor.operatorIds().isEmpty()) {
            where.append(" AND 1=0");
            return;
        }
        where.append(" AND o.id IN (")
                .append(String.join(",", Collections.nCopies(actor.operatorIds().size(), "?"))).append(')');
        args.addAll(actor.operatorIds());
    }

    private Map<String, Object> decorate(String type, Map<String, Object> row) {
        Map<String, Object> result = new LinkedHashMap<>(row);
        result.remove("contact_phone_cipher");
        if (type.equals("GUN")) {
            String reason = facade.unavailableReason(number(row, "id"));
            result.put("available", reason == null);
            result.put("unavailable_reason", reason);
        }
        return result;
    }

    private Map<String, Object> pageResult(List<Map<String, Object>> items, long total, int page, int size) {
        return Map.of("items", items, "total", total, "page", page, "pageSize", size);
    }

    private void only(Map<String, ?> body, Set<String> allowed) {
        if (body == null || !allowed.containsAll(body.keySet())) throw invalid("包含未声明的字段");
    }

    private void copyText(Map<String, Object> body, Map<String, Object> values, String input, String column, int length) {
        if (body.containsKey(input)) values.put(column, text(body.get(input), length, input, true));
    }

    private String text(Object raw, int maximum, String name, boolean nullable) {
        if (raw == null && nullable) return null;
        if (!(raw instanceof String value) || value.length() > maximum || (!nullable && value.isBlank())) {
            throw invalid(name + " 不合法");
        }
        return value;
    }

    private long id(Object raw, String name) {
        try {
            if (!(raw instanceof String value) || !value.matches("[1-9][0-9]*")) throw invalid(name + " 必须为正整数字符串");
            return Long.parseLong((String) raw);
        } catch (NumberFormatException failure) {
            throw invalid(name + " 超出支持范围");
        }
    }

    private int integer(Object raw, int minimum, int maximum, String name) {
        try {
            if (!(raw instanceof Number)) throw invalid(name + " 必须为整数");
            int value = new BigDecimal(raw.toString()).intValueExact();
            if (value < minimum || value > maximum) throw invalid(name + " 超出范围");
            return value;
        } catch (NumberFormatException | ArithmeticException failure) {
            throw invalid(name + " 必须为整数");
        }
    }

    private int pageNumber(String raw, int maximum, String name) {
        try {
            if (!raw.matches("[1-9][0-9]*")) throw invalid(name + " 必须为正整数");
            int value = Integer.parseInt(raw);
            if (value > maximum) throw invalid(name + " 超出范围");
            return value;
        } catch (NumberFormatException failure) {
            throw invalid(name + " 超出范围");
        }
    }

    private boolean bool(String raw, String name) {
        if (!Set.of("true", "false").contains(raw)) throw invalid(name + " 必须为 true 或 false");
        return Boolean.parseBoolean(raw);
    }

    private BigDecimal decimal(Object raw, int scale, BigDecimal minimum, BigDecimal maximum, String name) {
        try {
            if (!(raw instanceof String value) || !value.matches("-?[0-9]+(\\.[0-9]+)?")) throw invalid(name + " 必须为十进制字符串");
            BigDecimal number = new BigDecimal((String) raw);
            if (number.scale() > scale || number.compareTo(minimum) < 0 || number.compareTo(maximum) > 0) {
                throw invalid(name + " 精度或范围不合法");
            }
            return number;
        } catch (NumberFormatException failure) {
            throw invalid(name + " 不合法");
        }
    }

    private BigDecimal positivePower(Object raw, String name) {
        return decimal(raw, 2, new BigDecimal("0.01"), new BigDecimal("999999.99"), name);
    }

    private LocalDate date(Object raw, String name, boolean nullable) {
        if (raw == null && nullable) return null;
        try {
            if (!(raw instanceof String value) || !value.matches("[0-9]{4}-[0-9]{2}-[0-9]{2}")) throw invalid(name + " 日期格式不合法");
            return LocalDate.parse((String) raw);
        } catch (java.time.DateTimeException failure) {
            throw invalid(name + " 日期不合法");
        }
    }

    private long number(Map<String, Object> row, String field) {
        return ((Number) row.get(field)).longValue();
    }

    private AssetException invalid(String message) {
        return new AssetException(400, "VALIDATION_ERROR", message);
    }
}
