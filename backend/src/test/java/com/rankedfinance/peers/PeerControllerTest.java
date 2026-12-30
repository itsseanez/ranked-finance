package com.rankedfinance.peers;

import static com.rankedfinance.TestOwner.asAdmin;
import static com.rankedfinance.TestOwner.asMember;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.contains;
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
import com.rankedfinance.accounts.DebtType;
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
import java.util.function.IntFunction;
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

    // The group a 1988 reference person living with a partner is compared with.
    private static final PeerGroup COUPLES = new PeerGroup("35_44", "couple", "household");

    UUID owner;
    UUID household;
    PeerRows rows;

    @BeforeEach
    void setUp() {
        owner = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);
        rows = new PeerRows(postgres);
    }

    @AfterEach
    void deleteEverything() {
        rows.restore();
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

    private UUID debt(String name, DebtType type, String balance, String visibility) {
        UUID id =
                accounts.insertManual(
                        household,
                        owner,
                        new NewManualAccount(
                                name,
                                null,
                                null,
                                AccountKind.DEBT,
                                "USD",
                                null,
                                null,
                                UpdateReminder.MONTHLY,
                                type,
                                visibility));
        accounts.upsertSnapshot(household, id, LocalDate.of(2026, 11, 27), new BigDecimal(balance));
        return id;
    }

    /**
     * One transaction a month from November 2025 to October 2026 (the last 12 complete months),
     * after a first one in October 2025 that starts the history; then the monthly totals.
     */
    private void everyMonth(UUID accountId, String amount, String category) {
        Set<YearMonth> months = new HashSet<>();
        deposit(accountId, LocalDate.of(2025, 10, 20), "1.00", "income.other");
        months.add(YearMonth.of(2025, 10));
        for (YearMonth m = YearMonth.of(2025, 11);
                !m.isAfter(YearMonth.of(2026, 10));
                m = m.plusMonths(1)) {
            deposit(accountId, m.atDay(5), amount, category);
            months.add(m);
        }
        monthlyTotals.recompute(household, months);
    }

    // Debt rows for couples 35-44: holder shares, holder medians, and the total and ratio cuts.
    private static final IntFunction<BigDecimal> DEBT_CUTS = p -> BigDecimal.valueOf(p * 2000L);
    private static final IntFunction<BigDecimal> DTI_CUTS = p -> BigDecimal.valueOf(p * 2L);
    private static final IntFunction<BigDecimal> PTI_CUTS = p -> BigDecimal.valueOf(p);

    private void debtRows() {
        rows.share("debt_holder_share", COUPLES, "card", "0.38000")
                .share("debt_holder_share", COUPLES, "auto", "0.35000")
                .share("debt_holder_share", COUPLES, "student", "0.27000")
                .share("debt_holder_share", COUPLES, "mortgage", "0.55000")
                .share("debt_holder_share", COUPLES, "other", "0.12000")
                .value("debt_holder_median", COUPLES, "student", "24000.00")
                .share("payment_over_40_share", COUPLES, null, "0.07000")
                .cuts("debt_total", COUPLES, null, DEBT_CUTS)
                .cuts("debt_to_income", COUPLES, null, DTI_CUTS)
                .cuts("payment_to_income", COUPLES, null, PTI_CUTS);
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
                .andExpect(jsonPath("$.netWorth.low").value(netWorthCuts.get(9).toPlainString()))
                .andExpect(jsonPath("$.netWorth.high").value(netWorthCuts.get(89).toPlainString()))
                .andExpect(jsonPath("$.netWorth.mine").value("25000.00"))
                .andExpect(jsonPath("$.netWorth.cuts.length()").value(99))
                .andExpect(
                        jsonPath("$.netWorth.cuts[0]").value(netWorthCuts.get(0).toPlainString()))
                .andExpect(
                        jsonPath("$.netWorth.cuts[98]").value(netWorthCuts.get(98).toPlainString()))
                .andExpect(jsonPath("$.income.cuts.length()").value(99))
                .andExpect(jsonPath("$.income.cuts[0]").value(incomeCuts.get(0).toPlainString()))
                .andExpect(jsonPath("$.income.cuts[98]").value(incomeCuts.get(98).toPlainString()))
                .andExpect(jsonPath("$.income.low").value(incomeCuts.get(9).toPlainString()))
                .andExpect(jsonPath("$.income.high").value(incomeCuts.get(89).toPlainString()))
                .andExpect(jsonPath("$.income.mine").value("60000.00"))
                .andExpect(jsonPath("$.income.source").value("CPS"))
                .andExpect(jsonPath("$.income.surveyYear").value(2026))
                .andExpect(jsonPath("$.income.monthsUsed").value(5))
                .andExpect(jsonPath("$.income.median").value(incomeCuts.get(49).toPlainString()))
                .andExpect(
                        jsonPath("$.income.percentile")
                                .value(
                                        PeerPercentiles.standing(
                                                incomeCuts, new BigDecimal("60000.00"))))
                .andExpect(jsonPath("$.sources.length()").value(4))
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

    private static final PeerGroup ALL_35_44 = new PeerGroup("35_44", "all", "household");
    private static final PeerGroup EVERYONE = PeerGroup.ALL_HOUSEHOLDS;

    // A share resting on one survey household isn't shown: that rank takes the next wider group's
    // share, named, with its household count. Ranks the couples support stay on the couples.
    @Test
    void aThinRankShareFallsBackToAWiderGroup() throws Exception {
        users.setAboutYou(owner, new AboutYou(1988, "female", "partner", null));
        rows.rankShare(COUPLES, "bronze", "0.70000", 400)
                .rankShare(COUPLES, "gold", "0.99000", 1)
                .rankShare(ALL_35_44, "gold", "0.40000", 300);

        String path = "$.rankShares.shares[?(@.rank=='%s')]";
        mvc.perform(get("/api/v1/peers").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rankShares.group.householdType").value("couple"))
                .andExpect(jsonPath("$.rankShares.group.fellBack").value(false))
                .andExpect(jsonPath(path.formatted("bronze") + ".share").value("0.70000"))
                .andExpect(jsonPath(path.formatted("bronze") + ".households").value(400))
                .andExpect(jsonPath(path.formatted("bronze") + ".group").value((Object) null))
                .andExpect(jsonPath(path.formatted("gold") + ".share").value("0.40000"))
                .andExpect(jsonPath(path.formatted("gold") + ".households").value(300))
                .andExpect(jsonPath(path.formatted("gold") + ".group.ageBand").value("35_44"))
                .andExpect(jsonPath(path.formatted("gold") + ".group.householdType").value("all"))
                .andExpect(jsonPath(path.formatted("gold") + ".group.fellBack").value(true));
    }

    // A rank no group in the chain supports is left out, never shown from under five households.
    @Test
    void aRankSupportedNowhereIsLeftOut() throws Exception {
        users.setAboutYou(owner, new AboutYou(1988, "female", "partner", null));
        rows.rankShare(COUPLES, "bronze", "0.70000", 400)
                .rankShare(COUPLES, "legend", "0.01000", 2)
                .rankShare(ALL_35_44, "legend", "0.01000", 3)
                .rankShare(EVERYONE, "legend", "0.01000", 4);

        mvc.perform(get("/api/v1/peers").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(jsonPath("$.rankShares.shares.length()").value(1))
                .andExpect(jsonPath("$.rankShares.shares[0].rank").value("bronze"));
    }

    // Each depth step comes from the first group with five households at it. The rank names its
    // lowest step's group, and a step from another group names its own.
    @Test
    void aDepthStepNamesItsGroupWhenItDiffersFromTheRanks() throws Exception {
        users.setAboutYou(owner, new AboutYou(1988, "female", "partner", null));
        rows.rankShare(COUPLES, "gold", "0.30000", 400)
                .rankDepth(COUPLES, "gold", 3, "0.30000", 400)
                .rankDepth(COUPLES, "gold", 6, "0.20000", 4)
                .rankDepth(COUPLES, "gold", 12, "0.10000", 5)
                .rankDepth(ALL_35_44, "gold", 3, "0.28000", 900)
                .rankDepth(ALL_35_44, "gold", 6, "0.18000", 50)
                .rankDepth(ALL_35_44, "gold", 12, "0.08000", 20)
                // Couples have only a thin step for Diamond, so Diamond starts at the wider group.
                // No group supports its last step.
                .rankDepth(COUPLES, "diamond", 1, "0.05000", 2)
                .rankDepth(ALL_35_44, "diamond", 1, "0.04000", 90)
                .rankDepth(ALL_35_44, "diamond", 2, "0.02000", 60)
                .rankDepth(ALL_35_44, "diamond", 3, "0.00100", 1)
                .rankDepth(EVERYONE, "diamond", 3, "0.00200", 4);

        String gold = "$.rankShares.depth[?(@.rank=='gold')]";
        String diamond = "$.rankShares.depth[?(@.rank=='diamond')]";
        mvc.perform(get("/api/v1/peers").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath(gold + ".group.householdType").value("couple"))
                .andExpect(jsonPath(gold + ".group.fellBack").value(false))
                .andExpect(jsonPath(gold + ".steps[*].value").value(contains(3, 6, 12)))
                .andExpect(
                        jsonPath(gold + ".steps[*].share")
                                .value(contains("0.30000", "0.18000", "0.10000")))
                .andExpect(jsonPath(gold + ".steps[0].group").value((Object) null))
                .andExpect(jsonPath(gold + ".steps[1].group.ageBand").value("35_44"))
                .andExpect(jsonPath(gold + ".steps[1].group.householdType").value("all"))
                .andExpect(jsonPath(gold + ".steps[1].group.fellBack").value(true))
                .andExpect(jsonPath(gold + ".steps[2].group").value((Object) null))
                .andExpect(jsonPath(diamond + ".group.ageBand").value("35_44"))
                .andExpect(jsonPath(diamond + ".group.householdType").value("all"))
                .andExpect(jsonPath(diamond + ".group.fellBack").value(true))
                .andExpect(jsonPath(diamond + ".steps[*].value").value(contains(1, 2)))
                .andExpect(
                        jsonPath(diamond + ".steps[*].share").value(contains("0.04000", "0.02000")))
                .andExpect(jsonPath(diamond + ".steps[0].group").value((Object) null))
                .andExpect(jsonPath(diamond + ".steps[1].group").value((Object) null));
    }

    // Households at a rank or lower with an amount saved. Each step has the same floor as a rank's
    // depth, and each rank and unit is its own curve.
    @Test
    void savingsStepsComeFromTheFirstGroupThatSupportsThem() throws Exception {
        users.setAboutYou(owner, new AboutYou(1988, "female", "partner", null));
        rows.savingsDepth(COUPLES, "silver", "years", 5, "0.05000", 40)
                .savingsDepth(COUPLES, "silver", "years", 6, "0.01000", 4)
                .savingsDepth(ALL_35_44, "silver", "years", 5, "0.04000", 90)
                .savingsDepth(ALL_35_44, "silver", "years", 6, "0.03000", 70)
                .savingsDepth(COUPLES, "silver", "months", 2, "0.40000", 200)
                .savingsDepth(COUPLES, "iron", "years", 5, "0.08000", 60)
                .none("savings_depth", EVERYONE);

        String years = "$.rankShares.savings[?(@.rank=='silver' && @.unit=='years')]";
        String months = "$.rankShares.savings[?(@.rank=='silver' && @.unit=='months')]";
        mvc.perform(get("/api/v1/peers").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rankShares.savings.length()").value(3))
                .andExpect(jsonPath(years + ".group.householdType").value("couple"))
                .andExpect(jsonPath(years + ".steps[*].value").value(contains(5, 6)))
                .andExpect(
                        jsonPath(years + ".steps[*].share").value(contains("0.05000", "0.03000")))
                .andExpect(jsonPath(years + ".steps[1].group.householdType").value("all"))
                .andExpect(jsonPath(months + ".steps[*].value").value(contains(2)))
                .andExpect(
                        jsonPath("$.rankShares.savings[?(@.rank=='iron')].steps[0].share")
                                .value("0.08000"));
    }

    @Test
    void depthIsNullWhenNoGroupHasDepthRows() throws Exception {
        users.setAboutYou(owner, new AboutYou(1988, "female", "partner", null));
        rows.none("rank_depth", COUPLES).none("rank_depth", ALL_35_44).none("rank_depth", EVERYONE);

        mvc.perform(get("/api/v1/peers").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.rankShares.shares").isNotEmpty())
                .andExpect(jsonPath("$.rankShares.depth").value((Object) null));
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

    // CE spending means for the group, and a household with a year of groceries: one row per
    // compared group, the compared totals on both sides, and the rest named as not compared.
    @Test
    void spendingSectionAdded() throws Exception {
        users.setAboutYou(owner, new AboutYou(1988, "female", "partner", null));
        rows.value("spending_mean", COUPLES, "groceries", "800.00")
                .value("spending_mean", COUPLES, "eating_out", "300.00")
                .share("saved_share", COUPLES, null, "0.58000")
                .edition("CE", 2024);
        UUID checking = account("Checking", AccountKind.CASH, "25000.00");
        everyMonth(checking, "-600.00", "food.groceries");
        Set<YearMonth> months = new HashSet<>();
        for (int m = 1; m <= 10; m++) {
            deposit(checking, LocalDate.of(2026, m, 9), "-250.00", "shopping.general");
            deposit(checking, LocalDate.of(2026, m, 1), "5000.00", "income.paycheck");
            months.add(YearMonth.of(2026, m));
        }
        deposit(checking, LocalDate.of(2025, 11, 9), "-250.00", "shopping.general");
        deposit(checking, LocalDate.of(2025, 12, 9), "-250.00", "shopping.general");
        months.add(YearMonth.of(2025, 11));
        months.add(YearMonth.of(2025, 12));
        monthlyTotals.recompute(household, months);

        mvc.perform(get("/api/v1/peers").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.spending.group.ageBand").value("35_44"))
                .andExpect(jsonPath("$.spending.group.householdType").value("couple"))
                .andExpect(jsonPath("$.spending.group.fellBack").value(false))
                .andExpect(jsonPath("$.spending.monthsUsed").value(12))
                .andExpect(jsonPath("$.spending.rows.length()").value(2))
                .andExpect(jsonPath("$.spending.rows[0].item").value("groceries"))
                .andExpect(jsonPath("$.spending.rows[0].mine").value("600.00"))
                .andExpect(jsonPath("$.spending.rows[0].average").value("800.00"))
                .andExpect(jsonPath("$.spending.rows[1].item").value("eating_out"))
                .andExpect(jsonPath("$.spending.rows[1].mine").value("0.00"))
                .andExpect(jsonPath("$.spending.comparedMine").value("600.00"))
                .andExpect(jsonPath("$.spending.comparedAverage").value("1100.00"))
                .andExpect(jsonPath("$.spending.notComparedMine").value("250.00"))
                .andExpect(
                        jsonPath("$.spending.notComparedCategories[0]").value("shopping.general"))
                .andExpect(jsonPath("$.spending.source").value("CE"))
                .andExpect(jsonPath("$.spending.surveyYear").value(2024))
                .andExpect(jsonPath("$.sources[3].source").value("CE"))
                .andExpect(jsonPath("$.saved.group.householdType").value("couple"))
                .andExpect(jsonPath("$.saved.spentLess").value(true))
                .andExpect(jsonPath("$.saved.share").value("0.58000"))
                .andExpect(jsonPath("$.saved.monthsUsed").value(12));
    }

    // The 5C fields keep their names, types, and order; the new ones come after them.
    @Test
    void existingFieldsUnchanged() throws Exception {
        users.setAboutYou(owner, new AboutYou(1988, "female", "partner", null));
        account("Checking", AccountKind.CASH, "25000.00");

        String body = peers(asAdmin(owner, TestOwner.EMAIL));

        assertThat(body)
                .containsSubsequence(
                        "\"usOnly\":false",
                        "\"aboutYouMissing\":false",
                        "\"referenceName\":\"Owner\"",
                        "\"requested\":{\"ageBand\":\"35_44\",\"householdType\":\"couple\","
                                + "\"unit\":\"household\",\"fellBack\":false}",
                        "\"rankShares\":{",
                        "\"netWorth\":{",
                        "\"income\":null",
                        "\"sources\":[",
                        "\"notice\":null",
                        "\"spending\":null",
                        "\"debts\":{",
                        "\"assets\":{",
                        "\"saved\":null");
        mvc.perform(get("/api/v1/peers").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(jsonPath("$.netWorth.median").isString())
                .andExpect(jsonPath("$.netWorth.percentile").isNumber())
                .andExpect(jsonPath("$.netWorth.source").value("SIPP"))
                .andExpect(jsonPath("$.rankShares.shares[0].share").isString())
                .andExpect(jsonPath("$.sources[0].source").value("SCF"));
    }

    // Canada has no comparison data, but the Debt and Savings & assets sections still show the
    // household's own amounts, with every peer field empty.
    @Test
    void canadaKeepsOwnDebtAndAssetAmounts() throws Exception {
        users.setAboutYou(owner, new AboutYou(1988, "female", "partner", new BigDecimal("90000")));
        households.setCountry(household, "CA");
        debtRows();
        account("Chequing", AccountKind.CASH, "25000.00");
        UUID chequing = account("Savings", AccountKind.CASH, "5000.00");
        debt("Student loan", DebtType.STUDENT, "12000.00", Visibility.SHARED);
        everyMonth(chequing, "-600.00", "food.groceries");

        mvc.perform(get("/api/v1/peers").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.usOnly").value(true))
                .andExpect(jsonPath("$.rankShares").value((Object) null))
                .andExpect(jsonPath("$.sources").isEmpty())
                .andExpect(jsonPath("$.spending").value((Object) null))
                .andExpect(jsonPath("$.saved").value((Object) null))
                .andExpect(jsonPath("$.debts.group").value((Object) null))
                .andExpect(jsonPath("$.debts.rows.length()").value(5))
                .andExpect(jsonPath("$.debts.rows[2].item").value("student"))
                .andExpect(jsonPath("$.debts.rows[2].mine").value("12000.00"))
                .andExpect(jsonPath("$.debts.rows[2].holderShare").value((Object) null))
                .andExpect(jsonPath("$.debts.rows[2].holderMedian").value((Object) null))
                .andExpect(jsonPath("$.debts.rows[0].mine").value("0.00"))
                .andExpect(jsonPath("$.debts.total").value("12000.00"))
                .andExpect(jsonPath("$.debts.totalStanding").value((Object) null))
                .andExpect(jsonPath("$.debts.ratios").value((Object) null))
                .andExpect(jsonPath("$.assets.group").value((Object) null))
                .andExpect(jsonPath("$.assets.rows[0].item").value("cash"))
                .andExpect(jsonPath("$.assets.rows[0].mine").value("30000.00"))
                .andExpect(jsonPath("$.assets.rows[0].standing").value((Object) null))
                .andExpect(jsonPath("$.assets.homeOwnershipShare").value((Object) null));
    }

    // The ratio rows appear only once someone has entered their income before tax.
    @Test
    void ratiosNeedGrossIncome() throws Exception {
        users.setAboutYou(owner, new AboutYou(1988, "female", "partner", null));
        debtRows();
        IntFunction<BigDecimal> cashCuts = p -> BigDecimal.valueOf(p * 1000L);
        rows.cuts("asset", COUPLES, "cash", cashCuts)
                .share("home_ownership", COUPLES, null, "0.64000");
        account("Checking", AccountKind.CASH, "25000.00");
        debt("Student loan", DebtType.STUDENT, "12000.00", Visibility.SHARED);

        mvc.perform(get("/api/v1/peers").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(jsonPath("$.debts.group.householdType").value("couple"))
                .andExpect(jsonPath("$.debts.rows[2].holderShare").value("0.27000"))
                .andExpect(jsonPath("$.debts.rows[2].holderMedian").value("24000.00"))
                .andExpect(jsonPath("$.debts.rows[0].holderMedian").value((Object) null))
                .andExpect(jsonPath("$.debts.total").value("12000.00"))
                .andExpect(
                        jsonPath("$.debts.totalStanding.kind")
                                .value(
                                        PeerStanding.lowerIsBetter(
                                                        PeerRows.all(DEBT_CUTS),
                                                        new BigDecimal("12000.00"))
                                                .kind()))
                .andExpect(
                        jsonPath("$.debts.totalStanding.percent")
                                .value(
                                        PeerStanding.lowerIsBetter(
                                                        PeerRows.all(DEBT_CUTS),
                                                        new BigDecimal("12000.00"))
                                                .percent()))
                .andExpect(
                        jsonPath("$.debts.totalStanding.median").value(PeerRows.median(DEBT_CUTS)))
                .andExpect(jsonPath("$.debts.totalStanding.low").value(PeerRows.cut(DEBT_CUTS, 10)))
                .andExpect(
                        jsonPath("$.debts.totalStanding.high").value(PeerRows.cut(DEBT_CUTS, 90)))
                .andExpect(jsonPath("$.debts.totalStanding.cuts.length()").value(99))
                .andExpect(
                        jsonPath("$.debts.totalStanding.cuts[9]")
                                .value(PeerRows.cut(DEBT_CUTS, 10)))
                .andExpect(jsonPath("$.assets.rows[0].standing.cuts.length()").value(99))
                .andExpect(jsonPath("$.assets.rows[0].standing.low").isString())
                .andExpect(jsonPath("$.assets.rows[0].standing.high").isString())
                .andExpect(jsonPath("$.debts.ratios").value((Object) null))
                .andExpect(jsonPath("$.assets.group.householdType").value("couple"))
                .andExpect(jsonPath("$.assets.rows[0].item").value("cash"))
                .andExpect(jsonPath("$.assets.rows[0].mine").value("25000.00"))
                .andExpect(jsonPath("$.assets.rows[0].standing.kind").value("more"))
                .andExpect(jsonPath("$.assets.rows[0].standing.percent").value(25))
                .andExpect(jsonPath("$.assets.rows[0].standing.median").value("50000.00"))
                .andExpect(jsonPath("$.assets.rows[0].ownersOnly").value(false))
                .andExpect(jsonPath("$.assets.rows[1].standing").value((Object) null))
                .andExpect(jsonPath("$.assets.homeOwnershipShare").value("0.64000"))
                .andExpect(jsonPath("$.assets.ownsHome").value((Object) null));

        users.setAboutYou(owner, new AboutYou(1988, "female", "partner", new BigDecimal("60000")));
        mvc.perform(get("/api/v1/peers").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(jsonPath("$.debts.ratios.debtToIncomePercent").value("20.00"))
                .andExpect(jsonPath("$.debts.ratios.debtToIncome.kind").value("less"))
                .andExpect(jsonPath("$.debts.ratios.debtToIncome.percent").value(90))
                .andExpect(jsonPath("$.debts.ratios.debtToIncome.median").value("100.00"))
                .andExpect(jsonPath("$.debts.ratios.debtToIncome.low").isString())
                .andExpect(jsonPath("$.debts.ratios.debtToIncome.high").isString())
                // No transaction history, so no payments to compare.
                .andExpect(jsonPath("$.debts.ratios.paymentToIncomePercent").value((Object) null))
                .andExpect(jsonPath("$.debts.ratios.paymentToIncome").value((Object) null))
                .andExpect(jsonPath("$.debts.ratios.over40").value((Object) null))
                .andExpect(jsonPath("$.debts.ratios.over40Share").value((Object) null))
                .andExpect(jsonPath("$.debts.ratios.over40Position").value((Object) null))
                .andExpect(jsonPath("$.debts.ratios.includedNames[0]").value("Owner"))
                .andExpect(jsonPath("$.debts.ratios.missingNames").isEmpty());
    }

    // The ratios say whose income they're based on; a guest's income never counts and a guest is
    // never named. A year of mortgage payments gives the payment ratio.
    @Test
    void ratiosNameWhoseIncome() throws Exception {
        users.setAboutYou(owner, new AboutYou(1988, "female", "partner", new BigDecimal("60000")));
        TestOwner.addMember(jdbc, household, PAT, "Pat");
        UUID guest = TestOwner.addMember(jdbc, household, "gus@example.com", "Gus");
        jdbc.sql("update household_members set role = 'guest' where user_id = :id")
                .param("id", guest)
                .update();
        users.setAboutYou(guest, new AboutYou(1990, null, null, new BigDecimal("500000")));
        debtRows();
        UUID checking = account("Checking", AccountKind.CASH, "25000.00");
        debt("Mortgage", DebtType.MORTGAGE, "240000.00", Visibility.SHARED);
        everyMonth(checking, "-1000.00", "housing.mortgage");

        mvc.perform(get("/api/v1/peers").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(jsonPath("$.debts.ratios.debtToIncomePercent").value("400.00"))
                .andExpect(jsonPath("$.debts.ratios.paymentToIncomePercent").value("20.00"))
                .andExpect(jsonPath("$.debts.ratios.paymentToIncome.kind").value("less"))
                .andExpect(jsonPath("$.debts.ratios.paymentToIncome.percent").value(80))
                .andExpect(jsonPath("$.debts.ratios.paymentToIncome.median").value("50.00"))
                .andExpect(jsonPath("$.debts.ratios.paymentToIncome.cuts[39]").value("40.00"))
                .andExpect(jsonPath("$.debts.ratios.over40").value(false))
                .andExpect(jsonPath("$.debts.ratios.over40Share").value("0.07000"))
                // PTI cut points are p -> p%, so 40% sits at the 40th percentile.
                .andExpect(jsonPath("$.debts.ratios.over40Position").value(40))
                .andExpect(jsonPath("$.debts.ratios.includedNames.length()").value(1))
                .andExpect(jsonPath("$.debts.ratios.includedNames[0]").value("Owner"))
                .andExpect(jsonPath("$.debts.ratios.missingNames.length()").value(1))
                .andExpect(jsonPath("$.debts.ratios.missingNames[0]").value("Pat"));
    }

    // Under 3 complete months, flows (spending, saved, payments) are hidden; balances still show.
    @Test
    void underThreeMonthsHidesFlows() throws Exception {
        users.setAboutYou(owner, new AboutYou(1988, "female", "partner", new BigDecimal("60000")));
        rows.value("spending_mean", COUPLES, "groceries", "800.00")
                .share("saved_share", COUPLES, null, "0.58000")
                .edition("CE", 2024);
        debtRows();
        UUID checking = account("Checking", AccountKind.CASH, "25000.00");
        debt("Student loan", DebtType.STUDENT, "12000.00", Visibility.SHARED);
        // September is the first month, so only October is complete.
        deposit(checking, LocalDate.of(2026, 9, 3), "-600.00", "food.groceries");
        deposit(checking, LocalDate.of(2026, 10, 3), "-600.00", "food.groceries");
        deposit(checking, LocalDate.of(2026, 10, 4), "-500.00", "debt.student_loan");
        monthlyTotals.recompute(household, Set.of(YearMonth.of(2026, 9), YearMonth.of(2026, 10)));

        mvc.perform(get("/api/v1/peers").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(jsonPath("$.spending").value((Object) null))
                .andExpect(jsonPath("$.saved").value((Object) null))
                .andExpect(jsonPath("$.income").value((Object) null))
                .andExpect(jsonPath("$.debts.total").value("12000.00"))
                .andExpect(jsonPath("$.debts.ratios.debtToIncomePercent").value("20.00"))
                .andExpect(jsonPath("$.debts.ratios.paymentToIncomePercent").value((Object) null))
                .andExpect(jsonPath("$.debts.ratios.paymentToIncome").value((Object) null))
                .andExpect(jsonPath("$.debts.ratios.over40").value((Object) null));
    }

    // A year with no income and no spending has no saved answer, so the row is hidden rather
    // than saying "you spent more than you brought in".
    @Test
    void noIncomeNoSpendingHidesSaved() throws Exception {
        users.setAboutYou(owner, new AboutYou(1988, "female", "partner", null));
        rows.share("saved_share", COUPLES, null, "0.58000");
        UUID checking = account("Checking", AccountKind.CASH, "25000.00");
        UUID savings = account("Savings", AccountKind.CASH, "5000.00");
        // Only transfers in the window; October 2025's first dollar starts the history before it.
        everyMonth(checking, "-100.00", "transfer.between_accounts");
        everyMonth(savings, "100.00", "transfer.between_accounts");

        mvc.perform(get("/api/v1/peers").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.saved").value((Object) null));
    }

    // With no counted shared account there is nothing to stand on: no "No debt" or "None yet"
    // standing and no ratios. The group's own shares still show; they describe the group. A
    // private account doesn't change that.
    @Test
    void noAccountsMeansNoStandings() throws Exception {
        users.setAboutYou(owner, new AboutYou(1988, "female", "partner", new BigDecimal("60000")));
        debtRows();
        rows.cuts("asset", COUPLES, "cash", p -> BigDecimal.valueOf(p * 1000L))
                .share("home_ownership", COUPLES, null, "0.64000");
        UUID mine = account("My savings", AccountKind.CASH, "70000.00");
        accounts.setVisibility(household, mine, Visibility.PRIVATE);

        mvc.perform(get("/api/v1/peers").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.netWorth").value((Object) null))
                .andExpect(jsonPath("$.debts.group.householdType").value("couple"))
                .andExpect(jsonPath("$.debts.rows[2].holderShare").value("0.27000"))
                .andExpect(jsonPath("$.debts.rows[2].holderMedian").value("24000.00"))
                .andExpect(jsonPath("$.debts.total").value("0.00"))
                .andExpect(jsonPath("$.debts.totalStanding").value((Object) null))
                .andExpect(jsonPath("$.debts.ratios").value((Object) null))
                .andExpect(jsonPath("$.assets.group.householdType").value("couple"))
                .andExpect(jsonPath("$.assets.rows[0].item").value("cash"))
                .andExpect(jsonPath("$.assets.rows[0].mine").value("0.00"))
                .andExpect(jsonPath("$.assets.rows[0].standing").value((Object) null))
                .andExpect(jsonPath("$.assets.homeOwnershipShare").value("0.64000"));
    }

    // The debt section comes from one group that has total-debt cut points as well as holder
    // shares, so a zero can read "none": single men under 35 have shares but no total, so the
    // section falls back to singles under 35, whose card median comes with it.
    @Test
    void debtGroupNeedsTotalCutPoints() throws Exception {
        PeerGroup singleMen = new PeerGroup("under_35", "single_male", "household");
        PeerGroup singles = new PeerGroup("under_35", "single", "household");
        users.setAboutYou(owner, new AboutYou(2000, "male", "alone", null));
        rows.share("debt_holder_share", singleMen, "card", "0.40000")
                .share("debt_holder_share", singles, "card", "0.42000")
                .value("debt_holder_median", singles, "card", "2500.00")
                .cuts("debt_total", singles, null, DEBT_CUTS);
        account("Checking", AccountKind.CASH, "5000.00");

        mvc.perform(get("/api/v1/peers").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.debts.group.householdType").value("single"))
                .andExpect(jsonPath("$.debts.group.fellBack").value(true))
                .andExpect(jsonPath("$.debts.rows[0].item").value("card"))
                .andExpect(jsonPath("$.debts.rows[0].holderShare").value("0.42000"))
                .andExpect(jsonPath("$.debts.rows[0].holderMedian").value("2500.00"))
                .andExpect(jsonPath("$.debts.totalStanding.kind").value("none"));
    }

    // Peer figures count the household's shared accounts only, whoever asks. The shared checking
    // account counts, so the total debt still stands ("none"), without the private card.
    @Test
    void privateAccountsNeverCount() throws Exception {
        users.setAboutYou(owner, new AboutYou(1988, "female", "partner", null));
        rows.value("spending_mean", COUPLES, "groceries", "800.00").edition("CE", 2024);
        debtRows();
        UUID checking = account("Checking", AccountKind.CASH, "25000.00");
        UUID hidden = account("My savings", AccountKind.CASH, "70000.00");
        accounts.setVisibility(household, hidden, Visibility.PRIVATE);
        debt("My card", DebtType.CARD, "9000.00", Visibility.PRIVATE);
        everyMonth(checking, "-600.00", "food.groceries");
        Set<YearMonth> months = new HashSet<>();
        for (int m = 1; m <= 10; m++) {
            deposit(hidden, LocalDate.of(2026, m, 9), "-2000.00", "food.groceries");
            months.add(YearMonth.of(2026, m));
        }
        monthlyTotals.recompute(household, months);

        mvc.perform(get("/api/v1/peers").with(asAdmin(owner, TestOwner.EMAIL)))
                .andExpect(jsonPath("$.spending.rows[0].item").value("groceries"))
                .andExpect(jsonPath("$.spending.rows[0].mine").value("600.00"))
                .andExpect(jsonPath("$.debts.rows[0].item").value("card"))
                .andExpect(jsonPath("$.debts.rows[0].mine").value("0.00"))
                .andExpect(jsonPath("$.debts.total").value("0.00"))
                .andExpect(jsonPath("$.debts.totalStanding.kind").value("none"))
                .andExpect(jsonPath("$.assets.rows[0].mine").value("25000.00"));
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
                    .andExpect(jsonPath("$.sources.length()").value(4));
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
