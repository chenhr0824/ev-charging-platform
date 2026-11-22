package com.evcharging.assets.service.facade;

import com.evcharging.assets.dto.DeviceContext;
import com.evcharging.assets.dto.GunContext;
import com.evcharging.assets.security.AssetActor;
import com.evcharging.assets.mapper.AssetStateMapper;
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
            "gunType", "interfaceStandard", "maxPowerKw", "gunNo",
            "rated_power_kw", "gun_capacity", "communication_protocol",
            "gun_type", "interface_standard", "max_power_kw", "gun_no");
    private static final List<String> STATUS_ORDER = List.of("IDLE", "OCCUPIED", "OFFLINE", "FAULT");
    private final AssetRepository repository;
    private final AssetStateMapper stateMapper;
    private final ObjectMapper json;

    public AssetFacade(AssetRepository repository, AssetStateMapper stateMapper, ObjectMapper json) {
        this.repository = repository;
        this.stateMapper = stateMapper;
        this.json = json;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public GunContext claimGun(long gunId, String sourceEventId, AssetActor actor) {
        // Validate the event before looking up or locking device rows.
        requireEvent("BILLING", sourceEventId);
        if (actor == null || actor.accountId() == null || actor.accountId() <= 0) {
            throw new AssetException(401, "UNAUTHENTICATED", "占枪需要服务端登录身份");
        }
        LockedDevice device = lockGun(gunId);
        Map<String, Object> gun = device.gun(gunId);
        Event event = new Event("BILLING", sourceEventId, "CLAIM", "CLAIM",
                gunId, null, actor, null);
        Instant now = now();
        Communication communication = communication(device.pile(), now, stateMapper.offlineThresholdSeconds(true));
        if (communication == Communication.UNKNOWN) {
            throw new AssetException(409, "GUN_UNAVAILABLE", "离线规则配置不可用");
        }
        Map<String, Object> replay = receipt(event);
        if (replay != null) return decode(replay.get("result_json"), GunContext.class);

        List<Map<String, Object>> alarms = stateMapper.activeAlarms(device.pileId(), true);
        if (unavailableReason(device, gun, alarms, communication, true) != null) {
            throw new AssetException(409, "GUN_UNAVAILABLE", "该充电枪当前不可用");
        }
        transition("charging_gun", gun, "OCCUPIED", event, "CLAIM_GUN", now);
        updatePileStatus(device, alarms, communication, event, "CLAIM_GUN", now);
        GunContext result = new GunContext(gunId, device.pileId(), device.stationId(),
                number(device.station(), "operator_id"), decimal(gun.get("max_power_kw")));
        saveReceipt(event, result);
        return result;
    }

    /**
     * B 结束/取消订单前按共享锁序先锁桩枪；复用 lockGun 的归属校验与锁顺序。
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public GunContext lockGunForStop(long gunId) {
        LockedDevice device = lockGun(gunId);
        Map<String, Object> gun = device.gun(gunId);
        return new GunContext(gunId, device.pileId(), device.stationId(),
                number(device.station(), "operator_id"), decimal(gun.get("max_power_kw")));
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Map<String, Object> refreshAvailability(long gunId, String sourceModule,
                                                   String sourceEventId, AssetActor actor) {
        return refreshAvailability(gunId, sourceModule, sourceEventId, actor, null);
    }
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<String, Object> refreshAvailability(long gunId, String sourceModule,
                                                   String sourceEventId, AssetActor actor, Instant occurredAt) {
        requireEvent(sourceModule, sourceEventId);
        Instant now = now();
        Event event = new Event(sourceModule, sourceEventId, "REFRESH", "REFRESH",
                gunId, null, actor, eventTime(occurredAt, now));
        LockedDevice device = lockGun(gunId);
        Map<String, Object> replay = receipt(event);
        if (replay != null) return replayMap(replay);

        List<Map<String, Object>> alarms = stateMapper.activeAlarms(device.pileId(), true);
        Map<String, Object> gun = device.gun(gunId);
        Communication communication = communication(device.pile(), now, stateMapper.offlineThresholdSeconds(true));
        if (communication != Communication.UNKNOWN && !isLate(event)) {
            boolean pileWide = !"IDLE".equals(alarmStatus(alarms, null)) || communication == Communication.OFFLINE;
            List<Map<String, Object>> affected = pileWide ? device.guns() : List.of(gun);
            for (var row : affected) {
                String next = gunStatus(row, alarms, communication, "BILLING".equals(sourceModule));
                transition("charging_gun", row, next, event, "REFRESH_AVAILABILITY", now);
            }
            updatePileStatus(device, alarms, communication, event, "REFRESH_AVAILABILITY", now);
        }
        Map<String, Object> result = stableGun(gun);
        result.put("station_id", device.stationId());
        result.put("operator_id", number(device.station(), "operator_id"));
        String unavailable = unavailableReason(device, gun, alarms, communication, true);
        result.put("available", unavailable == null);
        result.put("unavailable_reason", unavailable);
        saveReceipt(event, result);
        return result;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Map<String, Object> refreshPile(long pileId, String sourceModule,
                                           String sourceEventId, AssetActor actor) {
        return refreshPile(pileId, sourceModule, sourceEventId, actor, null);
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public Map<String, Object> refreshPile(long pileId, String sourceModule,
                                           String sourceEventId, AssetActor actor, Instant occurredAt) {
        requireEvent(sourceModule, sourceEventId);
        Instant now = now();
        Event event = new Event(sourceModule, sourceEventId, "PILE_REFRESH", "PILE_REFRESH",
                null, pileId, actor, eventTime(occurredAt, now));
        return refreshLockedPile(lockDevice(pileId), event, now, false, stateMapper.offlineThresholdSeconds(true));
    }

    /**
     * C calls after locking the candidate pile and writing its offline alarm in the same transaction.
     * The heartbeat is rechecked against the scan time, including the initial monitoring grace period.
     */
    @Transactional(propagation = Propagation.MANDATORY)
    public Map<String, Object> coordinatePileTimeout(long pileId, Instant checkedAt, String sourceEventId) {
        requireEvent("MONITORING", sourceEventId);
        Instant now = now();
        if (checkedAt == null) throw new AssetException(400, "VALIDATION_ERROR", "扫描时间不能为空");
        Event event = new Event("MONITORING", sourceEventId, "PILE_REFRESH", "OFFLINE_SCAN",
                null, pileId, null, eventTime(checkedAt, now));
        return refreshLockedPile(lockDevice(pileId), event, now, true, stateMapper.offlineThresholdSeconds(true));
    }

    private Map<String, Object> refreshLockedPile(LockedDevice device, Event event, Instant now,
                                                   boolean timeoutOnly, Integer thresholdSeconds) {
        Map<String, Object> replay = receipt(event);
        if (replay != null) return replayMap(replay);
        Communication communication = communication(device.pile(), now, thresholdSeconds);
        if (communication != Communication.UNKNOWN && !isLate(event)
                && (!timeoutOnly || timedOut(device.pile(), event.occurredAt(), thresholdSeconds))) {
            List<Map<String, Object>> alarms = stateMapper.activeAlarms(device.pileId(), true);
            String reason = timeoutOnly ? "HEARTBEAT_TIMEOUT" : "REFRESH_PILE";
            for (Map<String, Object> gun : device.guns()) {
                String next = gunStatus(gun, alarms, communication, "BILLING".equals(event.source()));
                transition("charging_gun", gun, next, event, reason, now);
            }
            updatePileStatus(device, alarms, communication, event, reason, now);
        }
        Map<String, Object> result = stableGun(device.pile());
        saveReceipt(event, result);
        return result;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public DeviceContext lockDeviceContext(long pileId, Long gunId) {
        LockedDevice device = lockDevice(pileId);
        if (gunId != null) device.gun(gunId);
        return new DeviceContext(device.pileId(), device.stationId(),
                number(device.station(), "operator_id"),
                device.guns().stream().map(gun -> number(gun, "id")).toList());
    }

    private LockedDevice lockDevice(long pileId) {
        if (pileId <= 0) throw new AssetException(400, "VALIDATION_ERROR", "设备标识必须为正整数");
        long stationId = number(repository.get("charging_pile", pileId, false), "station_id");
        long operatorId = number(repository.get("station", stationId, false), "operator_id");
        Map<String, Object> operator = repository.current("operator", operatorId);
        Map<String, Object> station = repository.current("station", stationId);
        Map<String, Object> pile = repository.get("charging_pile", pileId, true);
        if (number(pile, "station_id") != stationId || number(station, "operator_id") != operatorId) {
            throw new AssetException(409, "VERSION_CONFLICT", "设施归属已变化，请重试");
        }
        return new LockedDevice(pile, station, operator, stateMapper.lockGuns(pileId));
    }

    private LockedDevice lockGun(long gunId) {
        if (gunId <= 0) throw new AssetException(400, "VALIDATION_ERROR", "设备标识必须为正整数");
        Map<String, Object> located = repository.get("charging_gun", gunId, false);
        LockedDevice device = lockDevice(number(located, "pile_id"));
        device.gun(gunId);
        return device;
    }

    @Transactional(propagation = Propagation.MANDATORY)
    public void recordHeartbeat(long pileId, Instant receivedAt) {
        Instant now = now();
        if (receivedAt == null) throw new AssetException(400, "VALIDATION_ERROR", "心跳时间不能为空");
        Instant received = eventTime(receivedAt, now);
        Map<String, Object> pile = repository.get("charging_pile", pileId, true);
        if (pile.get("retired_at") != null) {
            throw new AssetException(409, "DEVICE_RETIRED", "退役设备不能更新心跳");
        }
        Instant previous = instant(pile.get("last_heartbeat_at"));
        if (previous != null && !received.isAfter(previous)) return;
        Integer thresholdSeconds = stateMapper.offlineThresholdSeconds(true);
        boolean needRecovery = communication(received, now, thresholdSeconds) == Communication.ONLINE
                && (communication(previous, now, thresholdSeconds) != Communication.ONLINE
                    || "OFFLINE".equals(pile.get("status")));
        Map<String, Object> values = new LinkedHashMap<>();
        values.put("last_heartbeat_at", utc(received));
        if (pile.get("monitoring_started_at") == null) {
            values.put("monitoring_started_at", utc(received));
        }
        values.put("updated_at", utc(now));
        repository.update("charging_pile", pileId, values);
        if (needRecovery) {
            Event event = new Event("MONITORING", "a-heartbeat-" + received.toEpochMilli(),
                    "PILE_REFRESH", "HEARTBEAT", null, pileId, null, null);
            pile.putAll(values);
            refreshLockedPile(new LockedDevice(pile, Map.of(), Map.of(), stateMapper.lockGuns(pileId)),
                    event, now, false, thresholdSeconds);
        }
    }

    /** Returns the first non-startable reason in the shared contract's order. */
    @Transactional(readOnly = true)
    public String unavailableReason(long gunId) {
        Map<String, Object> gun = repository.get("charging_gun", gunId, false);
        long pileId = number(gun, "pile_id");
        Map<String, Object> pile = repository.get("charging_pile", pileId, false);
        Map<String, Object> station = repository.get("station", number(pile, "station_id"), false);
        Map<String, Object> operator = repository.get("operator", number(station, "operator_id"), false);
        List<Map<String, Object>> guns = repository.query("SELECT * FROM charging_gun WHERE pile_id=?", pileId);
        Communication communication = communication(pile, now(), stateMapper.offlineThresholdSeconds(false));
        return unavailableReason(new LockedDevice(pile, station, operator, guns), gun,
                stateMapper.activeAlarms(pileId, false), communication, false);
    }

    private String unavailableReason(LockedDevice device, Map<String, Object> gun,
                                     List<Map<String, Object>> alarms, Communication communication,
                                     boolean currentRead) {
        if (communication == Communication.UNKNOWN) return "OFFLINE_RULE_UNAVAILABLE";
        Map<String, Object> pile = device.pile();
        if (!enabled(device.operator())) return "OPERATOR_DISABLED";
        if (!"OPERATING".equals(device.station().get("status"))) return "STATION_NOT_OPERATING";
        if (!enabled(pile) || !enabled(gun)) return "DEVICE_DISABLED";
        if (pile.get("retired_at") != null || gun.get("retired_at") != null) return "DEVICE_RETIRED";
        if (!hasValidAcceptance(device.pileId(), currentRead)) return "ACCEPTANCE_REQUIRED";
        long gunId = number(gun, "id");
        String ownAlarm = alarmStatus(alarms, gunId);
        String pileAlarm = alarmStatus(alarms, null);
        if ("FAULT".equals(ownAlarm) || "FAULT".equals(pileAlarm)
                || "FAULT".equals(gun.get("status")) || unexplainedPileStatus(device, "FAULT")) {
            return "DEVICE_FAULT";
        }
        if (communication == Communication.OFFLINE || "OFFLINE".equals(ownAlarm) || "OFFLINE".equals(pileAlarm)
                || "OFFLINE".equals(gun.get("status")) || unexplainedPileStatus(device, "OFFLINE")) {
            return "DEVICE_OFFLINE";
        }
        if (stateMapper.activeOrder(gunId, currentRead) != null || "OCCUPIED".equals(gun.get("status"))) {
            return "GUN_OCCUPIED";
        }
        return null;
    }

    private boolean unexplainedPileStatus(LockedDevice device, String status) {
        return status.equals(device.pile().get("status")) && device.guns().stream()
                .noneMatch(gun -> status.equals(gun.get("status")));
    }

    private String gunStatus(Map<String, Object> gun, List<Map<String, Object>> alarms,
                             Communication communication, boolean billing) {
        long gunId = number(gun, "id");
        String fact = maxStatus(alarmStatus(alarms, null), alarmStatus(alarms, gunId));
        String previous = (String) gun.get("status");
        if (communication == Communication.OFFLINE) {
            fact = maxStatus(fact, "OFFLINE");
        }
        if (billing && ("FAULT".equals(previous) || "OFFLINE".equals(previous))) {
            fact = maxStatus(fact, previous);
        }
        if ("IDLE".equals(fact) && stateMapper.activeOrder(gunId, true) != null) return "OCCUPIED";
        return fact;
    }

    private void updatePileStatus(LockedDevice device, List<Map<String, Object>> alarms,
                                  Communication communication, Event event, String reason, Instant now) {
        var pile = device.pile();
        String next = alarmStatus(alarms, null);
        if (communication == Communication.OFFLINE) {
            next = maxStatus(next, "OFFLINE");
        }
        if ("BILLING".equals(event.source())) {
            if (unexplainedPileStatus(device, "FAULT")) next = maxStatus(next, "FAULT");
            if (unexplainedPileStatus(device, "OFFLINE")) next = maxStatus(next, "OFFLINE");
        }
        for (var gun : device.guns()) {
            next = maxStatus(next, (String) gun.get("status"));
        }
        transition("charging_pile", pile, next, event, reason, now);
    }

    private String alarmStatus(List<Map<String, Object>> alarms, Long gunId) {
        String result = "IDLE";
        for (var alarm : alarms) {
            Object target = alarm.get("gun_id");
            if (!java.util.Objects.equals(target == null ? null : ((Number) target).longValue(), gunId)) continue;
            if ("PILE_OFFLINE".equals(alarm.get("alarm_code"))) {
                result = "OFFLINE";
            } else {
                Object level = alarm.get("alarm_level");
                if ("MAJOR".equals(level) || "CRITICAL".equals(level)) return "FAULT";
            }
        }
        return result;
    }

    private static String maxStatus(String first, String second) {
        return STATUS_ORDER.indexOf(first) >= STATUS_ORDER.indexOf(second) ? first : second;
    }

    private record LockedDevice(Map<String, Object> pile, Map<String, Object> station,
                                Map<String, Object> operator, List<Map<String, Object>> guns) {
        long pileId() { return number(pile, "id"); }
        long stationId() { return number(station, "id"); }

        Map<String, Object> gun(long gunId) {
            return guns.stream().filter(row -> number(row, "id") == gunId).findFirst()
                    .orElseThrow(() -> new AssetException(409, "DEVICE_RELATION_MISMATCH",
                            "充电枪不属于指定充电桩或归属已变更，请重试"));
        }
    }

    private record Event(String source, String id, String operation, String kind,
                         Long gunId, Long pileId, AssetActor actor, Instant occurredAt) {
        long target() { return gunId == null ? pileId : gunId; }
        String targetColumn() { return gunId == null ? "pile_id" : "gun_id"; }
        String fingerprint() {
            Long accountId = actor == null ? null : actor.accountId();
            String legacy = operation + "|" + target() + "|" + (accountId == null ? "" : accountId);
            return operation.equals(kind) && occurredAt == null ? legacy : kind + "|" + legacy + "|" + occurredAt;
        }

        String historyId(boolean pile, long deviceId) {
            if (pile == (pileId != null) && target() == deviceId) return id;
            String key = targetColumn() + ":" + target() + ":" + id;
            return "derived-" + java.util.UUID.nameUUIDFromBytes(
                    key.getBytes(java.nio.charset.StandardCharsets.UTF_8));
        }
    }

    private Instant eventTime(Instant time, Instant now) {
        if (time == null) return null;
        if (time.isAfter(now.plusSeconds(1))) {
            throw new AssetException(400, "VALIDATION_ERROR", "事件时间晚于服务器时间");
        }
        return time.truncatedTo(ChronoUnit.MILLIS);
    }

    private boolean isLate(Event event) {
        if (event.occurredAt() == null) return false;
        Map<String, Object> row = repository.one("SELECT event_occurred_at FROM asset_event_receipt "
                + "WHERE source_module=? AND " + event.targetColumn() + "=? AND event_occurred_at>? LIMIT 1 FOR SHARE",
                event.source(), event.target(), utc(event.occurredAt()));
        return row != null;
    }

    private enum Communication {
        ONLINE, OFFLINE, UNKNOWN
    }

    private static Communication communication(Map<String, Object> pile, Instant at, Integer thresholdSeconds) {
        return communication(instant(pile.get("last_heartbeat_at")), at, thresholdSeconds);
    }

    private static Communication communication(Instant heartbeat, Instant at, Integer thresholdSeconds) {
        if (thresholdSeconds == null) return Communication.UNKNOWN;
        if (heartbeat == null || heartbeat.isAfter(at.plusSeconds(1))
                || heartbeat.isBefore(at.minusSeconds(thresholdSeconds))) {
            return Communication.OFFLINE;
        }
        return Communication.ONLINE;
    }

    private boolean timedOut(Map<String, Object> pile, Instant checkedAt, Integer thresholdSeconds) {
        Instant baseline = instant(pile.get("monitoring_started_at"));
        if (thresholdSeconds == null || baseline == null || pile.get("retired_at") != null) return false;
        Instant heartbeat = instant(pile.get("last_heartbeat_at"));
        if (heartbeat != null && heartbeat.isAfter(baseline)) baseline = heartbeat;
        return baseline.plusSeconds(thresholdSeconds).isBefore(checkedAt);
    }


    /**
     * A passing acceptance becomes stale after any later technical configuration
     * change, migration, retrofit or newly registered gun in that pile.
     */
    public boolean hasValidAcceptance(long pileId) {
        return hasValidAcceptance(pileId, false);
    }

    private boolean hasValidAcceptance(long pileId, boolean currentRead) {
        String lock = currentRead ? " FOR SHARE" : "";
        Map<String, Object> acceptance = repository.one(
                "SELECT * FROM pile_acceptance WHERE pile_id=? ORDER BY accepted_at DESC,id DESC LIMIT 1" + lock,
                pileId);
        if (acceptance == null || !"PASS".equals(acceptance.get("acceptance_result"))
                || !"PASS".equals(acceptance.get("protocol_test_result"))) return false;
        Instant acceptedAt = instant(acceptance.get("accepted_at"));
        if (acceptedAt == null || acceptedAt.isAfter(now())) return false;
        if (repository.one("SELECT id FROM charging_gun WHERE pile_id=? AND created_at>? LIMIT 1" + lock,
                pileId, utc(acceptedAt)) != null) return false;
        List<Map<String, Object>> changes = repository.query(
                "SELECT c.change_type,c.requested_data,c.gun_id FROM asset_change_request c "
                + "LEFT JOIN charging_gun g ON g.id=c.gun_id "
                + "WHERE c.status='APPLIED' AND c.applied_at>? AND (c.pile_id=? OR g.pile_id=? "
                + "OR JSON_UNQUOTE(JSON_EXTRACT(c.before_data,'$.pile_id'))=CAST(? AS CHAR))" + lock,
                utc(acceptedAt), pileId, pileId, pileId);
        for (Map<String, Object> change : changes) {
            String kind = String.valueOf(change.get("change_type"));
            if (kind.equals("RETROFIT") || kind.equals("MIGRATE")
                    || (kind.equals("RETIRE") && change.get("gun_id") != null)) return false;
            if (kind.equals("MODIFY")) {
                Map<String, Object> fields = decode(change.get("requested_data"), new TypeReference<>() {});
                if (fields.keySet().stream().anyMatch(CONFIG_FIELDS::contains)) return false;
            }
        }
        return true;
    }

    private void transition(String table, Map<String, Object> device, String next,
                            Event event, String reason, Instant at) {
        String previous = String.valueOf(device.get("status"));
        if (previous.equals(next)) return;
        long id = number(device, "id");
        boolean pile = table.equals("charging_pile");
        String history = pile ? "pile_status_history" : "gun_status_history";
        String deviceColumn = pile ? "pile_id" : "gun_id";
        String historyEvent = event.historyId(pile, id);
        Map<String, Object> existing = repository.one(
                "SELECT * FROM " + history + " WHERE source_module=? AND source_event_id=? AND "
                + deviceColumn + "=? FOR SHARE", event.source(), historyEvent, id);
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
        row.put("source_module", event.source());
        row.put("source_event_id", historyEvent);
        row.put("reason", reason);
        row.put("actor_account_id", event.actor() == null ? null : event.actor().accountId());
        repository.insert(history, row);
        device.putAll(values);
    }

    private void requireEvent(String source, String event) {
        if (source == null || !SOURCES.contains(source) || event == null || event.isBlank()
                || event.codePointCount(0, event.length()) > 64) {
            throw new AssetException(400, "VALIDATION_ERROR", "事件来源或标识无效");
        }
    }

    private Map<String, Object> receipt(Event event) {
        Map<String, Object> receipt = repository.one(
                "SELECT * FROM asset_event_receipt WHERE source_module=? AND source_event_id=? AND "
                        + event.targetColumn() + "=? FOR SHARE", event.source(), event.id(), event.target());
        if (receipt != null && !event.fingerprint().equals(receipt.get("request_fingerprint"))) {
            throw new AssetException(409, "IDEMPOTENCY_CONFLICT", "事件标识已用于不同操作或参数");
        }
        return receipt;
    }

    private void saveReceipt(Event event, Object result) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("source_module", event.source());
        row.put("source_event_id", event.id());
        row.put("operation", event.operation());
        row.put("request_fingerprint", event.fingerprint());
        row.put("gun_id", event.gunId());
        row.put("pile_id", event.pileId());
        row.put("actor_account_id", event.actor() == null ? null : event.actor().accountId());
        row.put("event_occurred_at", event.occurredAt() == null ? null : utc(event.occurredAt()));
        row.put("result_json", encode(result));
        try {
            repository.insert("asset_event_receipt", row);
        } catch (DuplicateKeyException collision) {
            throw new AssetException(409, "IDEMPOTENCY_CONFLICT", "事件标识已被并发请求使用，请核对后重试");
        }
    }

    private Map<String, Object> replayMap(Map<String, Object> receipt) {
        Map<String, Object> result = decode(receipt.get("result_json"), new TypeReference<>() {});
        for (String key : List.of("id", "pile_id", "station_id", "operator_id", "gun_no",
                "gun_capacity", "version", "enabled")) {
            if (result.get(key) instanceof String value) result.put(key, Long.parseLong(value));
        }
        return result;
    }

    private Map<String, Object> stableGun(Map<String, Object> gun) {
        Map<String, Object> result = new LinkedHashMap<>();
        gun.forEach((key, value) -> {
            if (value instanceof Timestamp timestamp) result.put(key, timestamp.toLocalDateTime().toInstant(ZoneOffset.UTC).toString());
            else if (value instanceof LocalDateTime time) result.put(key, time.toInstant(ZoneOffset.UTC).toString());
            else if (value instanceof java.sql.Date date) result.put(key, date.toLocalDate().toString());
            else if (value instanceof java.time.LocalDate date) result.put(key, date.toString());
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
