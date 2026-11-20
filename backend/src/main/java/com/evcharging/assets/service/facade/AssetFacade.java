package com.evcharging.assets.service.facade;

import com.evcharging.assets.dto.DeviceContext;
import com.evcharging.assets.dto.GunContext;
import com.evcharging.assets.security.AssetActor;
import com.evcharging.assets.service.AssetException;
import com.evcharging.assets.service.AssetRepository;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The only A-module writer of current device status and status histories.
 * B and C must call the command methods inside their existing transaction.
 */
@Service
public class AssetFacade {
    private static final Set<String> SOURCES = Set.of("ASSETS", "BILLING", "MONITORING");
    private static final Set<String> CONFIG_FIELDS = Set.of(
            "model", "ratedPowerKw", "gunCapacity", "communicationProtocol",
            "commissionedOn", "warrantyExpiresOn", "gunType", "interfaceStandard",
            "maxPowerKw", "gunNo");
    private final AssetRepository repository;
    private final ObjectMapper json;

    public AssetFacade(AssetRepository repository, ObjectMapper json) {
        this.repository = repository;
        this.json = json;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public GunContext claimGun(long gunId, String sourceEventId, AssetActor actor) {
        requireEvent("BILLING", sourceEventId);
        if (actor == null || actor.accountId() == null || actor.accountId() <= 0) {
            throw new AssetException(401, "UNAUTHENTICATED", "占枪需要服务端登录身份");
        }
        Map<String, Object> located = repository.get("charging_gun", gunId, false);
        DeviceContext device = lockDeviceContext(number(located, "pile_id"), gunId);
        String fingerprint = fingerprint("CLAIM", gunId, actor);
        Map<String, Object> receipt = receipt("BILLING", sourceEventId, fingerprint);
        if (receipt != null) {
            return decode(receipt.get("result_json"), GunContext.class);
        }
        if (unavailableReason(gunId) != null) {
            throw new AssetException(409, "GUN_UNAVAILABLE", "该充电枪当前不可用");
        }
        Map<String, Object> gun = repository.get("charging_gun", gunId, false);
        Instant now = now();
        transition("charging_gun", gun, "OCCUPIED", "BILLING", sourceEventId,
                "CLAIM_GUN", actor, now);
        Map<String, Object> pile = repository.get("charging_pile", device.pileId(), false);
        transition("charging_pile", pile, "OCCUPIED", "BILLING", sourceEventId,
                "CLAIM_GUN", actor, now);
        GunContext result = new GunContext(gunId, device.pileId(), device.stationId(),
                device.operatorId(), decimal(gun.get("max_power_kw")));
        saveReceipt("BILLING", sourceEventId, "CLAIM", fingerprint, gunId, actor, result);
        return result;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Map<String, Object> refreshAvailability(long gunId, String sourceModule,
                                                  String sourceEventId, AssetActor actor) {
        requireEvent(sourceModule, sourceEventId);
        Map<String, Object> located = repository.get("charging_gun", gunId, false);
        DeviceContext device = lockDeviceContext(number(located, "pile_id"), gunId);
        String fingerprint = fingerprint("REFRESH", gunId, actor);
        Map<String, Object> receipt = receipt(sourceModule, sourceEventId, fingerprint);
        if (receipt != null) {
            return decode(receipt.get("result_json"), new TypeReference<>() {});
        }

        Map<String, Object> pile = repository.get("charging_pile", device.pileId(), false);
        Instant now = now();
        boolean pileFault = hasAlarm(device.pileId(), null, false);
        boolean offline = !communicating(pile, now) || hasAlarm(device.pileId(), null, true);
        boolean occupied = false;
        for (Long id : device.gunIds()) {
            Map<String, Object> gun = repository.get("charging_gun", id, false);
            boolean activeOrder = hasActiveOrder(id);
            occupied |= activeOrder;
            String status = pileFault || hasAlarm(device.pileId(), id, false) ? "FAULT"
                    : offline || hasAlarm(device.pileId(), id, true) ? "OFFLINE"
                    : activeOrder ? "OCCUPIED" : "IDLE";
            transition("charging_gun", gun, status, sourceModule, sourceEventId,
                    "REFRESH_AVAILABILITY", actor, now);
        }
        String pileStatus = pileFault ? "FAULT" : offline ? "OFFLINE"
                : occupied ? "OCCUPIED" : "IDLE";
        transition("charging_pile", pile, pileStatus, sourceModule, sourceEventId,
                "REFRESH_AVAILABILITY", actor, now);
        Map<String, Object> result = stableGun(repository.get("charging_gun", gunId, false));
        result.put("station_id", device.stationId());
        result.put("operator_id", device.operatorId());
        String unavailable = unavailableReason(gunId);
        result.put("available", unavailable == null);
        result.put("unavailable_reason", unavailable);
        saveReceipt(sourceModule, sourceEventId, "REFRESH", fingerprint, gunId, actor, result);
        return result;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Map<String, Object> refreshPile(long pileId, String sourceModule,
                                          String sourceEventId, AssetActor actor) {
        requireEvent(sourceModule, sourceEventId);
        DeviceContext device = lockDeviceContext(pileId, null);
        if (!device.gunIds().isEmpty()) {
            refreshAvailability(device.gunIds().get(0), sourceModule, sourceEventId, actor);
            return repository.get("charging_pile", pileId, false);
        }
        String fingerprint = fingerprint("PILE_REFRESH", pileId, actor);
        Map<String, Object> receipt = receipt(sourceModule, sourceEventId, fingerprint);
        if (receipt != null) return decode(receipt.get("result_json"), new TypeReference<>() {});
        Map<String, Object> pile = repository.get("charging_pile", pileId, false);
        String next = hasAlarm(pileId, null, false) ? "FAULT"
                : !communicating(pile, now()) || hasAlarm(pileId, null, true) ? "OFFLINE" : "IDLE";
        transition("charging_pile", pile, next, sourceModule, sourceEventId,
                "REFRESH_EMPTY_PILE", actor, now());
        Map<String, Object> result = stableGun(repository.get("charging_pile", pileId, false));
        saveReceipt(sourceModule, sourceEventId, "PILE_REFRESH", fingerprint, null, pileId, actor, result);
        return result;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public DeviceContext lockDeviceContext(long pileId, Long gunId) {
        if (pileId <= 0 || (gunId != null && gunId <= 0)) {
            throw new AssetException(400, "VALIDATION_ERROR", "设备标识必须为正整数");
        }
        Map<String, Object> pile = repository.get("charging_pile", pileId, true);
        List<Map<String, Object>> guns = repository.query(
                "SELECT * FROM charging_gun WHERE pile_id=? ORDER BY id FOR UPDATE", pileId);
        List<Long> ids = guns.stream().map(g -> number(g, "id")).toList();
        if (gunId != null && !ids.contains(gunId)) {
            // Read once to distinguish a missing gun from a mismatched parent.
            repository.get("charging_gun", gunId, false);
            throw new AssetException(409, "DEVICE_RELATION_MISMATCH", "充电枪不属于指定充电桩");
        }
        Map<String, Object> station = repository.get("station", number(pile, "station_id"), false);
        return new DeviceContext(pileId, number(station, "id"),
                number(station, "operator_id"), ids);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordHeartbeat(long pileId, Instant receivedAt) {
        if (receivedAt == null || receivedAt.isAfter(now().plusSeconds(1))) {
            throw new AssetException(400, "VALIDATION_ERROR", "心跳时间无效");
        }
        Map<String, Object> pile = repository.get("charging_pile", pileId, true);
        if (pile.get("retired_at") != null) {
            throw new AssetException(409, "DEVICE_RETIRED", "退役设备不能更新心跳");
        }
        Instant previous = instant(pile.get("last_heartbeat_at"));
        Instant received = receivedAt.truncatedTo(ChronoUnit.MILLIS);
        if (previous != null && !received.isAfter(previous)) return;
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("last_heartbeat_at", utc(received));
        if (pile.get("monitoring_started_at") == null) {
            values.put("monitoring_started_at", utc(received));
        }
        values.put("updated_at", utc(now()));
        repository.update("charging_pile", pileId, values);
    }

    /** Returns the first non-startable reason in the shared contract's order. */
    @Transactional(readOnly = true)
    public String unavailableReason(long gunId) {
        Map<String, Object> gun = repository.get("charging_gun", gunId, false);
        Map<String, Object> pile = repository.get("charging_pile", number(gun, "pile_id"), false);
        Map<String, Object> station = repository.get("station", number(pile, "station_id"), false);
        Map<String, Object> operator = repository.get("operator", number(station, "operator_id"), false);
        if (!enabled(operator)) return "OPERATOR_DISABLED";
        if (!"OPERATING".equals(station.get("status"))) return "STATION_NOT_OPERATING";
        if (!enabled(pile) || !enabled(gun)) return "DEVICE_DISABLED";
        if (pile.get("retired_at") != null || gun.get("retired_at") != null) return "DEVICE_RETIRED";
        if (!hasValidAcceptance(number(pile, "id"))) return "ACCEPTANCE_REQUIRED";
        long pileId = number(pile, "id");
        if (hasAlarm(pileId, null, false) || hasAlarm(pileId, gunId, false)) return "DEVICE_FAULT";
        if (!communicating(pile, now()) || hasAlarm(pileId, null, true)
                || hasAlarm(pileId, gunId, true)) return "DEVICE_OFFLINE";
        if (hasActiveOrder(gunId) || "OCCUPIED".equals(gun.get("status"))) return "GUN_OCCUPIED";
        return null;
    }

    /**
     * A passing acceptance becomes stale after any later technical configuration
     * change, migration, retrofit or newly registered gun in that pile.
     */
    public boolean hasValidAcceptance(long pileId) {
        Map<String, Object> acceptance = repository.one(
                "SELECT * FROM pile_acceptance WHERE pile_id=? ORDER BY accepted_at DESC,id DESC LIMIT 1",
                pileId);
        if (acceptance == null || !"PASS".equals(acceptance.get("acceptance_result"))
                || !"PASS".equals(acceptance.get("protocol_test_result"))) return false;
        Instant acceptedAt = instant(acceptance.get("accepted_at"));
        if (acceptedAt == null || acceptedAt.isAfter(now())) return false;
        if (repository.count("SELECT COUNT(*) FROM charging_gun WHERE pile_id=? AND created_at>?",
                pileId, utc(acceptedAt)) > 0) return false;
        List<Map<String, Object>> changes = repository.query(
                "SELECT c.change_type,c.requested_data FROM asset_change_request c "
                + "LEFT JOIN charging_gun g ON g.id=c.gun_id "
                + "WHERE c.status='APPLIED' AND c.applied_at>? AND (c.pile_id=? OR g.pile_id=? "
                + "OR JSON_UNQUOTE(JSON_EXTRACT(c.before_data,'$.pile_id'))=CAST(? AS CHAR))",
                utc(acceptedAt), pileId, pileId, pileId);
        for (Map<String, Object> change : changes) {
            String kind = String.valueOf(change.get("change_type"));
            if (kind.equals("RETROFIT") || kind.equals("MIGRATE")) return false;
            if (kind.equals("MODIFY")) {
                Map<String, Object> fields = decode(change.get("requested_data"), new TypeReference<>() {});
                if (fields.keySet().stream().anyMatch(CONFIG_FIELDS::contains)) return false;
            }
        }
        return true;
    }

    private boolean communicating(Map<String, Object> pile, Instant at) {
        Instant heartbeat = instant(pile.get("last_heartbeat_at"));
        if (heartbeat == null || heartbeat.isAfter(at.plusSeconds(1))) return false;
        Map<String, Object> rule = repository.one(
                "SELECT offline_threshold_seconds FROM alarm_rule WHERE alarm_code='PILE_OFFLINE' AND enabled=1");
        if (rule == null || rule.get("offline_threshold_seconds") == null) return false;
        long threshold = ((Number) rule.get("offline_threshold_seconds")).longValue();
        return threshold == 120 && !heartbeat.isBefore(at.minusSeconds(threshold));
    }

    private boolean hasAlarm(long pileId, Long gunId, boolean offline) {
        String scope = gunId == null ? "gun_id IS NULL" : "gun_id=?";
        List<Object> args = new ArrayList<>();
        args.add(pileId);
        if (gunId != null) args.add(gunId);
        return repository.count("SELECT COUNT(*) FROM device_alarm WHERE pile_id=? AND " + scope
                + " AND status IN ('OPEN','ACKNOWLEDGED','PROCESSING') AND alarm_code"
                + (offline ? "='PILE_OFFLINE'" : "<>'PILE_OFFLINE'"), args.toArray()) > 0;
    }

    private boolean hasActiveOrder(long gunId) {
        return repository.count("SELECT COUNT(*) FROM charging_order WHERE gun_id=? AND status='CHARGING'",
                gunId) > 0;
    }

    private void transition(String table, Map<String, Object> device, String next,
                            String source, String event, String reason, AssetActor actor, Instant at) {
        String previous = String.valueOf(device.get("status"));
        if (previous.equals(next)) return;
        long id = number(device, "id");
        String history = table.equals("charging_pile") ? "pile_status_history" : "gun_status_history";
        String deviceColumn = table.equals("charging_pile") ? "pile_id" : "gun_id";
        Map<String, Object> existing = repository.one(
                "SELECT * FROM " + history + " WHERE source_module=? AND source_event_id=? AND "
                + deviceColumn + "=?", source, event, id);
        if (existing != null) {
            throw new AssetException(409, "IDEMPOTENCY_CONFLICT", "同一来源事件不能重复应用不同的状态变化");
        }
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("status", next);
        values.put("version", number(device, "version") + 1);
        values.put("updated_at", utc(at));
        repository.update(table, id, values);
        Map<String, Object> row = new LinkedHashMap<>();
        row.put(deviceColumn, id);
        row.put("old_status", previous);
        row.put("new_status", next);
        row.put("occurred_at", utc(at));
        row.put("source_module", source);
        row.put("source_event_id", event);
        row.put("reason", reason);
        row.put("actor_account_id", actor == null ? null : actor.accountId());
        repository.insert(history, row);
    }

    private void requireEvent(String source, String event) {
        if (source == null || !SOURCES.contains(source) || event == null || event.isBlank() || event.length() > 64) {
            throw new AssetException(400, "VALIDATION_ERROR", "事件来源或标识无效");
        }
    }

    private String fingerprint(String operation, long gunId, AssetActor actor) {
        return operation + "|" + gunId + "|" + (actor == null ? "" : actor.accountId());
    }

    private Map<String, Object> receipt(String source, String event, String fingerprint) {
        Map<String, Object> receipt = repository.one(
                "SELECT * FROM asset_event_receipt WHERE source_module=? AND source_event_id=?",
                source, event);
        if (receipt != null && !fingerprint.equals(receipt.get("request_fingerprint"))) {
            throw new AssetException(409, "IDEMPOTENCY_CONFLICT", "事件标识已用于不同对象或操作");
        }
        return receipt;
    }

    private void saveReceipt(String source, String event, String operation, String fingerprint,
                             long gunId, AssetActor actor, Object result) {
        saveReceipt(source, event, operation, fingerprint, gunId, null, actor, result);
    }

    private void saveReceipt(String source, String event, String operation, String fingerprint,
                             Long gunId, Long pileId, AssetActor actor, Object result) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("source_module", source);
        row.put("source_event_id", event);
        row.put("operation", operation);
        row.put("request_fingerprint", fingerprint);
        row.put("gun_id", gunId);
        row.put("pile_id", pileId);
        row.put("actor_account_id", actor == null ? null : actor.accountId());
        row.put("result_json", encode(result));
        try {
            repository.insert("asset_event_receipt", row);
        } catch (DuplicateKeyException collision) {
            // Any device writes performed by the losing request roll back with its outer transaction.
            throw new AssetException(409, "IDEMPOTENCY_CONFLICT", "事件标识已被并发请求使用，请核对后重试");
        }
    }

    private Map<String, Object> stableGun(Map<String, Object> gun) {
        Map<String, Object> result = new LinkedHashMap<>();
        gun.forEach((key, value) -> {
            if (value instanceof Timestamp timestamp) result.put(key, timestamp.toLocalDateTime().toInstant(ZoneOffset.UTC).toString());
            else if (value instanceof LocalDateTime time) result.put(key, time.toInstant(ZoneOffset.UTC).toString());
            else if (value instanceof BigDecimal decimal) result.put(key, decimal.stripTrailingZeros());
            else if (value instanceof Number number) result.put(key, number.longValue());
            else result.put(key, value);
        });
        return result;
    }

    private String encode(Object value) {
        try { return json.writeValueAsString(value); }
        catch (Exception failure) { throw new IllegalStateException("Cannot serialize asset event result", failure); }
    }

    private <T> T decode(Object value, Class<T> type) {
        try { return json.readValue(jsonText(value), type); }
        catch (Exception failure) { throw new IllegalStateException("Cannot read asset event result", failure); }
    }

    private <T> T decode(Object value, TypeReference<T> type) {
        try {
            T result = json.readerFor(type)
                    .with(com.fasterxml.jackson.databind.DeserializationFeature.USE_BIG_DECIMAL_FOR_FLOATS)
                    .with(com.fasterxml.jackson.databind.DeserializationFeature.USE_LONG_FOR_INTS)
                    .readValue(jsonText(value));
            return result;
        } catch (Exception failure) { throw new IllegalStateException("Cannot read asset JSON", failure); }
    }

    private String jsonText(Object value) {
        return value instanceof byte[] bytes
                ? new String(bytes, java.nio.charset.StandardCharsets.UTF_8) : String.valueOf(value);
    }

    private static boolean enabled(Map<String, Object> row) {
        Object value = row.get("enabled");
        return value instanceof Boolean flag ? flag : value instanceof Number n && n.intValue() == 1;
    }

    private static long number(Map<String, Object> row, String key) {
        return ((Number) row.get(key)).longValue();
    }

    private static BigDecimal decimal(Object value) {
        return value instanceof BigDecimal amount ? amount : new BigDecimal(value.toString());
    }

    private static Instant instant(Object value) {
        if (value == null) return null;
        if (value instanceof Timestamp timestamp) return timestamp.toLocalDateTime().toInstant(ZoneOffset.UTC);
        if (value instanceof LocalDateTime time) return time.toInstant(ZoneOffset.UTC);
        if (value instanceof Instant time) return time;
        return Instant.parse(value.toString());
    }

    private static LocalDateTime utc(Instant at) {
        return LocalDateTime.ofInstant(at, ZoneOffset.UTC);
    }

    private static Instant now() {
        return Instant.now().truncatedTo(ChronoUnit.MILLIS);
    }
}
