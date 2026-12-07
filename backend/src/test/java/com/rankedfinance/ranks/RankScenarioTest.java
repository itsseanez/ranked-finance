package com.rankedfinance.ranks;

import static com.rankedfinance.TestOwner.asOwner;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.DebtType;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

/**
 * The one scenario test: the whole app, real Postgres, and a clock the test moves. It walks one
 * user through earning a rank, nearly losing it, recovering, losing it, and coming back, running
 * the daily job once per day and reading the API the way the Ranks page does.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, RankScenarioTest.Config.class})
class RankScenarioTest {

    static final LocalDate START = LocalDate.of(2026, 9, 1);

    @TestConfiguration
    static class Config {
        // @Primary makes this clock win over ClockConfig's real one.
        @Bean
        @Primary
        MovableClock movableClock() {
            return new MovableClock(Instant.parse("2026-09-01T17:00:00Z"));
        }
    }

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired UserRepository users;
    @Autowired AccountRepository accounts;
    @Autowired RankDaily daily;
    @Autowired MovableClock clock;

    UUID owner;
    UUID savings;
    int today;

    @BeforeEach
    void setUp() {
        TestDatabase.deleteAllRows(jdbc);
        owner = TestOwner.create(users);
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    static String day(int n) {
        return START.plusDays(n).toString();
    }

    private UUID account(String name, AccountKind kind, String apr, DebtType debtType) {
        return accounts.insertManual(
                owner,
                new NewManualAccount(
                        name,
                        null,
                        null,
                        kind,
                        "USD",
                        apr == null ? null : new BigDecimal(apr),
                        null,
                        UpdateReminder.MONTHLY,
                        debtType));
    }

    private void balance(UUID accountId, String amount) {
        accounts.upsertSnapshot(owner, accountId, START.plusDays(today), new BigDecimal(amount));
    }

    /** Moves to 1:00 PM on the next day for the owner (New York), with the balances unchanged. */
    private void nextDay() {
        today++;
        clock.set(START.plusDays(today).atTime(17, 0).toInstant(ZoneOffset.UTC));
    }

    /** The next day, with the savings at a new balance. */
    private void nextDayWithSavingsAt(String amount) {
        nextDay();
        balance(savings, amount);
    }

    /** Runs the daily job for today, then reads the page. */
    private ResultActions endOfDay() throws Exception {
        daily.evaluate(owner);
        return mvc.perform(get("/api/v1/ranks").with(asOwner(owner, TestOwner.EMAIL)))
                .andExpect(status().isOk());
    }

    @Test
    void earnAtRiskRecoverDropAndComeBack() throws Exception {
        // 1. Checking, a marked savings of 1,200.00, and a card at 24% (which keeps Silver away):
        // Bronze at once, with no 14-day wait for the first rank.
        balance(account("Checking", AccountKind.CASH, null, null), "500.00");
        savings = account("Savings", AccountKind.CASH, null, null);
        jdbc.sql("update accounts set emergency_fund = true where id = :id")
                .param("id", savings)
                .update();
        balance(savings, "1200.00");
        balance(account("Card", AccountKind.DEBT, "24.000", DebtType.CARD), "300.00");

        endOfDay()
                .andExpect(jsonPath("$.rank").value("bronze"))
                .andExpect(jsonPath("$.since").value(day(0)))
                .andExpect(jsonPath("$.atRisk").value((Object) null))
                .andExpect(jsonPath("$.ladder[0].state").value("reached"))
                .andExpect(jsonPath("$.ladder[1].state").value("reached"))
                .andExpect(jsonPath("$.ladder[1].progress.current").value("1200.00"))
                .andExpect(jsonPath("$.ladder[1].progress.percent").value(100))
                .andExpect(jsonPath("$.ladder[2].state").value("in_progress"))
                .andExpect(jsonPath("$.ladder[2].progress.kind").value("remaining"))
                .andExpect(jsonPath("$.ladder[2].progress.count").value(1))
                .andExpect(jsonPath("$.ladder[2].progress.amount").value("300.00"))
                .andExpect(jsonPath("$.ladder[3].state").value("next"))
                .andExpect(jsonPath("$.ladder[4].state").value("locked"))
                .andExpect(jsonPath("$.history.length()").value(1))
                .andExpect(jsonPath("$.history[0].date").value(day(0)))
                .andExpect(jsonPath("$.history[0].rank").value("bronze"))
                .andExpect(jsonPath("$.history[0].kind").value("started"))
                .andExpect(jsonPath("$.history[0].comeback").value(false));

        // 2. Twenty quiet days: still Bronze.
        for (int i = 0; i < 20; i++) {
            nextDay();
            endOfDay()
                    .andExpect(jsonPath("$.rank").value("bronze"))
                    .andExpect(jsonPath("$.since").value(day(0)))
                    .andExpect(jsonPath("$.atRisk").value((Object) null))
                    .andExpect(jsonPath("$.history.length()").value(1));
        }

        // 3. The savings drops to 800.00: Bronze is kept but at risk, one day fewer each day.
        nextDayWithSavingsAt("800.00");
        endOfDay()
                .andExpect(jsonPath("$.rank").value("bronze"))
                .andExpect(jsonPath("$.ladder[1].state").value("reached"))
                .andExpect(jsonPath("$.atRisk.rank").value("bronze"))
                .andExpect(jsonPath("$.atRisk.daysLeft").value(13))
                .andExpect(jsonPath("$.atRisk.causeRank").value("bronze"))
                .andExpect(jsonPath("$.atRisk.shortfall.kind").value("target"))
                .andExpect(jsonPath("$.atRisk.shortfall.current").value("800.00"))
                .andExpect(jsonPath("$.atRisk.shortfall.target").value("1000.00"))
                .andExpect(jsonPath("$.atRisk.shortfall.percent").value(80));
        for (int daysLeft = 12; daysLeft >= 10; daysLeft--) {
            nextDay();
            endOfDay()
                    .andExpect(jsonPath("$.rank").value("bronze"))
                    .andExpect(jsonPath("$.atRisk.daysLeft").value(daysLeft));
        }

        // 4. Refilled on the fifth day: the risk is gone and nothing was lost.
        nextDayWithSavingsAt("1200.00");
        endOfDay()
                .andExpect(jsonPath("$.rank").value("bronze"))
                .andExpect(jsonPath("$.since").value(day(0)))
                .andExpect(jsonPath("$.atRisk").value((Object) null))
                .andExpect(jsonPath("$.history.length()").value(1));

        // 5. It drops again and stays down. Thirteen days at risk, counting down from 13 again
        // (the earlier four days don't carry over), and on the fourteenth Bronze is lost.
        nextDayWithSavingsAt("800.00");
        for (int daysLeft = 13; daysLeft >= 1; daysLeft--) {
            endOfDay()
                    .andExpect(jsonPath("$.rank").value("bronze"))
                    .andExpect(jsonPath("$.atRisk.rank").value("bronze"))
                    .andExpect(jsonPath("$.atRisk.daysLeft").value(daysLeft));
            nextDay();
        }
        String dropped = day(today);
        endOfDay()
                .andExpect(jsonPath("$.rank").value("iron"))
                .andExpect(jsonPath("$.since").value(dropped))
                .andExpect(jsonPath("$.atRisk").value((Object) null))
                .andExpect(jsonPath("$.ladder[0].state").value("reached"))
                .andExpect(jsonPath("$.ladder[1].state").value("in_progress"))
                .andExpect(jsonPath("$.ladder[1].progress.percent").value(80))
                .andExpect(jsonPath("$.ladder[2].state").value("next"))
                .andExpect(jsonPath("$.ladder[3].state").value("locked"))
                .andExpect(jsonPath("$.history.length()").value(2))
                .andExpect(jsonPath("$.history[0].date").value(dropped))
                .andExpect(jsonPath("$.history[0].rank").value("iron"))
                .andExpect(jsonPath("$.history[0].kind").value("dropped"))
                .andExpect(jsonPath("$.history[0].comeback").value(false))
                .andExpect(jsonPath("$.history[1].kind").value("started"));

        // 6. Refilled and kept there. Thirteen days are not enough; the fourteenth earns Bronze
        // back, marked as a comeback.
        nextDayWithSavingsAt("1200.00");
        for (int i = 1; i <= 13; i++) {
            endOfDay()
                    .andExpect(jsonPath("$.rank").value("iron"))
                    .andExpect(jsonPath("$.ladder[1].state").value("in_progress"))
                    .andExpect(jsonPath("$.ladder[1].progress.percent").value(100))
                    .andExpect(jsonPath("$.history.length()").value(2));
            nextDay();
        }
        String earned = day(today);
        endOfDay()
                .andExpect(jsonPath("$.rank").value("bronze"))
                .andExpect(jsonPath("$.since").value(earned))
                .andExpect(jsonPath("$.atRisk").value((Object) null))
                .andExpect(jsonPath("$.ladder[1].state").value("reached"))
                .andExpect(jsonPath("$.history.length()").value(3))
                .andExpect(jsonPath("$.history[0].date").value(earned))
                .andExpect(jsonPath("$.history[0].rank").value("bronze"))
                .andExpect(jsonPath("$.history[0].kind").value("earned"))
                .andExpect(jsonPath("$.history[0].comeback").value(true))
                .andExpect(jsonPath("$.history[1].kind").value("dropped"))
                .andExpect(jsonPath("$.history[2].kind").value("started"));
    }
}
