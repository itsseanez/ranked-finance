package com.rankedfinance.sync;

import static com.rankedfinance.TestOwner.asOwner;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.user.UserRepository;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/** No Plaid bean in this context (PLAID_CLIENT_ID unset): the same context as the webhook's. */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ConnectionUnconfiguredTest {

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired JdbcClient jdbc;

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    @Test
    void unconfiguredPlaidIs404() throws Exception {
        UUID id = TestOwner.create(users);
        RequestPostProcessor owner = asOwner(id, TestOwner.EMAIL);

        mvc.perform(get("/api/v1/connections").with(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.plaidConfigured").value(false))
                .andExpect(jsonPath("$.itemLimit").doesNotExist());
        mvc.perform(post("/api/v1/connections/link-token").with(owner).with(csrf()))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("provider_not_configured"));
        mvc.perform(
                        post("/api/v1/connections")
                                .with(owner)
                                .with(csrf())
                                .contentType("application/json")
                                .content("{\"publicToken\":\"p\",\"institutionId\":\"ins_1\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("provider_not_configured"));
    }
}
