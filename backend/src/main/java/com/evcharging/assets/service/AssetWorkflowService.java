package com.evcharging.assets.service;

import com.evcharging.assets.security.AssetActor;
import com.evcharging.assets.service.facade.AssetFacade;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.sql.Timestamp;
import java.time.*;
import java.time.temporal.ChronoUnit;
import java.util.*;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
@Transactional(isolation = Isolation.READ_COMMITTED)
public class AssetWorkflowService {
    private static final Set<String> TARGETS = Set.of("STATION", "PILE", "GUN");
    private static final Set<String> CHANGES = Set.of("MODIFY", "RETROFIT", "MIGRATE", "RETIRE", "DISABLE", "ENABLE");
    private static final Map<String, Set<String>> EDITABLE = Map.of(
            "STATION", Set.of("stationName", "address", "longitude", "latitude", "parkingSpaces",
                    "businessHours", "parkingFeeStandard", "contactPhone", "remark"),
            "PILE", Set.of("model", "ratedPowerKw", "gunCapacity", "communicationProtocol",
                    "commissionedOn", "warrantyExpiresOn", "remark"),
            "GUN", Set.of("gunNo", "gunType", "interfaceStandard", "maxPowerKw", "remark"));
    private static final Map<String, String> PARENTS = Map.of(
            "STATION", "operatorId", "PILE", "stationId", "GUN", "pileId");
    private final AssetRepository repository;
    private final AssetFacade devices;
    private final AssetPhoneProtector phones;
    private final ObjectMapper json;

    public AssetWorkflowService(AssetRepository repository, AssetFacade devices,
                                AssetPhoneProtector phones, ObjectMapper json) {
        this.repository = repository;
        this.devices = devices;
        this.phones = phones;
        this.json = json;
    }

    public Map<String, Object> createAcceptance(long pileId, Map<String, Object> body, AssetActor actor) {
        fields(body, Set.of("protocolTestResult", "protocolTestedAt", "acceptanceResult",
                "configSnapshot", "acceptedAt", "notes"));
        target("PILE", pileId, actor, "assets:write");
        lockTargets("PILE", pileId, "MODIFY", Map.of());
        Map<String, Object> pile = target("PILE", pileId, actor, "assets:write");
        String protocol = choice(body.get("protocolTestResult"), Set.of("PASS", "FAIL"));
        String result = choice(body.get("acceptanceResult"), Set.of("PASS", "FAIL"));
        Instant tested = instant(body.get("protocolTestedAt"));
        Instant accepted = instant(body.get("acceptedAt"));
        if (tested.isAfter(accepted) || accepted.isAfter(Instant.now())
                || (result.equals("PASS") && !protocol.equals("PASS"))) {
            throw invalid("协议测试结果、验收结果或时间顺序不合法");
        }
        Map<String, Object> snapshot = object(body.get("configSnapshot"));
        rejectSecrets(snapshot);
        validateConfiguration("PILE", pileId, pile, Map.of());
        String notes = body.containsKey("notes") ? text(body.get("notes"), 1000) : "已记录协议联调及现场验收结果";
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("pile_id", pileId);
        row.put("protocol_test_result", protocol);
        row.put("protocol_tested_at", utc(tested));
        row.put("acceptance_result", result);
        row.put("config_snapshot", encode(snapshot));
        row.put("inspector_account_id", actor.accountId());
        row.put("accepted_at", utc(accepted));
        row.put("notes", notes);
        long id = repository.insert("pile_acceptance", row);
        devices.refreshPile(pileId, "ASSETS", "ACCEPT-" + id, actor);
        return acceptance(repository.get("pile_acceptance", id, false));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> pageAcceptances(long pileId, Map<String, String> params, AssetActor actor) {
        fields(params, Set.of("page", "pageSize"));
        if (actor.publicReader()) throw new AssetException(403, "FORBIDDEN", "验收配置仅向后台授权人员开放");
        target("PILE", pileId, actor, "assets:read");
        Page page = page(params);
        return paged(repository.query("SELECT * FROM pile_acceptance WHERE pile_id=?"
                        + " ORDER BY created_at DESC,id DESC LIMIT ? OFFSET ?", pileId, page.size(), page.offset())
                        .stream().map(this::acceptance).toList(),
                repository.count("SELECT COUNT(*) FROM pile_acceptance WHERE pile_id=?", pileId), page);
    }

    public Map<String, Object> createChange(Map<String, Object> body, AssetActor actor) {
        fields(body, Set.of("targetType", "targetId", "changeType", "requestedData", "reason"));
        String type = choice(body.get("targetType"), TARGETS);
        long id = id(body.get("targetId"));
        String operation = choice(body.get("changeType"), CHANGES);
        Map<String, Object> current = target(type, id, actor, "assets:write");
        Map<String, Object> requested = new LinkedHashMap<>(object(body.get("requestedData")));
        validateRequested(type, operation, requested);
        // Encrypt phone updates before persisting the requested-data JSON snapshot.
        if (requested.containsKey("contactPhone") && requested.get("contactPhone") != null) {
            Map<String, Object> protectedPhone = new LinkedHashMap<>();
            phones.apply(protectedPhone, requested.get("contactPhone"));
            requested.put("contactPhone", Map.of(
                    "cipher", Base64.getEncoder().encodeToString((byte[]) protectedPhone.get("contact_phone_cipher")),
                    "mask", protectedPhone.get("contact_phone_mask")));
        }
        Map<String, Object> row = new LinkedHashMap<>();
        row.put(column(type) + "_id", id);
        row.put("change_type", operation);
        row.put("before_data", encode(snapshot(type, operation, current, requested)));
        row.put("requested_data", encode(requested));
        row.put("reason", text(body.get("reason"), 500));
        row.put("applicant_account_id", actor.accountId());
        row.put("submitted_at", now());
        long requestId = repository.insert("asset_change_request", row);
        return change(repository.get("asset_change_request", requestId, false));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> pageChanges(Map<String, String> params, AssetActor actor) {
        fields(params, Set.of("status", "targetType", "targetId", "page", "pageSize"));
        actor.require("assets:read", null);
        if (actor.publicReader()) throw new AssetException(403, "FORBIDDEN", "变更申请仅向后台授权人员开放");
        StringBuilder where = new StringBuilder(" WHERE 1=1");
        List<Object> args = new ArrayList<>();
        if (params.containsKey("status")) {
            where.append(" AND r.status=?");
            args.add(choice(params.get("status"), Set.of("PENDING", "REJECTED", "APPLIED")));
        }
        if (params.containsKey("targetType")) {
            String type = choice(params.get("targetType"), TARGETS);
            where.append(" AND r.").append(column(type)).append("_id IS NOT NULL");
            if (params.containsKey("targetId")) {
                where.append(" AND r.").append(column(type)).append("_id=?");
                args.add(id(params.get("targetId")));
            }
        } else if (params.containsKey("targetId")) {
            throw invalid("targetId 必须与 targetType 一起使用");
        }
        if (!actor.allOperators()) {
            if (actor.operatorIds().isEmpty()) where.append(" AND 1=0");
            else {
                where.append(" AND COALESCE(s.operator_id, ps.operator_id, gs.operator_id) IN (")
                        .append(String.join(",", Collections.nCopies(actor.operatorIds().size(), "?"))).append(")");
                args.addAll(new TreeSet<>(actor.operatorIds()));
            }
        }
        String from = " FROM asset_change_request r"
                + " LEFT JOIN station s ON s.id=r.station_id"
                + " LEFT JOIN charging_pile p ON p.id=r.pile_id LEFT JOIN station ps ON ps.id=p.station_id"
                + " LEFT JOIN charging_gun g ON g.id=r.gun_id"
                + " LEFT JOIN charging_pile gp ON gp.id=g.pile_id LEFT JOIN station gs ON gs.id=gp.station_id";
        long total = repository.count("SELECT COUNT(*)" + from + where, args.toArray());
        Page page = page(params);
        args.add(page.size());
        args.add(page.offset());
        return paged(repository.query("SELECT r.*" + from + where
                        + " ORDER BY r.submitted_at DESC,r.id DESC LIMIT ? OFFSET ?", args.toArray())
                        .stream().map(this::change).toList(), total, page);
    }

    public Map<String, Object> reviewChange(long requestId, Map<String, Object> body, AssetActor actor) {
        fields(body, Set.of("decision", "comment"));
        String decision = choice(body.get("decision"), Set.of("APPROVE", "REJECT"));
        String comment = nullableText(body.get("comment"), 500);
        if (decision.equals("REJECT") && (comment == null || comment.isBlank())) {
            throw invalid("驳回时必须填写审核意见");
        }
        Map<String, Object> initial = repository.get("asset_change_request", requestId, false);
        String type = typeOf(initial);
        long targetId = number(initial.get(column(type) + "_id"));
        target(type, targetId, actor, "assets:review");
        Map<String, Object> requested = parseObject(initial.get("requested_data"));
        String operation = String.valueOf(initial.get("change_type"));
        // Device rows precede the request row, including both parents in a gun migration.
        List<Long> gunIds = lockTargets(type, targetId, operation, requested);
        Map<String, Object> request = repository.get("asset_change_request", requestId, true);
        if (!"PENDING".equals(request.get("status"))) {
            throw new AssetException(409, "INVALID_STATE_TRANSITION", "变更申请已经审核");
        }
        if (number(request.get("applicant_account_id")) == actor.accountId()) {
            throw new AssetException(403, "FORBIDDEN", "申请人不能审核自己的申请");
        }
        Map<String, Object> current = target(type, targetId, actor, "assets:review");
        Map<String, Object> update = new LinkedHashMap<>();
        update.put("reviewer_account_id", actor.accountId());
        update.put("reviewed_at", now());
        update.put("review_comment", comment);
        if (decision.equals("REJECT")) {
            update.put("status", "REJECTED");
            repository.update("asset_change_request", requestId, update);
            return change(repository.get("asset_change_request", requestId, false));
        }
        Map<String, Object> before = parseObject(request.get("before_data"));
        for (var entry : before.entrySet()) {
            Object actual = entry.getKey().equals("contact_phone_fingerprint")
                    ? phoneFingerprint(current.get("contact_phone_cipher")) : current.get(entry.getKey());
            if (!Objects.equals(canonical(entry.getValue()), canonical(actual))) {
                throw new AssetException(409, "INVALID_STATE_TRANSITION", "资产已变更，请重新提交申请");
            }
        }
        validateRequested(type, operation, requested);
        Map<String, Object> mutation = mutation(type, operation, requested);
        validateConfiguration(type, targetId, current, mutation);
        validateDestination(type, operation, mutation, actor);
        if (Set.of("DISABLE", "RETIRE", "MIGRATE").contains(operation)
                || downgraded(current, mutation)) requireNoActiveOrders(type, targetId);
        if (operation.equals("ENABLE")) {
            if (current.get("retired_at") != null || "RETIRED".equals(current.get("status"))) {
                throw new AssetException(409, "INVALID_STATE_TRANSITION", "退役资产不能重新启用");
            }
            long pileId = type.equals("GUN") ? number(current.get("pile_id")) : targetId;
            if (!type.equals("STATION") && !devices.hasValidAcceptance(pileId)) {
                throw new AssetException(409, "ACCEPTANCE_REQUIRED", "设备配置必须通过验收后才能启用");
            }
            if (type.equals("PILE")) mutation.put("monitoring_started_at", now());
        }
        repository.update(table(type), targetId, mutation);
        update.put("status", "APPLIED");
        update.put("applied_at", now());
        repository.update("asset_change_request", requestId, update);
        // Applied configuration changes must be visible before acceptance and state recomputation.
        refresh(gunIds, "CHANGE-" + requestId, actor);
        if (type.equals("GUN") && operation.equals("MIGRATE")) {
            devices.refreshPile(number(current.get("pile_id")), "ASSETS",
                    "CHANGE-" + requestId + "-OLDPILE-" + current.get("pile_id"), actor);
        }
        return change(repository.get("asset_change_request", requestId, false));
    }

    @Transactional(readOnly = true)
    public Map<String, Object> pageHistory(String type, long id, Map<String, String> params, AssetActor actor) {
        fields(params, Set.of("from", "to", "page", "pageSize"));
        if (actor.publicReader()) throw new AssetException(403, "FORBIDDEN", "设备审计历史仅向后台授权人员开放");
        if (!Set.of("PILE", "GUN").contains(type)) throw invalid("设备类型错误");
        target(type, id, actor, "assets:read");
        String name = type.equals("PILE") ? "pile_status_history" : "gun_status_history";
        StringBuilder where = new StringBuilder(" WHERE " + column(type) + "_id=?");
        List<Object> args = new ArrayList<>();
        args.add(id);
        Instant from = params.containsKey("from") ? instant(params.get("from")) : null;
        Instant to = params.containsKey("to") ? instant(params.get("to")) : null;
        if (from != null && to != null && !from.isBefore(to)) throw invalid("查询结束时间必须晚于开始时间");
        if (from != null) { where.append(" AND occurred_at>=?"); args.add(utc(from)); }
        if (to != null) { where.append(" AND occurred_at<?"); args.add(utc(to)); }
        long total = repository.count("SELECT COUNT(*) FROM " + name + where, args.toArray());
        Page page = page(params);
        args.add(page.size());
        args.add(page.offset());
        return paged(repository.query("SELECT * FROM " + name + where
                + " ORDER BY occurred_at DESC,id DESC LIMIT ? OFFSET ?", args.toArray()), total, page);
    }

    private Map<String, Object> target(String type, long id, AssetActor actor, String permission) {
        if (!TARGETS.contains(type) || id < 1) throw invalid("资产类型或编号错误");
        Map<String, Object> row = repository.get(table(type), id, false);
        Map<String, Object> station = switch (type) {
            case "STATION" -> row;
            case "PILE" -> repository.get("station", number(row.get("station_id")), false);
            default -> {
                Map<String, Object> pile = repository.get("charging_pile", number(row.get("pile_id")), false);
                yield repository.get("station", number(pile.get("station_id")), false);
            }
        };
        long operatorId = number(station.get("operator_id"));
        actor.require(permission, operatorId);
        if (actor.publicReader()) {
            if (!permission.equals("assets:read")) throw new AssetException(403, "FORBIDDEN", "需要后台操作权限");
            Map<String, Object> operator = repository.get("operator", operatorId, false);
            if (!"OPERATING".equals(station.get("status")) || number(operator.get("enabled")) != 1) {
                throw new AssetException(403, "FORBIDDEN", "仅能查看启用运营商的运营场站");
            }
        }
        return row;
    }

    private List<Long> lockTargets(String type, long id, String operation, Map<String, Object> requested) {
        Map<String, Object> row = repository.get(table(type), id, false);
        SortedSet<Long> piles = new TreeSet<>();
        SortedSet<Long> stations = new TreeSet<>();
        if (type.equals("STATION")) {
            stations.add(id);
        } else {
            piles.add(type.equals("PILE") ? id : number(row.get("pile_id")));
            if (type.equals("GUN") && operation.equals("MIGRATE")) piles.add(id(requested.get("pileId")));
        }
        Map<Long, Long> pileStations = new LinkedHashMap<>();
        for (long pileId : piles) {
            long stationId = number(repository.get("charging_pile", pileId, false).get("station_id"));
            pileStations.put(pileId, stationId);
            stations.add(stationId);
        }
        if (type.equals("PILE") && operation.equals("MIGRATE")) stations.add(id(requested.get("stationId")));
        Map<Long, Long> stationOperators = new LinkedHashMap<>();
        SortedSet<Long> operators = new TreeSet<>();
        for (long stationId : stations) {
            long operatorId = number(repository.get("station", stationId, false).get("operator_id"));
            stationOperators.put(stationId, operatorId);
            operators.add(operatorId);
        }
        if (type.equals("STATION") && operation.equals("MIGRATE")) operators.add(id(requested.get("operatorId")));
        for (long operatorId : operators) repository.get("operator", operatorId, true);
        for (long stationId : stations) {
            if (number(repository.get("station", stationId, true).get("operator_id")) != stationOperators.get(stationId)) {
                throw new AssetException(409, "INVALID_STATE_TRANSITION", "场站归属已变化，请重试");
            }
        }
        if (type.equals("STATION")) {
            for (var pile : repository.query("SELECT id FROM charging_pile WHERE station_id=? ORDER BY id", id)) {
                piles.add(number(pile.get("id")));
            }
        }
        // Lock every pile before any gun, then lock all guns globally in ascending ID order.
        for (long pileId : piles) {
            Map<String, Object> locked = repository.get("charging_pile", pileId, true);
            Long expectedStation = pileStations.get(pileId);
            if (expectedStation != null && number(locked.get("station_id")) != expectedStation) {
                throw new AssetException(409, "INVALID_STATE_TRANSITION", "充电桩归属已变化，请重试");
            }
        }
        List<Long> gunIds = piles.isEmpty() ? List.of() : repository.query(
                "SELECT id FROM charging_gun WHERE pile_id IN ("
                        + String.join(",", Collections.nCopies(piles.size(), "?")) + ") ORDER BY id FOR UPDATE",
                piles.toArray()).stream().map(gun -> number(gun.get("id"))).toList();
        if (type.equals("GUN")) {
            Map<String, Object> locked = repository.get("charging_gun", id, false);
            if (!Objects.equals(row.get("pile_id"), locked.get("pile_id"))) {
                throw new AssetException(409, "INVALID_STATE_TRANSITION", "设备归属已变化，请重试");
            }
        }
        return gunIds;
    }

    private Map<String, Object> mutation(String type, String operation, Map<String, Object> requested) {
        Map<String, Object> values = new LinkedHashMap<>();
        if (Set.of("MODIFY", "RETROFIT", "MIGRATE").contains(operation)) {
            requested.forEach((key, value) -> {
                if (key.equals("contactPhone")) {
                    if (value == null) phones.apply(values, null);
                    else {
                        Map<String, Object> encrypted = object(value);
                        values.put("contact_phone_cipher", Base64.getDecoder().decode(String.valueOf(encrypted.get("cipher"))));
                        values.put("contact_phone_mask", encrypted.get("mask"));
                    }
                } else values.put(snake(key), sqlValue(key, value));
            });
        } else if (type.equals("STATION")) {
            values.put("status", switch (operation) {
                case "ENABLE" -> "OPERATING";
                case "DISABLE" -> "SUSPENDED";
                default -> "RETIRED";
            });
        } else {
            values.put("enabled", operation.equals("ENABLE") ? 1 : 0);
            if (operation.equals("RETIRE")) values.put("retired_at", now());
        }
        return values;
    }

    private void validateRequested(String type, String operation, Map<String, Object> requested) {
        Set<String> allowed = Set.of("MODIFY", "RETROFIT").contains(operation) ? EDITABLE.get(type)
                : operation.equals("MIGRATE") ? Set.of(PARENTS.get(type)) : Set.of();
        fields(requested, allowed);
        if (Set.of("MODIFY", "RETROFIT", "MIGRATE").contains(operation) && requested.isEmpty()) {
            throw invalid("变更字段不能为空");
        }
        if (operation.equals("MIGRATE")) id(requested.get(PARENTS.get(type)));
        requested.forEach((key, value) -> {
            if (key.equals("contactPhone")) return;
            if (Set.of("commissionedOn", "remark").contains(key) && value == null) return;
            sqlValue(key, value);
        });
    }

    private Object sqlValue(String key, Object value) {
        return switch (key) {
            case "operatorId", "stationId", "pileId" -> id(value);
            case "gunNo", "gunCapacity" -> integer(value, 1, 32767);
            case "parkingSpaces" -> integer(value, 0, Integer.MAX_VALUE);
            case "ratedPowerKw", "maxPowerKw" -> decimal(value, 2, new BigDecimal("0.01"), new BigDecimal("999999.99"));
            case "longitude" -> decimal(value, 7, new BigDecimal("-180"), new BigDecimal("180"));
            case "latitude" -> decimal(value, 7, new BigDecimal("-90"), new BigDecimal("90"));
            case "gunType" -> choice(value, Set.of("DC_FAST", "AC_SLOW"));
            case "commissionedOn", "warrantyExpiresOn" -> value == null && key.equals("commissionedOn") ? null : date(value);
            case "remark" -> nullableText(value, 500);
            case "businessHours", "address" -> text(value, 255);
            case "parkingFeeStandard" -> text(value, 500);
            case "communicationProtocol" -> text(value, 64);
            default -> text(value, 100);
        };
    }

    private void validateDestination(String type, String operation, Map<String, Object> mutation, AssetActor actor) {
        if (!operation.equals("MIGRATE")) return;
        long id = number(mutation.get(snake(PARENTS.get(type))));
        if (type.equals("STATION")) {
            repository.get("operator", id, false);
            actor.requireOperator(id);
        } else target(type.equals("PILE") ? "STATION" : "PILE", id, actor, "assets:review");
    }

    private void validateConfiguration(String type, long id, Map<String, Object> current, Map<String, Object> mutation) {
        Map<String, Object> candidate = new LinkedHashMap<>(current);
        candidate.putAll(mutation);
        if (type.equals("STATION")) return;
        if (type.equals("PILE")) {
            long configured = repository.count("SELECT COUNT(*) FROM charging_gun WHERE pile_id=? AND retired_at IS NULL", id);
            if (configured > number(candidate.get("gun_capacity"))
                    || sumPower(id, null).compareTo(new BigDecimal(candidate.get("rated_power_kw").toString())) > 0) {
                throw invalid("枪数量或配置功率超出充电桩容量");
            }
            Object commissioned = candidate.get("commissioned_on");
            if (commissioned != null && date(candidate.get("warranty_expires_on")).isBefore(date(commissioned))) {
                throw invalid("质保截止日期不能早于投运日期");
            }
        } else {
            long pileId = number(candidate.get("pile_id"));
            Map<String, Object> pile = repository.get("charging_pile", pileId, false);
            long otherCount = repository.count("SELECT COUNT(*) FROM charging_gun WHERE pile_id=? AND id<>? AND retired_at IS NULL", pileId, id);
            if (candidate.get("retired_at") == null && (otherCount + 1 > number(pile.get("gun_capacity"))
                    || sumPower(pileId, id).add(new BigDecimal(candidate.get("max_power_kw").toString()))
                    .compareTo(new BigDecimal(pile.get("rated_power_kw").toString())) > 0)) {
                throw invalid("枪数量或配置功率超出目标充电桩容量");
            }
            if (candidate.get("retired_at") == null && pile.get("retired_at") != null) {
                throw new AssetException(409, "INVALID_STATE_TRANSITION", "不能配置到已退役充电桩");
            }
        }
    }

    private BigDecimal sumPower(long pileId, Long excludeGun) {
        Map<String, Object> row = excludeGun == null
                ? repository.one("SELECT COALESCE(SUM(max_power_kw),0) AS total FROM charging_gun WHERE pile_id=? AND retired_at IS NULL", pileId)
                : repository.one("SELECT COALESCE(SUM(max_power_kw),0) AS total FROM charging_gun WHERE pile_id=? AND id<>? AND retired_at IS NULL", pileId, excludeGun);
        return new BigDecimal(row.get("total").toString());
    }

    private boolean downgraded(Map<String, Object> current, Map<String, Object> mutation) {
        for (String key : Set.of("rated_power_kw", "max_power_kw", "gun_capacity")) {
            if (mutation.containsKey(key) && new BigDecimal(mutation.get(key).toString())
                    .compareTo(new BigDecimal(current.get(key).toString())) < 0) return true;
        }
        return false;
    }

    private void requireNoActiveOrders(String type, long id) {
        String condition = switch (type) {
            case "STATION" -> "p.station_id=?";
            case "PILE" -> "p.id=?";
            default -> "g.id=?";
        };
        if (repository.count("SELECT COUNT(*) FROM charging_order o JOIN charging_gun g ON g.id=o.gun_id"
                + " JOIN charging_pile p ON p.id=g.pile_id WHERE o.status='CHARGING' AND " + condition, id) > 0) {
            throw new AssetException(409, "ACTIVE_ORDER_EXISTS", "资产存在活动充电订单");
        }
    }

    private void refresh(List<Long> gunIds, String prefix, AssetActor actor) {
        for (long id : gunIds) devices.refreshAvailability(id, "ASSETS", prefix + "-" + id, actor);
    }

    private Map<String, Object> snapshot(String type, String operation, Map<String, Object> current,
                                         Map<String, Object> requested) {
        Map<String, Object> result = new LinkedHashMap<>();
        Set<String> columns = new LinkedHashSet<>();
        columns.add(snake(PARENTS.get(type)));
        if (!type.equals("STATION")) columns.add("retired_at");
        if (Set.of("ENABLE", "DISABLE", "RETIRE").contains(operation)) {
            columns.add(type.equals("STATION") ? "status" : "enabled");
        }
        for (String key : requested.keySet()) {
            if (key.equals("contactPhone")) {
                columns.add("contact_phone_mask");
                result.put("contact_phone_fingerprint", phoneFingerprint(current.get("contact_phone_cipher")));
            } else columns.add(snake(key));
        }
        for (String key : columns) result.put(key, canonical(current.get(key)));
        return result;
    }

    private String phoneFingerprint(Object cipher) {
        if (cipher == null) return null;
        try {
            byte[] bytes = cipher instanceof byte[] value ? value : cipher.toString().getBytes(StandardCharsets.UTF_8);
            return HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException impossible) {
            throw new IllegalStateException(impossible);
        }
    }

    private Map<String, Object> acceptance(Map<String, Object> row) {
        Map<String, Object> result = new LinkedHashMap<>(row);
        result.put("config_snapshot", parseObject(row.get("config_snapshot")));
        return result;
    }

    private Map<String, Object> change(Map<String, Object> row) {
        Map<String, Object> result = new LinkedHashMap<>(row);
        String type = typeOf(row);
        result.put("target_type", type);
        result.put("target_id", row.get(column(type) + "_id"));
        result.remove("station_id"); result.remove("pile_id"); result.remove("gun_id");
        result.put("before_data", parseObject(row.get("before_data")));
        Map<String, Object> requested = new LinkedHashMap<>(parseObject(row.get("requested_data")));
        if (requested.get("contactPhone") instanceof Map<?, ?> phone) requested.put("contactPhone", phone.get("mask"));
        result.put("requested_data", requested);
        return result;
    }

    private String typeOf(Map<String, Object> row) {
        if (row.get("station_id") != null) return "STATION";
        if (row.get("pile_id") != null) return "PILE";
        if (row.get("gun_id") != null) return "GUN";
        throw invalid("变更申请缺少目标");
    }

    private String table(String type) {
        return switch (type) {
            case "STATION" -> "station"; case "PILE" -> "charging_pile"; case "GUN" -> "charging_gun";
            default -> throw invalid("资产类型错误");
        };
    }

    private String column(String type) { return type.toLowerCase(Locale.ROOT); }
    private record Page(int number, int size) { long offset() { return ((long) number - 1) * size; } }
    private Page page(Map<String, String> params) {
        return new Page(integer(params.getOrDefault("page", "1"), 1, Integer.MAX_VALUE),
                integer(params.getOrDefault("pageSize", "20"), 1, 100));
    }
    private Map<String, Object> paged(List<Map<String, Object>> items, long total, Page page) {
        return Map.of("items", items, "total", total, "page", page.number(), "pageSize", page.size());
    }
    private void fields(Map<String, ?> values, Set<String> allowed) {
        if (!allowed.containsAll(values.keySet())) throw invalid("包含不支持的字段");
    }
    @SuppressWarnings("unchecked")
    private Map<String, Object> object(Object value) {
        if (!(value instanceof Map<?, ?> map) || map.keySet().stream().anyMatch(key -> !(key instanceof String))) {
            throw invalid("必须提供 JSON 对象");
        }
        return (Map<String, Object>) map;
    }
    private Map<String, Object> parseObject(Object value) {
        if (value instanceof Map<?, ?>) return object(value);
        try {
            String source = value instanceof byte[] bytes ? new String(bytes, StandardCharsets.UTF_8) : String.valueOf(value);
            return json.readValue(source, new TypeReference<LinkedHashMap<String, Object>>() {});
        } catch (Exception failure) { throw invalid("JSON 数据格式错误"); }
    }
    private String encode(Object value) {
        try { return json.writeValueAsString(value); }
        catch (Exception failure) { throw invalid("JSON 数据无法保存"); }
    }
    private Object canonical(Object value) {
        if (value instanceof Number number) return new BigDecimal(number.toString()).stripTrailingZeros().toPlainString();
        if (value instanceof Timestamp timestamp) return timestamp.toLocalDateTime().truncatedTo(ChronoUnit.MILLIS).toString();
        if (value instanceof LocalDateTime datetime) return datetime.truncatedTo(ChronoUnit.MILLIS).toString();
        if (value instanceof java.sql.Date date) return date.toLocalDate().toString();
        if (value instanceof LocalDate date) return date.toString();
        if (value instanceof Boolean bool) return bool ? "1" : "0";
        return value;
    }
    private String snake(String key) { return key.replaceAll("([a-z])([A-Z])", "$1_$2").toLowerCase(Locale.ROOT); }
    private long number(Object value) { return ((Number) value).longValue(); }
    private long id(Object value) {
        try {
            if (value == null || !value.toString().matches("[1-9][0-9]*")) throw invalid("编号必须是正整数");
            return Long.parseLong(value.toString());
        } catch (NumberFormatException failure) { throw invalid("编号超出支持范围"); }
    }
    private int integer(Object value, int minimum, int maximum) {
        try {
            if (value == null || !value.toString().matches("[0-9]+")) throw invalid("必须是整数");
            int parsed = Integer.parseInt(value.toString());
            if (parsed < minimum || parsed > maximum) throw invalid("整数超出允许范围");
            return parsed;
        } catch (NumberFormatException failure) { throw invalid("整数超出允许范围"); }
    }
    private BigDecimal decimal(Object value, int scale, BigDecimal minimum, BigDecimal maximum) {
        try {
            if (!(value instanceof String decimal) || !decimal.matches("-?[0-9]+(\\.[0-9]+)?")) {
                throw invalid("小数参数必须使用十进制字符串");
            }
            BigDecimal parsed = new BigDecimal(value.toString());
            if (parsed.scale() > scale || parsed.compareTo(minimum) < 0 || parsed.compareTo(maximum) > 0) {
                throw invalid("小数精度或范围不合法");
            }
            return parsed;
        } catch (NumberFormatException failure) { throw invalid("小数格式错误"); }
    }
    private String text(Object value, int maximum) {
        if (!(value instanceof String text) || text.isBlank() || text.length() > maximum) throw invalid("文本为空或长度超限");
        return text.trim();
    }
    private String nullableText(Object value, int maximum) {
        if (value == null) return null;
        if (!(value instanceof String text) || text.length() > maximum) throw invalid("文本长度或类型错误");
        return text.trim();
    }
    private String choice(Object value, Set<String> choices) {
        String text = text(value, 32);
        if (!choices.contains(text)) throw invalid("枚举值错误");
        return text;
    }
    private Instant instant(Object value) {
        try { return OffsetDateTime.parse(text(value, 64)).toInstant().truncatedTo(ChronoUnit.MILLIS); }
        catch (java.time.format.DateTimeParseException failure) { throw invalid("时间必须为带偏移的 ISO 8601 格式"); }
    }
    private LocalDate date(Object value) {
        if (value instanceof java.sql.Date date) return date.toLocalDate();
        if (value instanceof LocalDate date) return date;
        try { return LocalDate.parse(String.valueOf(value)); }
        catch (java.time.format.DateTimeParseException failure) { throw invalid("日期格式必须为 YYYY-MM-DD"); }
    }
    private LocalDateTime utc(Instant value) { return LocalDateTime.ofInstant(value, ZoneOffset.UTC).truncatedTo(ChronoUnit.MILLIS); }
    private LocalDateTime now() { return utc(Instant.now()); }
    private AssetException invalid(String message) { return new AssetException(400, "VALIDATION_ERROR", message); }
    private void rejectSecrets(Object value) {
        if (value instanceof Map<?, ?> map) {
            for (var entry : map.entrySet()) {
                String key = entry.getKey().toString().replace("_", "").toLowerCase(Locale.ROOT);
                if (key.contains("password") || key.contains("secret") || key.contains("privatekey")
                        || key.contains("apikey") || key.equals("token")) throw invalid("配置快照不得包含密码、密钥或令牌");
                rejectSecrets(entry.getValue());
            }
        } else if (value instanceof Iterable<?> values) values.forEach(this::rejectSecrets);
    }
}
