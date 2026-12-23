package com.rankedfinance.networth;

import static com.rankedfinance.TestOwner.asAdmin;
import static org.hamcrest.Matchers.contains;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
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
        ownerId = TestOwner.create(jdbc);
        TestHousehold.enter(TestOwner.householdOf(jdbc, ownerId));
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
        mvc.perform(get("/api/v1/net-worth/sparklines")).andExpect(status().isUnauthorized());
    }

    @Test
    void anUnknownRangeIsAValidationError() throws Exception {
        mvc.perform(
                        get("/api/v1/net-worth/history")
                                .param("range", "week")
                                .with(asAdmin(ownerId, TestOwner.EMAIL)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"));
    }

    @Test
    void anEmptyInstallHasFiveEmptyGroups() throws Exception {
        mvc.perform(get("/api/v1/net-worth").with(asAdmin(ownerId, TestOwner.EMAIL)))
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
                                .with(asAdmin(ownerId, TestOwner.EMAIL)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("group"));
    }

    @Autowired AccountRepository accounts;

    @Test
    void sparklinesReturnsTheShape() throws Exception {
        LocalDate today = LocalDate.now(TestOwner.timeZone(jdbc, ownerId));
        UUID checking =
                accounts.insertManual(
                        TestOwner.householdOf(jdbc, ownerId),
                        ownerId,
                        new NewManualAccount(
                                "Checking",
                                null,
                                null,
                                AccountKind.CASH,
                                "USD",
                                null,
                                null,
                                UpdateReminder.NEVER));
        accounts.upsertSnapshot(
                TestOwner.householdOf(jdbc, ownerId),
                checking,
                today.minusDays(30),
                new BigDecimal("1000.00"));
        accounts.upsertSnapshot(
                TestOwner.householdOf(jdbc, ownerId), checking, today, new BigDecimal("760.00"));
        UUID card =
                accounts.insertManual(
                        TestOwner.householdOf(jdbc, ownerId),
                        ownerId,
                        new NewManualAccount(
                                "Card",
                                null,
                                null,
                                AccountKind.DEBT,
                                "USD",
                                new BigDecimal("20"),
                                null,
                                UpdateReminder.NEVER));
        jdbc.sql("update accounts set debt_type = 'card' where id = :id")
                .param("id", card)
                .update();
        accounts.upsertSnapshot(
                TestOwner.householdOf(jdbc, ownerId), card, today, new BigDecimal("300.00"));

        mvc.perform(get("/api/v1/net-worth/sparklines").with(asAdmin(ownerId, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.to").value(today.toString()))
                .andExpect(jsonPath("$.from").value(today.minusDays(30).toString()))
                .andExpect(
                        jsonPath("$.accounts[?(@.accountId == '%s')].percent", checking)
                                .value("-24.0"))
                .andExpect(
                        jsonPath("$.accounts[?(@.accountId == '%s')].points.length()", checking)
                                .value(31))
                .andExpect(jsonPath("$.groups[*].key").value(contains("cash", "credit_cards")))
                .andExpect(jsonPath("$.groups[1].points[0]").value("300.00"));
    }
}
