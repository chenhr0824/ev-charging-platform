package com.evcharging.assets;

import com.evcharging.assets.security.AssetActor;
import com.evcharging.assets.service.*;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.transaction.annotation.Transactional;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties = {
        "spring.datasource.url=${assets.test.url}",
        "spring.datasource.username=root",
        "spring.datasource.password="
})
@EnabledIfSystemProperty(named = "assets.mysql.tests", matches = "true")
@Transactional
class AssetCatalogMysqlTest {
    @Autowired AssetCatalogService catalog;
    @Autowired AssetRepository repository;

    private AssetActor admin() {
        return new AssetActor(41L, Set.of("ADMIN"),
                Set.of("assets:read", "assets:write", "assets:review"), true, Set.of());
    }

    private AssetActor scoped(long operatorId) {
        return new AssetActor(41L, Set.of("OPS"),
                Set.of("assets:read", "assets:write", "assets:review"), false, Set.of(operatorId));
    }

    @SuppressWarnings("unchecked")
    private List<Map<String, Object>> items(Map<String, Object> page) {
        return (List<Map<String, Object>>) page.get("items");
    }

    private Map<String, Object> stationBody(String code) {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("stationCode", code);
        body.put("operatorId", "1");
        body.put("stationName", "测试场站");
        body.put("address", "测试地址");
        body.put("longitude", "120.1234567");
        body.put("latitude", "30.1234567");
        body.put("parkingSpaces", 4);
        body.put("businessHours", "24h");
        body.put("parkingFeeStandard", "免费");
        return body;
    }

    private Map<String, Object> pileBody(long stationId) {
        return Map.of("pileCode", "TEST-PILE", "stationId", Long.toString(stationId),
                "model", "Test", "ratedPowerKw", "120.00", "gunCapacity", 2,
                "communicationProtocol", "OCPP", "warrantyExpiresOn", "2030-01-01");
    }

    @Test
    void paginationFiltersAndScopesUseUnifiedData() {
        var page = catalog.page("STATION", null, Map.of("pageSize", "3"), admin());
        assertEquals(20L, ((Number) page.get("total")).longValue());
        assertEquals(3, items(page).size());
        var scoped = catalog.page("STATION", null, Map.of(), scoped(1));
        assertEquals(1L, ((Number) scoped.get("total")).longValue());
        assertEquals(1L, ((Number) items(scoped).get(0).get("operator_id")).longValue());
        assertEquals(0, items(catalog.page("STATION", null, Map.of("page", "99"), admin())).size());
        assertEquals(0L, ((Number) catalog.page("STATION", null,
                Map.of("keyword", "' OR 1=1 --"), admin()).get("total")).longValue());
        assertThrows(AssetException.class, () -> catalog.detail("STATION", 2, scoped(1)));
    }

    @Test
    void publicReaderCannotSeeClosedOrDisabledOperatorStations() {
        AssetActor owner = new AssetActor(1L, Set.of("OWNER"), Set.of("assets:read"), false, Set.of());
        repository.update("operator", 1, Map.of("enabled", 0));
        var rows = items(catalog.page("STATION", null, Map.of(), owner));
        assertTrue(rows.stream().noneMatch(row -> ((Number) row.get("operator_id")).longValue() == 1));
        assertTrue(rows.stream().allMatch(row -> "OPERATING".equals(row.get("status"))));
        assertThrows(AssetException.class, () -> catalog.detail("STATION", 1, owner));
    }

    @Test
    void createsDisabledOperatorAndPreparingStation() {
        Map<String, Object> operator = catalog.create("OPERATOR",
                Map.of("operatorCode", "test-op", "operatorName", "测试运营商"), admin());
        assertEquals("TEST-OP", operator.get("operator_code"));
        assertEquals(0, ((Number) operator.get("enabled")).intValue());
        Map<String, Object> station = catalog.create("STATION", stationBody("test-st"), admin());
        assertEquals("TEST-ST", station.get("station_code"));
        assertEquals("PREPARING", station.get("status"));
        assertFalse(station.containsKey("contact_phone_cipher"));
        assertThrows(AssetException.class, () -> catalog.create("OPERATOR",
                Map.of("operatorCode", "DENIED", "operatorName", "Denied"), scoped(1)));
    }

    @Test
    void locksParentAndValidatesGunPowerAndCapacity() {
        long stationId = ((Number) catalog.create("STATION", stationBody("TEST-ST-POWER"), admin()).get("id")).longValue();
        var pile = catalog.create("PILE", pileBody(stationId), admin());
        long pileId = ((Number) pile.get("id")).longValue();
        assertEquals("OFFLINE", pile.get("status"));
        assertEquals(1, repository.count("SELECT COUNT(*) FROM pile_status_history "
                + "WHERE pile_id=? AND old_status IS NULL AND new_status='OFFLINE' AND source_module='ASSETS'", pileId));
        Map<String, Object> body = new LinkedHashMap<>(Map.of(
                "gunCode", "TEST-GUN-1", "pileId", Long.toString(pileId), "gunNo", 1,
                "gunType", "DC_FAST", "interfaceStandard", "GB/T", "maxPowerKw", "60.00"));
        var gun = catalog.create("GUN", body, admin());
        assertEquals("OFFLINE", gun.get("status"));
        assertEquals(false, gun.get("available"));
        assertEquals(1, repository.count("SELECT COUNT(*) FROM gun_status_history "
                + "WHERE gun_id=? AND old_status IS NULL AND new_status='OFFLINE' AND source_module='ASSETS'", gun.get("id")));
        body.put("gunCode", "TEST-DUPLICATE-SLOT");
        assertThrows(AssetException.class, () -> catalog.create("GUN", body, admin()));
        body.put("gunNo", 2);
        body.put("gunCode", "TEST-GUN-2");
        body.put("maxPowerKw", "120.01");
        assertThrows(AssetException.class, () -> catalog.create("GUN", body, admin()));
        body.put("maxPowerKw", "120.00");
        assertDoesNotThrow(() -> catalog.create("GUN", body, admin()));
        body.put("gunNo", 3);
        body.put("gunCode", "TEST-GUN-3");
        assertThrows(AssetException.class, () -> catalog.create("GUN", body, admin()));
    }

    @Test
    void rejectsInvalidFieldsTypesPrecisionAndDates() {
        var body = stationBody("TEST-ST-INVALID");
        body.put("longitude", "120.12345678");
        assertThrows(AssetException.class, () -> catalog.create("STATION", body, admin()));
        body.put("longitude", "181");
        assertThrows(AssetException.class, () -> catalog.create("STATION", body, admin()));
        body.put("longitude", 120);
        assertThrows(AssetException.class, () -> catalog.create("STATION", body, admin()));
        assertThrows(AssetException.class, () -> catalog.page("STATION", null, Map.of("sort", "DROP"), admin()));
        assertThrows(AssetException.class, () -> catalog.page("STATION", null, Map.of("pageSize", "101"), admin()));
        var pile = new LinkedHashMap<>(pileBody(1));
        pile.put("commissionedOn", "2031-01-01");
        assertThrows(AssetException.class, () -> catalog.create("PILE", pile, admin()));
    }

    @Test
    void summaryHasScopedCountsAndGunFilterUsesComputedAvailability() {
        var summary = catalog.summary(Map.of("operatorId", "1"), admin());
        assertEquals(1L, ((Number) summary.get("station_count")).longValue());
        assertEquals(1L, ((Number) summary.get("gun_count")).longValue());
        var all = catalog.page("GUN", 1L, Map.of(), admin());
        var unavailable = catalog.page("GUN", 1L, Map.of("available", "false"), admin());
        var available = catalog.page("GUN", 1L, Map.of("available", "true"), admin());
        assertEquals(((Number) all.get("total")).longValue(),
                ((Number) available.get("total")).longValue() + ((Number) unavailable.get("total")).longValue());
    }


    @Test
    void retiredGunKeepsItsOriginalSlotWithinConfigurationCapacity() {
        long stationId = ((Number) catalog.create("STATION", stationBody("TEST-ST-REPLACE"), admin()).get("id")).longValue();
        long pileId = ((Number) catalog.create("PILE", pileBody(stationId), admin()).get("id")).longValue();
        var body = new LinkedHashMap<String, Object>(Map.of(
                "gunCode", "TEST-RETIRED-1", "pileId", Long.toString(pileId), "gunNo", 1,
                "gunType", "DC_FAST", "interfaceStandard", "GB/T", "maxPowerKw", "120.00"));
        long retiredId = ((Number) catalog.create("GUN", body, admin()).get("id")).longValue();
        repository.update("charging_gun", retiredId, Map.of("retired_at", java.time.LocalDateTime.now()));
        body.put("gunCode", "TEST-REPLACEMENT-1");
        assertThrows(AssetException.class, () -> catalog.create("GUN", body, admin()));
        body.put("gunNo", 3);
        assertThrows(AssetException.class, () -> catalog.create("GUN", body, admin()));
        body.put("gunNo", 2);
        assertDoesNotThrow(() -> catalog.create("GUN", body, admin()));
    }

    @Test
    void patchUsesReviewPermissionAndPreservesOmittedFields() {
        Map<String, Object> before = repository.get("operator", 1, false);
        Map<String, Object> updated = catalog.updateOperator(1, Map.of("remark", "核对完成"), admin());
        assertEquals(before.get("operator_name"), updated.get("operator_name"));
        assertEquals("核对完成", updated.get("remark"));
        assertThrows(AssetException.class, () -> catalog.updateOperator(1, Map.of("operatorCode", "ILLEGAL"), admin()));
        assertThrows(AssetException.class, () -> catalog.updateOperator(1, Map.of("enabled", "false"), admin()));
    }
}
