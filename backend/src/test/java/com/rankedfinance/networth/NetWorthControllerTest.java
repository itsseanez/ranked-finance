package com.rankedfinance.networth;

import static com.rankedfinance.TestOwner.asOwner;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.user.UserRepository;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

// A full-context test like the other controller tests: the sign-in and CurrentUser plumbing is
// what makes the 401 and the owner's id real.
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class NetWorthControllerTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired UserRepository users;

    UUID ownerId;

    @BeforeEach
    void setUp() {
        ownerId = TestOwner.create(users);
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    @Test
    void signedOutRequestsGet401() throws Exception {
        mvc.perform(get("/api/v1/net-worth")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/v1/net-worth/history").param("range", "30d"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void anUnknownRangeIsAValidationError() throws Exception {
        mvc.perform(
                        get("/api/v1/net-worth/history")
                                .param("range", "week")
                                .with(asOwner(ownerId, TestOwner.EMAIL)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"));
    }

    @Test
    void anEmptyInstallHasFourEmptyGroups() throws Exception {
        mvc.perform(get("/api/v1/net-worth").with(asOwner(ownerId, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.total").value("0.00"))
                .andExpect(jsonPath("$.groups.length()").value(5));
    }

    @Test
    void unknownGroupIsValidationFailed() throws Exception {
        mvc.perform(
                        get("/api/v1/net-worth/history")
                                .param("range", "30d")
                                .param("group", "liabilities")
                                .with(asOwner(ownerId, TestOwner.EMAIL)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("group"));
    }
}
