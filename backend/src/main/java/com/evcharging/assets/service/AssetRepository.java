package com.evcharging.assets.service;

import java.util.*;
import java.sql.Statement;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.stereotype.Repository;

@Repository
public class AssetRepository {
    private static final Set<String> TABLES = Set.of("operator", "station", "charging_pile",
            "charging_gun", "pile_status_history", "gun_status_history", "pile_acceptance",
            "asset_change_request", "asset_event_receipt");
    private final JdbcTemplate jdbc;

    public AssetRepository(JdbcTemplate jdbc) { this.jdbc = jdbc; }

    private String identifier(String value) {
        if (!value.matches("[a-z][a-z0-9_]*")) throw new IllegalArgumentException("Invalid SQL identifier");
        return "`" + value + "`";
    }
    private String table(String name) {
        if (!TABLES.contains(name)) throw new IllegalArgumentException("Unsupported asset table");
        return identifier(name);
    }
    private Map<String,Object> normalize(Map<String,Object> row) {
        Map<String,Object> result = new LinkedHashMap<>();
        row.forEach((key,value) -> result.put(key.toLowerCase(Locale.ROOT), value));
        return result;
    }
    public List<Map<String,Object>> query(String sql, Object... args) {
        return jdbc.queryForList(sql, args).stream().map(this::normalize).toList();
    }
    public Map<String,Object> one(String sql, Object... args) {
        List<Map<String,Object>> rows = query(sql, args);
        return rows.isEmpty() ? null : rows.get(0);
    }
    public long count(String sql, Object... args) {
        Long result = jdbc.queryForObject(sql, Long.class, args);
        return result == null ? 0 : result;
    }
    public Map<String,Object> get(String name, long id, boolean lock) {
        Map<String,Object> row = one("SELECT * FROM " + table(name)
                + " WHERE id = ?" + (lock ? " FOR UPDATE" : ""), id);
        if (row == null) throw new AssetException(404, "RESOURCE_NOT_FOUND", "资源不存在");
        return row;
    }
    public Map<String, Object> current(String name, long id) {
        Map<String, Object> row = one("SELECT * FROM " + table(name) + " WHERE id = ? FOR SHARE", id);
        if (row == null) throw new AssetException(404, "RESOURCE_NOT_FOUND", "资源不存在");
        return row;
    }

    public void saveAppliedChangeSnapshot(long requestId, String afterData) {
        jdbc.update("INSERT INTO asset_change_applied_snapshot(request_id, after_data) VALUES (?, ?)",
                requestId, afterData);
    }

    public long insert(String name, Map<String,Object> values) {
        List<String> columns = new ArrayList<>(values.keySet());
        String sql = "INSERT INTO " + table(name) + " ("
                + String.join(",", columns.stream().map(this::identifier).toList())
                + ") VALUES (" + String.join(",", Collections.nCopies(columns.size(), "?")) + ")";
        var keys = new GeneratedKeyHolder();
        jdbc.update(connection -> {
            var statement = connection.prepareStatement(sql, Statement.RETURN_GENERATED_KEYS);
            for (int i = 0; i < columns.size(); i++) statement.setObject(i + 1, values.get(columns.get(i)));
            return statement;
        }, keys);
        Number key = keys.getKey();
        if (key == null) throw new IllegalStateException("Database did not return generated key");
        return key.longValue();
    }
    public void update(String name, long id, Map<String,Object> values) {
        if (values.isEmpty()) return;
        List<Object> args = new ArrayList<>(values.values());
        args.add(id);
        String assignments = String.join(",", values.keySet().stream().map(key -> identifier(key) + " = ?").toList());
        jdbc.update("UPDATE " + table(name) + " SET " + assignments + " WHERE id = ?", args.toArray());
    }
}
