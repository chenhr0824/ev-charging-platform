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
    private static final Set<String> ACCEPTANCE_RESULTS = Set.of("PASS", "FAIL");
    private static final Set<String> TECHNICAL_FIELDS = Set.of("model", "ratedPowerKw", "gunCapacity",
            "communicationProtocol", "gunNo", "gunType", "interfaceStandard", "maxPowerKw");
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
                "configSnapshot", "acceptedAt", "notes", "nameplateCheckResult", "interfaceCheckResult"));
        target("PILE", pileId, actor, "assets:write");
        lockTargets("PILE", pileId, "MODIFY", Map.of());
        Map<String, Object> pile = target("PILE", pileId, actor, "assets:write");
        if (pile.get("retired_at") != null) {
            throw new AssetException(409, "INVALID_STATE_TRANSITION", "退役设备不能重新验收");
        }
        String protocol = choice(body.get("protocolTestResult"), ACCEPTANCE_RESULTS);
        String result = choice(body.get("acceptanceResult"), ACCEPTANCE_RESULTS);
        String nameplate = choice(body.get("nameplateCheckResult"), ACCEPTANCE_RESULTS);
        String connection = choice(body.get("interfaceCheckResult"), ACCEPTANCE_RESULTS);
        Instant tested = instant(body.get("protocolTestedAt"));
        Instant accepted = instant(body.get("acceptedAt"));
        if (tested.isAfter(accepted) || accepted.isAfter(Instant.now())
                || (result.equals("PASS") && !(protocol.equals("PASS") && nameplate.equals("PASS")
                        && connection.equals("PASS")))) {
            throw invalid("协议测试结果、验收结果或时间顺序不合法");
        }
        Map<String, Object> observations = object(body.getOrDefault("configSnapshot", Map.of()));
        rejectSecrets(observations);
        validateConfiguration("PILE", pileId, pile, Map.of());
        List<Map<String, Object>> guns = repository.query(
                "SELECT id,gun_no,gun_type,interface_standard,max_power_kw FROM charging_gun "
                        + "WHERE pile_id=? AND retired_at IS NULL ORDER BY gun_no,id", pileId);
        if (result.equals("PASS") && guns.isEmpty()) throw invalid("通过验收前须登记至少一把充电枪");
        Map<String, Object> snapshot = Map.of(
                "model", pile.get("model"), "communicationProtocol", pile.get("communication_protocol"),
                "ratedPowerKw", canonical(pile.get("rated_power_kw")), "gunCapacity", pile.get("gun_capacity"),
                "guns", guns.stream().map(gun -> Map.of(
                        "id", String.valueOf(gun.get("id")), "gunNo", gun.get("gun_no"), "gunType", gun.get("gun_type"),
                        "interfaceStandard", gun.get("interface_standard"),
                        "maxPowerKw", canonical(gun.get("max_power_kw")))).toList(),
                "nameplateCheckResult", nameplate, "interfaceCheckResult", connection, "observations", observations);
        String notes = body.containsKey("notes") ? text(body.get("notes"), 1000)
                : "铭牌核对 " + nameplate + "，枪接口核对 " + connection;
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
        if (type.equals("PILE") && operation.equals("RETIRE")) {
            lockTargets(type, id, operation, requested);
            current = target(type, id, actor, "assets:write");
        }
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
    public Map<String, Object> detailChange(long requestId, AssetActor actor) {
        requireChangeReader(actor);
        Map<String, Object> row = repository.get("asset_change_request", requestId, false);
        String type = typeOf(row);
        target(type, number(row.get(column(type) + "_id")), actor, "assets:read");
        Map<String, Object> snapshot = repository.one(
                "SELECT after_data FROM asset_change_applied_snapshot WHERE request_id=?", requestId);
        if (snapshot != null) row.put("after_data", snapshot.get("after_data"));
        return change(row);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> pageChanges(Map<String, String> params, AssetActor actor) {
        fields(params, Set.of("status", "targetType", "targetId", "page", "pageSize"));
        requireChangeReader(actor);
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
        return paged(repository.query("SELECT r.*,a.after_data" + from
                        + " LEFT JOIN asset_change_applied_snapshot a ON a.request_id=r.id" + where
                        + " ORDER BY r.submitted_at DESC,r.id DESC LIMIT ? OFFSET ?", args.toArray())
                        .stream().map(this::change).toList(), total, page);
    }

    private void requireChangeReader(AssetActor actor) {
        actor.require("assets:read", null);
        if (actor.publicReader()) throw new AssetException(403, "FORBIDDEN", "变更申请仅向后台授权人员开放");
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
        String operation = String.valueOf(initial.get("change_type"));
        Map<String, Object> requested = storedRequest(type, operation, initial.get("requested_data"));
        // Device rows precede the request row, including both parents in a gun migration.
        List<Long> pileIds = lockTargets(type, targetId, operation, requested);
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
        Map<String, Object> currentSnapshot = snapshot(type, operation, current, requested);
        for (var entry : before.entrySet()) {
            if (!Objects.equals(canonical(entry.getValue()), canonical(currentSnapshot.get(entry.getKey())))) {
                throw new AssetException(409, "INVALID_STATE_TRANSITION", "资产已变更，请重新提交申请");
            }
        }
        if ((type.equals("PILE") && operation.equals("RETIRE") && !before.containsKey("guns"))
                || (changesConfiguration(type, operation, requested) && number(current.get("enabled")) == 1
                && !before.containsKey("enabled"))) {
            throw new AssetException(409, "VERSION_CONFLICT", "原申请未记录受影响的档案，请重新提交");
        }
        validateRequested(type, operation, requested);
        if (current.get("retired_at") != null || "RETIRED".equals(current.get("status"))) {
            throw new AssetException(409, "INVALID_STATE_TRANSITION", "退役资产不能再次变更");
        }
        Map<String, Object> mutation = mutation(type, operation, requested);
        validateConfiguration(type, targetId, current, mutation);
        validateDestination(type, operation, current, mutation, actor);
        boolean configurationChange = changesConfiguration(type, operation, requested);
        if (Set.of("DISABLE", "RETIRE", "MIGRATE", "RETROFIT").contains(operation) || configurationChange) {
            requireNoActiveOrders(type, targetId);
        }
        if (operation.equals("RETROFIT") && (type.equals("STATION") ? "OPERATING".equals(current.get("status"))
                : number(current.get("enabled")) == 1)) {
            throw new AssetException(409, "INVALID_STATE_TRANSITION", "改造前必须先停用设施");
        }
        if (configurationChange) mutation.put("enabled", 0);
        if (operation.equals("ENABLE")) {
            validateEnable(type, current);
            if (type.equals("PILE") && current.get("monitoring_started_at") == null) {
                mutation.put("monitoring_started_at", now());
            }
        }
        if (type.equals("PILE") && operation.equals("RETIRE")) {
            for (var gun : repository.query(
                    "SELECT id,version FROM charging_gun WHERE pile_id=? AND retired_at IS NULL ORDER BY id", targetId)) {
                repository.update("charging_gun", number(gun.get("id")),
                        Map.of("enabled", 0, "retired_at", mutation.get("retired_at"),
                                "version", Math.incrementExact(number(gun.get("version")))));
            }
        }
        if (!type.equals("STATION")) mutation.put("version", Math.incrementExact(number(current.get("version"))));
        repository.update(table(type), targetId, mutation);
        String after = encode(snapshot(type, operation, repository.get(table(type), targetId, false), requested));
        repository.saveAppliedChangeSnapshot(requestId, after);
        update.put("status", "APPLIED");
        update.put("applied_at", now());
        repository.update("asset_change_request", requestId, update);
        for (long pileId : pileIds) {
            devices.refreshPile(pileId, "ASSETS", "CHANGE-" + requestId + "-PILE-" + pileId, actor);
        }
        Map<String, Object> applied = repository.get("asset_change_request", requestId, false);
        applied.put("after_data", after);
        return change(applied);
    }

    @Transactional(readOnly = true)
    public Map<String, Object> pageHistory(String type, long id, Map<String, String> params, AssetActor actor) {
        fields(params, Set.of("from", "to", "sourceModule", "page", "pageSize"));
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
        if (params.containsKey("sourceModule")) {
            where.append(" AND source_module=?");
            args.add(choice(params.get("sourceModule"), Set.of("ASSETS", "BILLING", "MONITORING")));
        }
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
        if (!piles.isEmpty()) {
            repository.query("SELECT id FROM charging_gun WHERE pile_id IN ("
                            + String.join(",", Collections.nCopies(piles.size(), "?")) + ") ORDER BY id FOR UPDATE",
                    piles.toArray());
        }
        if (type.equals("GUN")) {
            Map<String, Object> locked = repository.get("charging_gun", id, false);
            if (!Objects.equals(row.get("pile_id"), locked.get("pile_id"))) {
                throw new AssetException(409, "INVALID_STATE_TRANSITION", "设备归属已变化，请重试");
            }
        }
        return List.copyOf(piles);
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
        fields(requested, changeFields(type, operation));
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

    private Set<String> changeFields(String type, String operation) {
        return switch (operation) {
            case "MODIFY", "RETROFIT" -> EDITABLE.get(type);
            case "MIGRATE" -> Set.of(PARENTS.get(type));
            default -> Set.of();
        };
    }

    private Map<String, Object> storedRequest(String type, String operation, Object data) {
        Map<String, Object> fields = new LinkedHashMap<>(parseObject(data));
        for (String field : changeFields(type, operation)) {
            String previous = snake(field);
            if (!previous.equals(field) && fields.containsKey(previous) && !fields.containsKey(field)) {
                Object value = fields.remove(previous);
                if (Set.of("ratedPowerKw", "maxPowerKw", "longitude", "latitude").contains(field)
                        && value instanceof Number number) {
                    value = new BigDecimal(number.toString()).toPlainString();
                }
                fields.put(field, value);
            }
        }
        return fields;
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

    private void validateDestination(String type, String operation, Map<String, Object> current,
                                     Map<String, Object> mutation, AssetActor actor) {
        if (!operation.equals("MIGRATE")) return;
        String parentColumn = snake(PARENTS.get(type));
        long id = number(mutation.get(parentColumn));
        if (id == number(current.get(parentColumn))) throw invalid("迁移目标必须与当前归属不同");
        if (type.equals("STATION")) {
            repository.get("operator", id, false);
            actor.requireOperator(id);
            return;
        }
        Map<String, Object> destination = target(type.equals("PILE") ? "STATION" : "PILE",
                id, actor, "assets:review");
        Map<String, Object> station = type.equals("PILE") ? destination
                : repository.get("station", number(destination.get("station_id")), false);
        if ("RETIRED".equals(station.get("status")) || destination.get("retired_at") != null) {
            throw new AssetException(409, "INVALID_STATE_TRANSITION", "迁移目标已退役");
        }
    }

    private void validateConfiguration(String type, long id, Map<String, Object> current, Map<String, Object> mutation) {
        Map<String, Object> candidate = new LinkedHashMap<>(current);
        candidate.putAll(mutation);
        if (type.equals("STATION")) return;
        if (type.equals("PILE")) {
            Map<String, Object> limits = repository.one("SELECT COUNT(*) AS gun_count,"
                    + " COALESCE(MAX(gun_no),0) AS max_gun_no, COALESCE(MAX(max_power_kw),0) AS max_gun_power"
                    + " FROM charging_gun WHERE pile_id=?", id);
            long capacity = number(candidate.get("gun_capacity"));
            if (number(limits.get("gun_count")) > capacity || number(limits.get("max_gun_no")) > capacity
                    || new BigDecimal(limits.get("max_gun_power").toString())
                    .compareTo(new BigDecimal(candidate.get("rated_power_kw").toString())) > 0) {
                throw invalid("枪数量或配置功率超出充电桩容量");
            }
            Object commissioned = candidate.get("commissioned_on");
            if (commissioned != null && (date(commissioned).isAfter(LocalDate.now(ZoneOffset.UTC))
                    || date(candidate.get("warranty_expires_on")).isBefore(date(commissioned)))) {
                throw invalid("投运日期不得晚于今天或质保截止日期");
            }
            if (mutation.containsKey("commissioned_on")) {
                LocalDate firstAcceptance = firstPassingAcceptance(id);
                if (commissioned == null && current.get("commissioned_on") != null) {
                    throw invalid("已登记的投运日期不能清空");
                }
                if (commissioned != null && firstAcceptance != null && date(commissioned).isBefore(firstAcceptance)) {
                    throw invalid("投运日期不得早于首次验收通过日");
                }
            }
        } else {
            long pileId = number(candidate.get("pile_id"));
            Map<String, Object> pile = repository.get("charging_pile", pileId, false);
            long capacity = number(pile.get("gun_capacity"));
            long gunNo = number(candidate.get("gun_no"));
            long otherCount = repository.count("SELECT COUNT(*) FROM charging_gun WHERE pile_id=? AND id<>?", pileId, id);
            if (otherCount + 1 > capacity || gunNo > capacity || new BigDecimal(candidate.get("max_power_kw").toString())
                    .compareTo(new BigDecimal(pile.get("rated_power_kw").toString())) > 0) {
                throw invalid("枪数量或配置功率超出目标充电桩容量");
            }
            if (repository.count("SELECT COUNT(*) FROM charging_gun WHERE pile_id=? AND gun_no=? AND id<>?",
                    pileId, gunNo, id) > 0) {
                throw new AssetException(409, "STATE_CONFLICT", "充电枪序号已存在");
            }
            if (pile.get("retired_at") != null) {
                throw new AssetException(409, "INVALID_STATE_TRANSITION", "不能配置到已退役充电桩");
            }
        }
    }

    private boolean changesConfiguration(String type, String operation, Map<String, Object> requested) {
        return !type.equals("STATION") && (operation.equals("MIGRATE") || operation.equals("RETROFIT")
                || (operation.equals("MODIFY") && requested.keySet().stream().anyMatch(TECHNICAL_FIELDS::contains)));
    }

    private void validateEnable(String type, Map<String, Object> current) {
        Map<String, Object> station = current;
        if (!type.equals("STATION")) {
            Map<String, Object> pile = type.equals("PILE") ? current
                    : repository.get("charging_pile", number(current.get("pile_id")), false);
            long pileId = number(pile.get("id"));
            if (!devices.hasValidAcceptance(pileId)) {
                throw new AssetException(409, "ACCEPTANCE_REQUIRED", "设备配置必须通过验收后才能启用");
            }
            LocalDate firstAcceptance = firstPassingAcceptance(pileId);
            Object commissioned = pile.get("commissioned_on");
            if (commissioned == null || firstAcceptance == null || date(commissioned).isBefore(firstAcceptance)
                    || date(commissioned).isAfter(LocalDate.now(ZoneOffset.UTC))) {
                throw new AssetException(409, "INVALID_STATE_TRANSITION", "充电桩投运日期须在首次验收通过日至今天之间");
            }
            if (type.equals("GUN") && (number(pile.get("enabled")) != 1 || pile.get("retired_at") != null)) {
                throw new AssetException(409, "INVALID_STATE_TRANSITION", "所属充电桩未启用或已退役");
            }
            station = repository.get("station", number(pile.get("station_id")), false);
            if (!"OPERATING".equals(station.get("status"))) {
                throw new AssetException(409, "INVALID_STATE_TRANSITION", "所属场站尚未运营");
            }
        }
        Map<String, Object> operator = repository.get("operator", number(station.get("operator_id")), false);
        if (number(operator.get("enabled")) != 1) {
            throw new AssetException(409, "INVALID_STATE_TRANSITION", "所属运营商已停用");
        }
    }

    private LocalDate firstPassingAcceptance(long pileId) {
        Map<String, Object> result = repository.one(
                "SELECT DATE(MIN(accepted_at)) AS accepted_on FROM pile_acceptance "
                        + "WHERE pile_id=? AND protocol_test_result='PASS' AND acceptance_result='PASS'", pileId);
        Object accepted = result.get("accepted_on");
        return accepted == null ? null : date(accepted);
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

    private Map<String, Object> snapshot(String type, String operation, Map<String, Object> current,
                                         Map<String, Object> requested) {
        Map<String, Object> result = new LinkedHashMap<>();
        Set<String> columns = new LinkedHashSet<>();
        columns.add(snake(PARENTS.get(type)));
        if (!type.equals("STATION")) columns.add("retired_at");
        if (Set.of("ENABLE", "DISABLE", "RETIRE").contains(operation)
                || changesConfiguration(type, operation, requested)) {
            columns.add(type.equals("STATION") ? "status" : "enabled");
        }
        for (String key : requested.keySet()) {
            if (key.equals("contactPhone")) {
                columns.add("contact_phone_mask");
                result.put("contact_phone_fingerprint", phoneFingerprint(current.get("contact_phone_cipher")));
            } else columns.add(snake(key));
        }
        for (String key : columns) result.put(key, canonical(current.get(key)));
        if (type.equals("PILE") && operation.equals("RETIRE")) {
            List<Map<String, Object>> guns = repository.query(
                    "SELECT id,enabled,retired_at FROM charging_gun WHERE pile_id=? ORDER BY id", current.get("id"));
            result.put("guns", guns.stream().map(gun -> {
                Map<String, Object> configuration = new LinkedHashMap<>();
                configuration.put("id", canonical(gun.get("id")));
                configuration.put("enabled", canonical(gun.get("enabled")));
                configuration.put("retired_at", canonical(gun.get("retired_at")));
                return configuration;
            }).toList());
        }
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
        if (row.get("after_data") != null) result.put("after_data", parseObject(row.get("after_data")));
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
