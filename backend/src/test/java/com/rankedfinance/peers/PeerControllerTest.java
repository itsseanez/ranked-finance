package com.rankedfinance.peers;

import static com.rankedfinance.TestOwner.asAdmin;
import static com.rankedfinance.TestOwner.asMember;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.FixedClock;
import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.categories.CategoryRepository;
import com.rankedfinance.categories.MonthlyTotalsRepository;
import com.rankedfinance.common.Visibility;
import com.rankedfinance.user.AboutYou;
import com.rankedfinance.user.HouseholdRepository;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.Timestamp;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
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
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * {@code GET /api/v1/peers} (spec, The Ranks page and API): the household's comparison group, the
 * SCF rank shares, and the SIPP and CPS cards. A full app with MockMvc, like the other controller
 * tests, over the real generated benchmark rows. The clock is frozen at 2026-11-28T04:30Z, which is
 * 2026-11-27 in the household's (default) New York time zone, so the last complete month is October
 * 2026.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, FixedClock.class})
class PeerControllerTest {

    private static final String PAT = "pat@example.com";

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired UserRepository users;
    @Autowired HouseholdRepository households;
    @Autowired AccountRepository accounts;
    @Autowired CategoryRepository categories;
    @Autowired MonthlyTotalsRepository monthlyTotals;
    @Autowired PostgreSQLContainer postgres;

    UUID owner;
    UUID household;

    @BeforeEach
    void setUp() {
        owner = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);
    }

    @AfterEach
    void deleteEverything() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private String peers(org.springframework.test.web.servlet.request.RequestPostProcessor who)
            throws Exception {
        return mvc.perform(get("/api/v1/peers").with(who))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
    }

    private UUID account(String name, AccountKind kind, String balance) {
        UUID id =
                accounts.insertManual(
                        household,
                        owner,
                        new NewManualAccount(
                                name, null, null, kind, "USD", null, null, UpdateReminder.MONTHLY));
        accounts.upsertSnapshot(household, id, LocalDate.of(2026, 11, 27), new BigDecimal(balance));
        return id;
    }

    private void deposit(UUID accountId, LocalDate date, String amount, String category) {
        UUID id = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into transactions (id, household_id, account_id,
                          provider_transaction_id, date, amount, currency, pending, description,
                          category_id)
                        values (:id, :h, :a, :p, :date, :amount, 'USD', false, 'x', :c)
                        """)
                .param("id", id)
                .param("h", household)
                .param("a", accountId)
                .param("p", id.toString())
                .param("date", date)
                .param("amount", new BigDecimal(amount))
                .param("c", categories.findByKey(category).orElseThrow().id())
                .update();
    }

    private List<BigDecimal> storedCuts(String metric, String ageBand, String householdType) {
        return jdbc.sql(
                        """
                        select value from peer_benchmarks
                        where metric = :m and unit = 'household' and age_band = :a
                          and household_type = :t and percentile is not null
                        order by percentile
                        """)
                .param("m", metric)
                .param("a", ageBand)
                .param("t", householdType)
                .query(BigDecimal.class)
                .list();
    }

    @Test
    void canadaIsUsOnly() throws Exception {
        users.setAboutYou(owner, new AboutYou(1988, "female", "partner", null));
        households.setCountry(household, "CA");
        account("Chequing", AccountKind.CASH, "25000.00");

        mvc.perform(get("/api/v1/peers").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.usOnly").value(true))
                .andExpect(jsonPath("$.requested").value((Object) null))
                .andExpect(jsonPath("$.rankShares").value((Object) null))
                .andExpect(jsonPath("$.netWorth").value((Object) null))
                .andExpect(jsonPath("$.income").value((Object) null))
                .andExpect(jsonPath("$.sources").isEmpty())
                .andExpect(jsonPath("$.notice").value((Object) null));
    }

    // Everyone in the household sees only the group, never the reference person's details, and
    // everyone sees the same numbers: shared accounts only, whoever asks.
    @Test
    void responseNeverContainsAboutYouFields() throws Exception {
        users.setAboutYou(owner, new AboutYou(1988, "female", "partner", null));
        UUID pat = TestOwner.addMember(jdbc, household, PAT, "Pat");
        UUID checking = account("Checking", AccountKind.CASH, "25000.00");
        UUID brokerage = account("Brokerage", AccountKind.INVESTMENT, "1000000.00");
        accounts.setVisibility(household, brokerage, Visibility.PRIVATE);
        // May is the first month of data and only partly there; June to October are complete.
        deposit(checking, LocalDate.of(2026, 5, 20), "9999.00", "income.paycheck");
        Set<YearMonth> months = new HashSet<>(List.of(YearMonth.of(2026, 5)));
        for (int m = 6; m <= 10; m++) {
            deposit(checking, LocalDate.of(2026, m, 1), "5000.00", "income.paycheck");
            months.add(YearMonth.of(2026, m));
        }
        monthlyTotals.recompute(household, months);

        String body = peers(asAdmin(owner, TestOwner.EMAIL));

        assertThat(body).doesNotContain("birthYear", "sex", "livingSituation");
        assertThat(peers(asMember(pat, PAT))).isEqualTo(body);
        List<BigDecimal> netWorthCuts = storedCuts("net_worth", "35_44", "couple");
        List<BigDecimal> incomeCuts = storedCuts("income_after_tax", "35_44", "couple");
        mvc.perform(get("/api/v1/peers").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(jsonPath("$.usOnly").value(false))
                .andExpect(jsonPath("$.aboutYouMissing").value(false))
                .andExpect(jsonPath("$.requested.ageBand").value("35_44"))
                .andExpect(jsonPath("$.requested.householdType").value("couple"))
                .andExpect(jsonPath("$.requested.unit").value("household"))
                .andExpect(jsonPath("$.requested.fellBack").value(false))
                .andExpect(jsonPath("$.rankShares.group.householdType").value("couple"))
                .andExpect(jsonPath("$.rankShares.group.fellBack").value(false))
                .andExpect(jsonPath("$.rankShares.shares.length()").value(8))
                .andExpect(jsonPath("$.rankShares.shares[0].rank").value("bronze"))
                .andExpect(jsonPath("$.netWorth.source").value("SIPP"))
                .andExpect(jsonPath("$.netWorth.surveyYear").value(2025))
                .andExpect(jsonPath("$.netWorth.currency").value("USD"))
                .andExpect(jsonPath("$.netWorth.group.ageBand").value("35_44"))
                .andExpect(
                        jsonPath("$.netWorth.median").value(netWorthCuts.get(49).toPlainString()))
                .andExpect(
                        jsonPath("$.netWorth.percentile")
                                .value(
                                        PeerPercentiles.standing(
                                                netWorthCuts, new BigDecimal("25000.00"))))
                .andExpect(jsonPath("$.netWorth.monthsUsed").value((Object) null))
                .andExpect(jsonPath("$.income.source").value("CPS"))
                .andExpect(jsonPath("$.income.surveyYear").value(2026))
                .andExpect(jsonPath("$.income.monthsUsed").value(5))
                .andExpect(jsonPath("$.income.median").value(incomeCuts.get(49).toPlainString()))
                .andExpect(
                        jsonPath("$.income.percentile")
                                .value(
                                        PeerPercentiles.standing(
                                                incomeCuts, new BigDecimal("60000.00"))))
                .andExpect(jsonPath("$.sources.length()").value(3))
                .andExpect(jsonPath("$.sources[0].source").value("SCF"));
    }

    // SCF has too few single men 75 and over, so their rank shares fall back to singles 75 and
    // over, named. With no accounts and no transactions there is no card.
    @Test
    void fallbackGroupIsNamed() throws Exception {
        users.setAboutYou(owner, new AboutYou(1945, "male", "alone", null));

        mvc.perform(get("/api/v1/peers").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.requested.ageBand").value("75_plus"))
                .andExpect(jsonPath("$.requested.householdType").value("single_male"))
                .andExpect(jsonPath("$.requested.fellBack").value(false))
                .andExpect(jsonPath("$.rankShares.group.ageBand").value("75_plus"))
                .andExpect(jsonPath("$.rankShares.group.householdType").value("single"))
                .andExpect(jsonPath("$.rankShares.group.unit").value("household"))
                .andExpect(jsonPath("$.rankShares.group.fellBack").value(true))
                .andExpect(jsonPath("$.rankShares.shares.length()").value(8))
                .andExpect(jsonPath("$.rankShares.shares[0].share").isString())
                .andExpect(jsonPath("$.netWorth").value((Object) null))
                .andExpect(jsonPath("$.income").value((Object) null));

        // An empty About you compares with all U.S. households and says so.
        users.setAboutYou(owner, AboutYou.EMPTY);
        mvc.perform(get("/api/v1/peers").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(jsonPath("$.aboutYouMissing").value(true))
                .andExpect(jsonPath("$.requested.ageBand").value("all"))
                .andExpect(jsonPath("$.rankShares.group.ageBand").value("all"))
                .andExpect(jsonPath("$.rankShares.group.fellBack").value(false));
    }

    // The reference person is picked automatically: the oldest admin or member with a birth year,
    // named on the chip. Two people living with a partner make a couple, whatever the reference
    // person said; with no birth year from anyone, nobody is named.
    @Test
    void namesReferencePerson() throws Exception {
        UUID pat = TestOwner.addMember(jdbc, household, PAT, "Pat");
        users.setAboutYou(owner, new AboutYou(1988, "female", "partner", null));
        users.setAboutYou(pat, new AboutYou(1970, "male", "alone", null));

        mvc.perform(get("/api/v1/peers").with(asMember(pat, PAT)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.referenceName").value("Pat"))
                .andExpect(jsonPath("$.aboutYouMissing").value(false))
                .andExpect(jsonPath("$.requested.ageBand").value("55_64"))
                .andExpect(jsonPath("$.requested.householdType").value("single_male"));

        users.setAboutYou(pat, new AboutYou(1970, "male", "partner", null));
        mvc.perform(get("/api/v1/peers").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(jsonPath("$.referenceName").value("Pat"))
                .andExpect(jsonPath("$.requested.householdType").value("couple"));

        users.setAboutYou(owner, AboutYou.EMPTY);
        users.setAboutYou(pat, new AboutYou(null, "male", "partner", null));
        mvc.perform(get("/api/v1/peers").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(jsonPath("$.referenceName").value((Object) null))
                .andExpect(jsonPath("$.aboutYouMissing").value(true))
                .andExpect(jsonPath("$.requested.ageBand").value("all"));
    }

    @Test
    void noticeWithinThirtyDays() throws Exception {
        Instant now = FixedClock.NOW;
        Map<String, Timestamp> original = loadedAt();
        // A fresh install loads the editions at the epoch, so no update notice shows.
        mvc.perform(get("/api/v1/peers").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(jsonPath("$.notice").value((Object) null));
        try {
            setLoadedAt(
                    Map.of(
                            "SIPP", now.minus(Duration.ofDays(10)),
                            "SCF", now.minus(Duration.ofDays(20)),
                            "CPS", now.minus(Duration.ofDays(45))));
            mvc.perform(get("/api/v1/peers").with(asAdmin(owner, TestOwner.EMAIL)))
                    .andExpect(jsonPath("$.notice.source").value("SIPP"))
                    .andExpect(jsonPath("$.notice.surveyYear").value(2025))
                    .andExpect(
                            jsonPath("$.notice.loadedAt")
                                    .value(now.minus(Duration.ofDays(10)).toString()));

            // Exactly 30 days still shows; 31 doesn't.
            setLoadedAt(
                    Map.of(
                            "SIPP", now.minus(Duration.ofDays(31)),
                            "SCF", now.minus(Duration.ofDays(30)),
                            "CPS", now.minus(Duration.ofDays(45))));
            mvc.perform(get("/api/v1/peers").with(asAdmin(owner, TestOwner.EMAIL)))
                    .andExpect(jsonPath("$.notice.source").value("SCF"));

            setLoadedAt(
                    Map.of(
                            "SIPP", now.minus(Duration.ofDays(31)),
                            "SCF", now.minus(Duration.ofDays(60)),
                            "CPS", now.minus(Duration.ofDays(45))));
            mvc.perform(get("/api/v1/peers").with(asAdmin(owner, TestOwner.EMAIL)))
                    .andExpect(jsonPath("$.notice").value((Object) null))
                    .andExpect(jsonPath("$.sources.length()").value(3));
        } finally {
            restoreLoadedAt(original);
        }
    }

    // The app role can't write the peer tables; the schema owner can.
    private Connection ownerConnection() throws Exception {
        return DriverManager.getConnection(postgres.getJdbcUrl(), "rankedfinance", "rankedfinance");
    }

    private Map<String, Timestamp> loadedAt() throws Exception {
        Map<String, Timestamp> loaded = new LinkedHashMap<>();
        try (Connection c = ownerConnection();
                ResultSet rs =
                        c.createStatement()
                                .executeQuery("select source, loaded_at from peer_editions")) {
            while (rs.next()) {
                loaded.put(rs.getString(1), rs.getTimestamp(2));
            }
        }
        return loaded;
    }

    private void setLoadedAt(Map<String, Instant> times) throws Exception {
        Map<String, Timestamp> stamps = new LinkedHashMap<>();
        times.forEach((source, at) -> stamps.put(source, Timestamp.from(at)));
        restoreLoadedAt(stamps);
    }

    private void restoreLoadedAt(Map<String, Timestamp> stamps) throws Exception {
        try (Connection c = ownerConnection();
                PreparedStatement update =
                        c.prepareStatement(
                                "update peer_editions set loaded_at = ? where source = ?")) {
            for (var entry : new ArrayList<>(stamps.entrySet())) {
                update.setTimestamp(1, entry.getValue());
                update.setString(2, entry.getKey());
                update.executeUpdate();
            }
        }
    }
}
