package com.rankedfinance.ranks;

import static com.rankedfinance.TestOwner.asOwner;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.DebtType;
import com.rankedfinance.accounts.NewAsset;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.accounts.ValuationSource;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Map;
import java.util.Optional;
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
class RankControllerTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired UserRepository users;
    @Autowired RankRepository ranks;
    @Autowired AccountRepository accounts;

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
        mvc.perform(get("/api/v1/ranks")).andExpect(status().isUnauthorized());
    }

    @Test
    void aNewOwnerSeesTheWholeLadderUnranked() throws Exception {
        mvc.perform(get("/api/v1/ranks").with(asOwner(ownerId, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rank").value((Object) null))
                .andExpect(jsonPath("$.since").value((Object) null))
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.atRisk").value((Object) null))
                .andExpect(jsonPath("$.history.length()").value(0))
                .andExpect(jsonPath("$.ladder.length()").value(9))
                .andExpect(jsonPath("$.ladder[0].key").value("iron"))
                .andExpect(jsonPath("$.ladder[0].name").value("Iron"))
                .andExpect(jsonPath("$.ladder[0].state").value("in_progress"))
                .andExpect(jsonPath("$.ladder[0].progress.kind").value("none"))
                .andExpect(jsonPath("$.ladder[1].state").value("next"))
                .andExpect(jsonPath("$.ladder[1].params.emergencyFund").value("1000.00"))
                .andExpect(jsonPath("$.ladder[1].progress.percent").value(0))
                .andExpect(jsonPath("$.ladder[1].lockedReason").value("choose_emergency_fund"))
                .andExpect(jsonPath("$.ladder[2].state").value("locked"))
                .andExpect(jsonPath("$.ladder[8].key").value("legend"))
                .andExpect(jsonPath("$.ladder[8].hint").value((Object) null))
                .andExpect(jsonPath("$.ladder[8].hintAccountId").value((Object) null));
    }

    // One property and no residence answer: Legend asks which property is home and names it.
    @Test
    void legendAsksWhichPropertyIsHome() throws Exception {
        UUID home = property("Home");
        accounts.upsertSnapshot(ownerId, home, LocalDate.now(), new BigDecimal("500000.00"));

        mvc.perform(get("/api/v1/ranks").with(asOwner(ownerId, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ladder[8].hint").value("choose_primary_residence"))
                .andExpect(jsonPath("$.ladder[8].hintAccountId").value(home.toString()))
                .andExpect(jsonPath("$.ladder[7].hintAccountId").value((Object) null));
    }

    // A flagged home, a rental with no loan, and a mortgage linked to nothing: Legend asks the
    // user to link the rental's loan.
    @Test
    void legendCarriesTheLinkRentalLoanHint() throws Exception {
        LocalDate today = LocalDate.now();
        UUID home = property("Home");
        UUID rental = property("Rental");
        UUID mortgage =
                accounts.insertManual(
                        ownerId,
                        new NewManualAccount(
                                "Mortgage",
                                null,
                                null,
                                AccountKind.DEBT,
                                "USD",
                                new BigDecimal("3.000"),
                                null,
                                UpdateReminder.MONTHLY,
                                DebtType.MORTGAGE));
        accounts.upsertSnapshot(ownerId, home, today, new BigDecimal("500000.00"));
        accounts.upsertSnapshot(ownerId, rental, today, new BigDecimal("400000.00"));
        accounts.upsertSnapshot(ownerId, mortgage, today, new BigDecimal("300000.00"));
        accounts.setPrimaryResidence(ownerId, home, true);

        mvc.perform(get("/api/v1/ranks").with(asOwner(ownerId, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.ladder[8].hint").value("link_rental_loan"))
                .andExpect(jsonPath("$.ladder[8].hintAccountId").value(rental.toString()))
                .andExpect(jsonPath("$.ladder[7].hint").value((Object) null));
    }

    private UUID property(String name) {
        return accounts.insertAsset(
                ownerId,
                new NewAsset(
                        name,
                        AccountKind.PROPERTY,
                        "USD",
                        UpdateReminder.QUARTERLY,
                        null,
                        ValuationSource.MANUAL,
                        null,
                        null,
                        LocalDate.now().minusDays(40),
                        null));
    }

    // An at-risk warning carries its accounts list; the removed earningDays never comes back.
    @Test
    void theAtRiskWarningCarriesAccountsAndNoEarningDays() throws Exception {
        // Held Bronze, with the last two days showing Bronze unmet.
        LocalDate today = LocalDate.now();
        ranks.saveState(ownerId, Optional.of(Rank.BRONZE), today.minusDays(30));
        ranks.upsertDays(
                ownerId,
                Map.of(
                        today.minusDays(1), TestDays.metUpTo(Rank.IRON),
                        today.minusDays(2), TestDays.metUpTo(Rank.IRON)));

        String json =
                mvc.perform(get("/api/v1/ranks").with(asOwner(ownerId, TestOwner.EMAIL)))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.atRisk.rank").value("bronze"))
                        .andExpect(jsonPath("$.atRisk.daysLeft").value(12))
                        .andExpect(jsonPath("$.atRisk.accounts.length()").value(0))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();

        assertThat(json).doesNotContain("earningDays");
    }

    /** Reading the page never writes: no rank day, state, or history row appears. */
    @Test
    void readingWritesNothing() throws Exception {
        mvc.perform(get("/api/v1/ranks").with(asOwner(ownerId, TestOwner.EMAIL)))
                .andExpect(status().isOk());

        for (String table : new String[] {"rank_days", "rank_state", "rank_history"}) {
            Integer rows = jdbc.sql("select count(*) from " + table).query(Integer.class).single();
            assertThat(rows).as(table).isZero();
        }
    }
}
