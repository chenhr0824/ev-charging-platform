package com.evcharging;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.web.servlet.MockMvc;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest(properties = {
        "spring.datasource.url=jdbc:h2:mem:bootstrap;MODE=MySQL",
        "spring.datasource.username=sa",
        "spring.datasource.password=",
        // 生产配置用 MySQL 的 SET time_zone = '+00:00'；H2 需用其自身语法。
        "spring.datasource.hikari.connection-init-sql=SET TIME ZONE 'UTC'"
})
@AutoConfigureMockMvc
class BootstrapIntegrationTest {
    @Autowired
    private MockMvc mvc;

    @Test
    void healthChecksDatabaseThroughMyBatis() throws Exception {
        mvc.perform(get("/api/health")).andExpect(status().isOk())
                .andExpect(jsonPath("$.code").value("OK"))
                .andExpect(jsonPath("$.data.database").value("UP"));
    }

    @Test
    void businessApiRequiresLogin() throws Exception {
        mvc.perform(get("/api/orders")).andExpect(status().isUnauthorized());
    }
}
