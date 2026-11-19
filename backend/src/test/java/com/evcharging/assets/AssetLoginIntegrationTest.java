package com.evcharging.assets;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.mock.web.MockHttpSession;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.transaction.annotation.Transactional;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=${assets.test.url}",
        "spring.datasource.username=root","spring.datasource.password="})
@AutoConfigureMockMvc
@ActiveProfiles("demo")
@EnabledIfSystemProperty(named="assets.mysql.tests",matches="true")
@Transactional
class AssetLoginIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;

    MockHttpSession login(String username) throws Exception {
        var csrf=mvc.perform(get("/api/auth/csrf")).andExpect(status().isOk()).andReturn();
        var session=(MockHttpSession)csrf.getRequest().getSession(false);
        String token=json.readTree(csrf.getResponse().getContentAsString()).at("/data/token").asText();
        var login=mvc.perform(post("/api/auth/login").session(session).header("X-CSRF-TOKEN",token)
                .contentType("application/json").content(json.writeValueAsString(
                        java.util.Map.of("username",username,"password","Demo123!"))))
                .andExpect(status().isOk()).andReturn();
        return (MockHttpSession)login.getRequest().getSession(false);
    }

    @Test void realOwnerLoginCanQueryAAndCannotSeeAudits() throws Exception {
        var session=login("demo_owner_01");
        mvc.perform(get("/api/stations").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.items").isArray());
        mvc.perform(get("/api/piles/1/acceptances").session(session)).andExpect(status().isForbidden());
    }
    @Test void realOpsLoginIsLimitedToConfiguredOperator() throws Exception {
        var session=login("demo_staff_03");
        mvc.perform(get("/api/stations").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(1));
        mvc.perform(get("/api/stations/2").session(session)).andExpect(status().isNotFound());
    }
    @Test void realAdminCanCreateAssetWithRenewedCsrf() throws Exception {
        var session=login("demo_staff_04");
        var csrf=mvc.perform(get("/api/auth/csrf").session(session)).andExpect(status().isOk()).andReturn();
        String token=json.readTree(csrf.getResponse().getContentAsString()).at("/data/token").asText();
        mvc.perform(post("/api/operators").session(session).header("X-CSRF-TOKEN",token)
                .contentType("application/json")
                .content("{\"operatorCode\":\"LOGIN-INTEGRATION\",\"operatorName\":\"Login integration\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.enabled").value(false));
    }
    @Test void realAdminLoginCanReadAllOperators() throws Exception {
        var session=login("demo_staff_04");
        mvc.perform(get("/api/stations").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(20));
        mvc.perform(get("/api/assets/summary").session(session)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.stationCount").value(20));
    }
}
