package com.evcharging.assets;

import com.evcharging.assets.security.AssetActor;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.*;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextImpl;
import org.springframework.security.web.csrf.DefaultCsrfToken;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.transaction.annotation.Transactional;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;

@SpringBootTest(properties = {
        "spring.datasource.url=${assets.test.url}",
        "spring.datasource.username=root", "spring.datasource.password=${EV_ASSET_TEST_PASSWORD:}",
        "assets.phone-key=AAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAAA="})
@org.springframework.context.annotation.Import(StationIntegrationTest.TestIdentity.class)
@AutoConfigureMockMvc
@EnabledIfSystemProperty(named="assets.mysql.tests", matches="true")
@Transactional
class StationIntegrationTest {
    @org.springframework.boot.test.context.TestConfiguration
    static class TestIdentity {
        @org.springframework.context.annotation.Bean
        @org.springframework.context.annotation.Primary
        com.evcharging.membership.service.facade.IdentityFacade testIdentityFacade() {
            return new com.evcharging.membership.service.facade.IdentityFacade() {
                public com.evcharging.membership.dto.CurrentActor currentActor() {
                    var authentication = org.springframework.security.core.context.SecurityContextHolder.getContext().getAuthentication();
                    if (authentication == null || !(authentication.getPrincipal() instanceof AssetActor actor)) {
                        throw new org.springframework.security.authentication.InsufficientAuthenticationException("Login required");
                    }
                    return new com.evcharging.membership.dto.CurrentActor(actor.accountId(),null,null,
                            new ArrayList<>(actor.roles()),new ArrayList<>(actor.permissions()),actor.allOperators(),
                            new ArrayList<>(actor.operatorIds()));
                }
                public void requirePermission(com.evcharging.membership.dto.CurrentActor actor, String permission, Long operatorId) {
                    if (!actor.permissions().contains(permission)) throw new org.springframework.security.access.AccessDeniedException("Denied");
                }
            };
        }
    }
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;

    MockHttpSession actor(long id, Set<String> roles, Set<String> permissions, boolean all, Set<Long> scope) {
        var principal = new AssetActor(id, roles, permissions, all, scope);
        var auth = new UsernamePasswordAuthenticationToken(principal, null,
                permissions.stream().map(SimpleGrantedAuthority::new).toList());
        var session = new MockHttpSession();
        session.setAttribute("SPRING_SECURITY_CONTEXT", new SecurityContextImpl(auth));
        session.setAttribute("org.springframework.security.web.csrf.HttpSessionCsrfTokenRepository.CSRF_TOKEN",
                new DefaultCsrfToken("X-CSRF-TOKEN", "_csrf", "test-token"));
        return session;
    }
    MockHttpSession admin(long id) {
        return actor(id, Set.of("ADMIN"), Set.of("assets:read","assets:write","assets:review"), true, Set.of());
    }
    // Spring Security masks CSRF tokens with XOR before exposing them to the client.
    String csrfHeader() {
        byte[] raw = "test-token".getBytes(java.nio.charset.StandardCharsets.UTF_8);
        byte[] mask = new byte[raw.length];
        new java.security.SecureRandom().nextBytes(mask);
        byte[] combined = new byte[raw.length * 2];
        for (int i = 0; i < raw.length; i++) {
            combined[i] = mask[i];
            combined[i + raw.length] = (byte) (mask[i] ^ raw[i]);
        }
        return Base64.getUrlEncoder().encodeToString(combined);
    }
    JsonNode call(MockHttpServletRequestBuilder request, MockHttpSession session, int expected) throws Exception {
        var response = mvc.perform(request.session(session).header("X-CSRF-TOKEN", csrfHeader()))
                .andReturn().getResponse();
        assertEquals(expected, response.getStatus(), response.getContentAsString());
        return json.readTree(response.getContentAsString()).get("data");
    }
    MockHttpServletRequestBuilder body(MockHttpServletRequestBuilder request, Map<String,Object> payload) throws Exception {
        return request.contentType("application/json").content(json.writeValueAsBytes(payload));
    }

    @Test void stationPaginationFiltersAndSerialization() throws Exception {
        var session=admin(41);
        var result=call(get("/api/stations").param("pageSize","3"),session,200);
        assertEquals(20,result.get("total").asInt());
        assertEquals(3,result.get("items").size());
        assertTrue(result.at("/items/0/id").isTextual());
        assertTrue(result.at("/items/0/longitude").isTextual());
        assertTrue(result.at("/items/0/createdAt").asText().endsWith("Z"));
        assertFalse(result.get("items").get(0).has("contactPhoneCipher"));
        assertEquals(1,call(get("/api/stations").param("operatorId","1"),session,200).get("total").asInt());
        assertEquals(0,call(get("/api/stations").param("keyword","%_nonexistent"),session,200).get("total").asInt());
        assertEquals(0,call(get("/api/stations").param("page","999"),session,200).get("items").size());
        for (String query:List.of("page=0","pageSize=101","page=bad","operatorId=-1","status=BAD","sort=id")) {
            call(get("/api/stations?"+query),session,400);
        }
    }

    @Test void assetPagesSupportDirectEntryWhileTheApiRequiresLogin() throws Exception {
        for (String path : List.of("/assets", "/assets/change-requests", "/assets/operators",
                "/assets/stations", "/assets/piles", "/assets/guns", "/assets/status", "/assets/history",
                "/assets/acceptances", "/assets/requests", "/assets/reviews", "/stations/map")) {
            var response = mvc.perform(get(path)).andReturn().getResponse();
            assertEquals(200, response.getStatus(), path);
            assertEquals("/index.html", response.getForwardedUrl(), path);
        }
        assertEquals(401, mvc.perform(get("/api/asset-change-requests")).andReturn().getResponse().getStatus());
    }

    @Test void authorizationAndPublicVisibility() throws Exception {
        assertEquals(401,mvc.perform(get("/api/stations")).andReturn().getResponse().getStatus());
        call(get("/api/stations"),actor(41,Set.of("OPS"),Set.of(),true,Set.of()),403);
        var scoped=actor(41,Set.of("OPS"),Set.of("assets:read"),false,Set.of(1L));
        assertEquals(1,call(get("/api/stations"),scoped,200).get("total").asInt());
        call(get("/api/stations/2"),scoped,404);
        assertEquals(0,call(get("/api/stations"),
                actor(41,Set.of("OPS"),Set.of("assets:read"),false,Set.of()),200).get("total").asInt());
        jdbc.update("UPDATE station SET status='SUSPENDED' WHERE id=1");
        var owner=actor(1,Set.of("OWNER"),Set.of("assets:read"),false,Set.of());
        call(get("/api/stations/1"),owner,404);
    }

    @Test void catalogDetailsSummaryAndHistory() throws Exception {
        var session=admin(41);
        call(get("/api/operators").param("enabled","true"),session,200);
        call(get("/api/operators/1"),session,200);
        call(get("/api/stations/1"),session,200);
        call(get("/api/piles/1"),session,200);
        var gun=call(get("/api/guns/1"),session,200);
        assertTrue(gun.get("available").isBoolean());
        call(get("/api/stations/1/piles"),session,200);
        call(get("/api/stations/1/guns").param("available","false"),session,200);
        call(get("/api/piles/1/status-history"),session,200);
        call(get("/api/guns/1/status-history"),session,200);
        call(get("/api/piles/1/acceptances"),session,200);
        var summary=call(get("/api/assets/summary").param("operatorId","1"),session,200);
        assertEquals(1,summary.get("stationCount").asInt());
        assertEquals(1,summary.get("pileCount").asInt());
        assertEquals(1,summary.get("gunCount").asInt());
    }

    @Test void createAssetsAndProtectPhone() throws Exception {
        var session=admin(41);
        String suffix=UUID.randomUUID().toString().substring(0,8);
        var operatorBody=Map.<String,Object>of("operatorCode","OP"+suffix,
                "operatorName","Test operator","contactPhone","13812345678");
        var operator=call(body(post("/api/operators"),operatorBody),session,201);
        call(body(post("/api/operators"),operatorBody),session,409);
        assertFalse(operator.get("enabled").asBoolean());
        assertNotEquals("13812345678",operator.get("contactPhoneMask").asText());
        long operatorId=operator.get("id").asLong();
        assertNotNull(jdbc.queryForObject("SELECT contact_phone_cipher FROM operator WHERE id=?",byte[].class,operatorId));
        var operatorDetail=call(get("/api/operators/"+operatorId),session,200);
        assertEquals(operator.get("contactPhoneMask"),operatorDetail.get("contactPhoneMask"));
        assertFalse(operatorDetail.has("contactPhoneCipher"));
        call(body(patch("/api/operators/"+operatorId),Map.of("enabled",true)),session,200);
        var station=call(body(post("/api/stations"),Map.of("stationCode","ST"+suffix,"operatorId",""+operatorId,
                "stationName","Test station","address","Test address","longitude","116.1234567",
                "latitude","39.1234567","parkingSpaces",2,"businessHours","24h","parkingFeeStandard","Free")),session,201);
        assertEquals("PREPARING",station.get("status").asText());
        var invalidParent=Map.<String,Object>of("pileCode","INVALID"+suffix,"stationId","9223372036854775807",
                "model","TEST","ratedPowerKw","60.00","gunCapacity",2,"communicationProtocol","OCPP",
                "warrantyExpiresOn","2030-01-01");
        call(body(post("/api/piles"),invalidParent),session,404);
        var pile=call(body(post("/api/piles"),Map.of("pileCode","P"+suffix,"stationId",station.get("id").asText(),
                "model","TEST","ratedPowerKw","60.00","gunCapacity",2,"communicationProtocol","OCPP",
                "warrantyExpiresOn","2030-01-01")),session,201);
        var payload=Map.<String,Object>of("gunCode","G"+suffix,"pileId",pile.get("id").asText(),"gunNo",1,
                "gunType","DC_FAST","interfaceStandard","GB/T","maxPowerKw","40.00");
        var gun=call(body(post("/api/guns"),payload),session,201);
        assertEquals("OFFLINE",gun.get("status").asText());
        var excess=new HashMap<>(payload);excess.put("gunCode","G2"+suffix);excess.put("gunNo",2);
        excess.put("maxPowerKw","60.01");
        call(body(post("/api/guns"),excess),session,409);
        var invalid=new HashMap<>(payload);invalid.put("actorAccountId","42");
        call(body(post("/api/guns"),invalid),session,400);
    }

    @Test void changeApprovalRejectSelfReviewAndStaleSnapshot() throws Exception {
        var author=admin(41);
        var request=call(body(post("/api/asset-change-requests"),Map.of("targetType","STATION","targetId","1",
                "changeType","MODIFY","requestedData",Map.of("stationName","Reviewed station"),"reason","Test change")),author,201);
        String id=request.get("id").asText();
        call(body(post("/api/asset-change-requests/"+id+"/review"),Map.of("decision","APPROVE")),author,403);
        var applied=call(body(post("/api/asset-change-requests/"+id+"/review"),Map.of("decision","APPROVE")),admin(42),200);
        var detail=call(get("/api/asset-change-requests/"+id),author,200);
        assertEquals("Reviewed station",detail.at("/afterData/station_name").asText());
        assertEquals(applied.get("afterData"),detail.get("afterData"));
        assertEquals("Reviewed station",jdbc.queryForObject("SELECT station_name FROM station WHERE id=1",String.class));
        var stale=call(body(post("/api/asset-change-requests"),Map.of("targetType","STATION","targetId","1",
                "changeType","MODIFY","requestedData",Map.of("stationName","Stale"),"reason","Test stale")),author,201);
        jdbc.update("UPDATE station SET station_name='Newer name' WHERE id=1");
        call(body(post("/api/asset-change-requests/"+stale.get("id").asText()+"/review"),
                Map.of("decision","APPROVE")),admin(42),409);
        var rejected=call(body(post("/api/asset-change-requests"),Map.of("targetType","STATION","targetId","1",
                "changeType","DISABLE","requestedData",Map.of(),"reason","Test reject")),author,201);
        call(body(post("/api/asset-change-requests/"+rejected.get("id").asText()+"/review"),
                Map.of("decision","REJECT","comment","Keep operating")),admin(42),200);
        call(get("/api/asset-change-requests").param("targetType","STATION").param("targetId","1"),author,200);
    }

    @Test void acceptanceAndParameterValidation() throws Exception {
        var session=admin(41);
        String at=java.time.Instant.now().minusMillis(5).toString();
        var request=Map.<String,Object>of("protocolTestResult","PASS","protocolTestedAt",at,
                "acceptanceResult","PASS","configSnapshot",Map.of("test",true),"acceptedAt",at,
                "nameplateCheckResult","PASS","interfaceCheckResult","PASS");
        var acceptance=call(body(post("/api/piles/1/acceptances"),request),session,201);
        assertEquals("41",acceptance.get("inspectorAccountId").asText());
        assertEquals("PASS",acceptance.at("/configSnapshot/interfaceCheckResult").asText());
        assertEquals("1",acceptance.at("/configSnapshot/guns/0/id").asText());
        var invalid=new HashMap<>(request);invalid.put("protocolTestResult","FAIL");
        call(body(post("/api/piles/1/acceptances"),invalid),session,400);
        call(get("/api/guns/1/status-history").param("from","bad"),session,400);
        call(body(post("/api/asset-change-requests"),Map.of("targetType","GUN","targetId","1",
                "changeType","MODIFY","requestedData",Map.of("status","IDLE"),"reason","Illegal field")),session,400);
    }
}
