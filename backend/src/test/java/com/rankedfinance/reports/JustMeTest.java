package com.rankedfinance.reports;

import static com.rankedfinance.TestOwner.asAdmin;
import static com.rankedfinance.TestOwner.asGuest;
import static com.rankedfinance.TestOwner.asMember;
import static org.assertj.core.api.Assertions.assertThat;
import static org.hamcrest.Matchers.containsString;
import static org.hamcrest.Matchers.not;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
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
import com.rankedfinance.categories.TagRepository;
import com.rankedfinance.common.Visibility;
import com.rankedfinance.user.MembershipRepository;
import com.rankedfinance.user.Role;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.YearMonth;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Reports for a household of two (milestone 5H): Household counts the shared accounts only, Just me
 * counts the accounts the viewer owns (their private ones included), and nobody ever sees another
 * person's private rows, through any side door.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, FixedClock.class})
class JustMeTest {

    private static final String MEMBER_EMAIL = "member@example.com";
    private static final String GUEST_EMAIL = "guest@example.com";
    private static final YearMonth OCTOBER = YearMonth.of(2026, 10);
    private static final String RANGE = "month:2026-10";
    private static final String SECTIONS =
            """
            [{"key":"cash_flow","hidden":false,"view":"chart"},
             {"key":"spending","hidden":false,"view":"bars"},
             {"key":"income_spending","hidden":false,"view":"chart"},
             {"key":"net_worth","hidden":false,"view":"chart"}]""";

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired UserRepository users;
    @Autowired AccountRepository accounts;
    @Autowired CategoryRepository categories;
    @Autowired MonthlyTotalsRepository monthlyTotals;
    @Autowired TagRepository tags;

    UUID admin;
    UUID household;
    UUID member;

    /** The admin's shared checking, the member's shared card, the member's private savings. */
    UUID adminChecking;

    UUID memberCard;
    UUID memberPrivate;

    @BeforeEach
    void setUp() {
        admin = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, admin);
        TestHousehold.enter(household);
        member = TestOwner.addMember(jdbc, household, MEMBER_EMAIL, "Member");
        adminChecking = account(admin, "Checking", Visibility.SHARED, "1000.00");
        memberCard = account(member, "Card", Visibility.SHARED, "300.00");
        memberPrivate = account(member, "Secret savings", Visibility.PRIVATE, "7000.00");

        add(adminChecking, 5, "-100.00", "food.groceries", "Safeway");
        add(memberCard, 6, "-40.00", "food.restaurants", "Bistro");
        add(memberPrivate, 7, "-25.00", "shopping.clothing", "Secret Shop");
        // Money between the member's private account and the admin's shared one: a transfer on
        // both sides, never spending or income, whichever side the viewer owns.
        add(memberPrivate, 8, "-500.00", "transfer.between_accounts", null);
        add(adminChecking, 8, "500.00", "transfer.between_accounts", null);
        monthlyTotals.recompute(household, Set.of(OCTOBER));
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private UUID account(UUID owner, String name, String visibility, String balance) {
        UUID id =
                accounts.insertManual(
                        household,
                        owner,
                        new NewManualAccount(
                                name,
                                null,
                                null,
                                AccountKind.CASH,
                                "USD",
                                null,
                                null,
                                UpdateReminder.NEVER,
                                null,
                                visibility));
        accounts.upsertSnapshot(household, id, OCTOBER.atDay(20), new BigDecimal(balance));
        return id;
    }

    private void add(UUID accountId, int day, String amount, String category, String merchant) {
        UUID id = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into transactions (id, household_id, account_id,
                          provider_transaction_id, date, amount, currency, pending, description,
                          category_id, merchant, merchant_key)
                        values (:id, :h, :a, :p, :date, :amount, 'USD', false, 'x', :c,
                          :merchant, :mk)
                        """)
                .param("id", id)
                .param("h", household)
                .param("a", accountId)
                .param("p", id.toString())
                .param("date", OCTOBER.atDay(day))
                .param("amount", new BigDecimal(amount))
                .param("c", categories.findByKey(category).orElseThrow().id())
                .param("merchant", merchant)
                .param("mk", merchant == null ? null : merchant.toUpperCase())
                .update();
    }

    private RequestPostProcessor asTheAdmin() {
        return asAdmin(admin, TestOwner.EMAIL);
    }

    private RequestPostProcessor asTheMember() {
        return asMember(member, MEMBER_EMAIL);
    }

    private String body(MockHttpServletRequestBuilder request) throws Exception {
        return mvc.perform(request)
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
    }

    private String report(RequestPostProcessor who, String scope, String... accountIds)
            throws Exception {
        var request = get("/api/v1/reports").param("range", RANGE).with(who);
        if (scope != null) {
            request = request.param("scope", scope);
        }
        for (String id : accountIds) {
            request = request.param("accountId", id);
        }
        return body(request);
    }

    private static String spending(String report) {
        return JsonPath.read(report, "$.cashFlow.spending");
    }

    private static List<String> merchantKeys(String report) {
        return JsonPath.read(report, "$.spending.topMerchants[*].merchantKey");
    }

    @Test
    void justMeCountsOnlyAccountsYouOwn() throws Exception {
        String adminOwn = report(asTheAdmin(), "me");
        assertThat(spending(adminOwn)).isEqualTo("100.00");
        assertThat(merchantKeys(adminOwn)).containsExactly("SAFEWAY");
        // The transfer in from the member's private account is not income.
        assertThat((String) JsonPath.read(adminOwn, "$.cashFlow.income")).isEqualTo("0.00");

        // Narrowing to an account you own still works in Just me.
        String memberCardOnly = report(asTheMember(), "me", memberCard.toString());
        assertThat(spending(memberCardOnly)).isEqualTo("40.00");

        // Household is the shared accounts, whoever owns them; the default is household.
        assertThat(spending(report(asTheAdmin(), "household"))).isEqualTo("140.00");
        assertThat(spending(report(asTheMember(), null))).isEqualTo("140.00");
    }

    @Test
    void justMeIncludesYourPrivateAccounts() throws Exception {
        String memberOwn = report(asTheMember(), "me");
        // 40.00 on the shared card plus 25.00 from the private account; the move out of the
        // private account to the admin's checking is a transfer, not spending.
        assertThat(spending(memberOwn)).isEqualTo("65.00");
        assertThat(merchantKeys(memberOwn)).containsExactlyInAnyOrder("BISTRO", "SECRET SHOP");
        // Net worth follows the switch: the card and the private account, never the checking.
        assertThat((String) JsonPath.read(memberOwn, "$.netWorth.points[0].total"))
                .isEqualTo("7300.00");
        assertThat(
                        (String)
                                JsonPath.read(
                                        report(asTheMember(), null), "$.netWorth.points[0].total"))
                .isEqualTo("1300.00");

        // The drill-down and the CSV follow it too.
        String drill =
                body(
                        get("/api/v1/reports/transactions")
                                .param("range", RANGE)
                                .param("scope", "me")
                                .param("flow", "spending")
                                .with(asTheMember()));
        assertThat((List<String>) JsonPath.read(drill, "$.items[*].accountId"))
                .containsExactlyInAnyOrder(memberCard.toString(), memberPrivate.toString());
        mvc.perform(
                        get("/api/v1/reports/spending.csv")
                                .param("range", RANGE)
                                .param("scope", "me")
                                .with(asTheMember()))
                .andExpect(status().isOk())
                .andExpect(content().string(containsString("Secret Shop")));
        String merchants =
                body(
                        get("/api/v1/reports/merchants")
                                .param("q", "secret")
                                .param("scope", "me")
                                .with(asTheMember()));
        assertThat((List<String>) JsonPath.read(merchants, "$[*].merchantKey"))
                .containsExactly("SECRET SHOP");
    }

    @Test
    void householdViewNeverIncludesPrivateRows() throws Exception {
        for (RequestPostProcessor who : List.of(asTheAdmin(), asTheMember())) {
            String household = report(who, "household");
            assertThat(spending(household)).isEqualTo("140.00");
            assertThat(merchantKeys(household)).doesNotContain("SECRET SHOP");

            String drill =
                    body(get("/api/v1/reports/transactions").param("range", RANGE).with(who));
            assertThat((List<String>) JsonPath.read(drill, "$.items[*].accountId"))
                    .doesNotContain(memberPrivate.toString());

            String merchants = body(get("/api/v1/reports/merchants").with(who));
            assertThat((List<String>) JsonPath.read(merchants, "$[*].merchantKey"))
                    .containsExactlyInAnyOrder("SAFEWAY", "BISTRO");

            mvc.perform(get("/api/v1/reports/spending.csv").param("range", RANGE).with(who))
                    .andExpect(status().isOk())
                    .andExpect(content().string(not(containsString("Secret Shop"))));
        }
        // The admin's Just me never reaches the member's private account either.
        String adminOwn = report(asTheAdmin(), "me");
        assertThat(merchantKeys(adminOwn)).doesNotContain("SECRET SHOP");
        String merchants =
                body(
                        get("/api/v1/reports/merchants")
                                .param("q", "secret")
                                .param("scope", "me")
                                .with(asTheAdmin()));
        assertThat((List<String>) JsonPath.read(merchants, "$")).isEmpty();
    }

    @Test
    void filteringBySomeoneElsesPrivateAccountIsValidationFailed() throws Exception {
        // Someone else's private account, in either view, and someone else's shared account in
        // Just me: the same answer as an account that doesn't exist.
        for (var request :
                List.of(
                        get("/api/v1/reports").param("accountId", memberPrivate.toString()),
                        get("/api/v1/reports")
                                .param("scope", "me")
                                .param("accountId", memberPrivate.toString()),
                        get("/api/v1/reports")
                                .param("scope", "me")
                                .param("accountId", memberCard.toString()),
                        get("/api/v1/reports/transactions")
                                .param("accountId", memberPrivate.toString()),
                        get("/api/v1/reports/transactions/summary")
                                .param("accountId", memberPrivate.toString()),
                        get("/api/v1/reports/spending.csv")
                                .param("accountId", memberPrivate.toString()))) {
            mvc.perform(request.with(asTheAdmin()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("validation_failed"))
                    .andExpect(jsonPath("$.errors[0].field").value("accountId"));
        }
        // The owner may pick their own private account.
        mvc.perform(
                        get("/api/v1/reports")
                                .param("scope", "me")
                                .param("accountId", memberPrivate.toString())
                                .with(asTheMember()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.cashFlow.spending").value("25.00"));
    }

    @Test
    void anUnknownScopeIsValidationFailed() throws Exception {
        for (String path :
                List.of(
                        "/api/v1/reports",
                        "/api/v1/reports/transactions",
                        "/api/v1/reports/transactions/summary",
                        "/api/v1/reports/merchants",
                        "/api/v1/reports/spending.csv",
                        "/api/v1/reports/recaps",
                        "/api/v1/reports/recaps/monthly/2026-10",
                        "/api/v1/reports/recaps/monthly/2026-10.csv",
                        "/api/v1/reports/recaps/yearly/2026",
                        "/api/v1/reports/recaps/yearly/2026.csv")) {
            mvc.perform(get(path).param("scope", "everyone").with(asTheAdmin()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("validation_failed"))
                    .andExpect(jsonPath("$.errors[0].field").value("scope"));
        }
    }

    @Test
    void justMeWithNoAccountsOfYourOwnIsEmpty() throws Exception {
        UUID other = TestOwner.addMember(jdbc, household, "third@example.com", "Third");

        String own = report(asMember(other, "third@example.com"), "me");

        assertThat(spending(own)).isEqualTo("0.00");
        assertThat(merchantKeys(own)).isEmpty();
        assertThat((List<?>) JsonPath.read(own, "$.netWorth.points")).isEmpty();
    }

    @Test
    void guestCannotAskForJustMe() throws Exception {
        UUID guest = guest();
        RequestPostProcessor asTheGuest = asGuest(guest, GUEST_EMAIL);

        for (String path :
                List.of(
                        "/api/v1/reports",
                        "/api/v1/reports/transactions",
                        "/api/v1/reports/transactions/summary",
                        "/api/v1/reports/merchants",
                        "/api/v1/reports/spending.csv",
                        "/api/v1/reports/recaps",
                        "/api/v1/reports/recaps/monthly/2026-10",
                        "/api/v1/reports/recaps/monthly/2026-10.csv",
                        "/api/v1/reports/recaps/yearly/2026",
                        "/api/v1/reports/recaps/yearly/2026.csv")) {
            mvc.perform(get(path).param("scope", "me").with(asTheGuest))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("validation_failed"))
                    .andExpect(jsonPath("$.errors[0].field").value("scope"));
        }
        // The household view is open to them.
        assertThat(spending(report(asTheGuest, null))).isEqualTo("140.00");
    }

    private UUID guest() {
        UUID id = UUID.randomUUID();
        jdbc.sql("insert into users (id, email, display_name) values (:id, :email, 'Guest')")
                .param("id", id)
                .param("email", GUEST_EMAIL)
                .update();
        new MembershipRepository(jdbc).add(household, id, Role.GUEST);
        users.setCurrentHousehold(id, household);
        return id;
    }

    @Test
    void savedReportsAreSharedAndKeepTheirScope() throws Exception {
        String created =
                mvc.perform(
                                post("/api/v1/reports/saved")
                                        .with(asTheAdmin())
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                "{\"name\":\"Mine\",\"setup\":{\"sections\":"
                                                        + SECTIONS
                                                        + ",\"scope\":\"me\"}}"))
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        String id = JsonPath.read(created, "$.id");

        // The member sees the admin's saved report, and its view.
        mvc.perform(get("/api/v1/reports/saved").with(asTheMember()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.length()").value(1))
                .andExpect(jsonPath("$[0].name").value("Mine"));
        mvc.perform(get("/api/v1/reports/saved/" + id).with(asTheMember()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.setup.scope").value("me"));
        // Names are unique in the household, whoever saved them.
        mvc.perform(
                        post("/api/v1/reports/saved")
                                .with(asTheMember())
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"name\":\"mine\",\"setup\":{\"sections\":"
                                                + SECTIONS
                                                + "}}"))
                .andExpect(status().isConflict());

        // A Just me report filtered to the admin's own account shows the member their own
        // accounts: the admin's account is dropped for them, not shown.
        String filtered =
                mvc.perform(
                                post("/api/v1/reports/saved")
                                        .with(asTheAdmin())
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                "{\"name\":\"Checking\",\"setup\":{\"sections\":"
                                                        + SECTIONS
                                                        + ",\"scope\":\"me\",\"filters\":"
                                                        + "{\"accounts\":[\""
                                                        + adminChecking
                                                        + "\"]}}}"))
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        String filteredId = JsonPath.read(filtered, "$.id");
        mvc.perform(get("/api/v1/reports/saved/" + filteredId).with(asTheMember()))
                .andExpect(jsonPath("$.setup.scope").value("me"))
                .andExpect(jsonPath("$.setup.filters.accounts.length()").value(0))
                .andExpect(jsonPath("$.droppedFilters").value(1));
        mvc.perform(get("/api/v1/reports/saved/" + filteredId).with(asTheAdmin()))
                .andExpect(jsonPath("$.setup.filters.accounts[0]").value(adminChecking.toString()))
                .andExpect(jsonPath("$.droppedFilters").value(0));

        // A Just me report can't be saved with someone else's account.
        mvc.perform(
                        post("/api/v1/reports/saved")
                                .with(asTheAdmin())
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"name\":\"Theirs\",\"setup\":{\"sections\":"
                                                + SECTIONS
                                                + ",\"scope\":\"me\",\"filters\":"
                                                + "{\"accounts\":[\""
                                                + memberCard
                                                + "\"]}}}"))
                .andExpect(status().isBadRequest());
        // Nor with a view that doesn't exist.
        mvc.perform(
                        post("/api/v1/reports/saved")
                                .with(asTheAdmin())
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"name\":\"Odd\",\"setup\":{\"sections\":"
                                                + SECTIONS
                                                + ",\"scope\":\"everyone\"}}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"));

        // A report saved before the switch existed opens as household.
        UUID old = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into saved_reports (id, household_id, name, setup)
                        values (:id, :h, 'Old', cast(:setup as jsonb))
                        """)
                .param("id", old)
                .param("h", household)
                .param("setup", "{\"sections\":" + SECTIONS + "}")
                .update();
        mvc.perform(get("/api/v1/reports/saved/" + old).with(asTheMember()))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.setup.scope").value("household"));
    }

    @Test
    void savedReportsOfAnotherHouseholdStayHidden() throws Exception {
        UUID stranger = TestOwner.createPerson(jdbc, "other@example.com", "Stranger");
        String created =
                mvc.perform(
                                post("/api/v1/reports/saved")
                                        .with(asTheAdmin())
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                "{\"name\":\"Ours\",\"setup\":{\"sections\":"
                                                        + SECTIONS
                                                        + "}}"))
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        String id = JsonPath.read(created, "$.id");

        mvc.perform(get("/api/v1/reports/saved").with(asAdmin(stranger, "other@example.com")))
                .andExpect(jsonPath("$.length()").value(0));
        mvc.perform(get("/api/v1/reports/saved/" + id).with(asAdmin(stranger, "other@example.com")))
                .andExpect(status().isNotFound());
    }

    @Test
    void layoutsStayPerPerson() throws Exception {
        String hidden =
                """
                [{"key":"cash_flow","hidden":true,"view":"table"},
                 {"key":"spending","hidden":false,"view":"bars"},
                 {"key":"income_spending","hidden":false,"view":"chart"},
                 {"key":"net_worth","hidden":false,"view":"chart"}]""";
        mvc.perform(
                        put("/api/v1/reports/layout")
                                .with(asTheAdmin())
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"setup\":{\"sections\":" + hidden + "}}"))
                .andExpect(status().isNoContent());

        mvc.perform(get("/api/v1/reports/layout").with(asTheAdmin()))
                .andExpect(jsonPath("$.setup.sections[0].hidden").value(true));
        mvc.perform(get("/api/v1/reports/layout").with(asTheMember()))
                .andExpect(jsonPath("$.setup.sections[0].key").value("compare"))
                .andExpect(jsonPath("$.setup.sections[0].hidden").value(false))
                .andExpect(jsonPath("$.setup.sections[1].key").value("cash_flow"))
                .andExpect(jsonPath("$.setup.sections[1].hidden").value(false));
    }

    @Test
    void aTagPageNeverShowsSomeoneElsesPrivateSpending() throws Exception {
        UUID tag = tags.create(household, "Everything", "sky");
        List<UUID> all =
                jdbc.sql("select id from transactions where household_id = :h")
                        .param("h", household)
                        .query(UUID.class)
                        .list();
        tags.bulkUpdateTags(household, all, Set.of(tag), Set.of());
        UUID guest = TestOwner.addMember(jdbc, household, GUEST_EMAIL, "Guest");
        new MembershipRepository(jdbc).setRole(household, guest, Role.GUEST);
        String page = "/api/v1/reports/tags/" + tag;

        for (RequestPostProcessor who :
                List.of(asTheAdmin(), asTheMember(), asGuest(guest, GUEST_EMAIL))) {
            mvc.perform(get(page).with(who))
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.sinceFirst.spending").value("140.00"))
                    // The transfer to the shared account is neither spending nor income.
                    .andExpect(jsonPath("$.sinceFirst.income").value("0.00"))
                    .andExpect(content().string(not(containsString("Secret"))));
        }
        mvc.perform(get(page).param("scope", "me").with(asTheAdmin()))
                .andExpect(jsonPath("$.sinceFirst.spending").value("100.00"))
                .andExpect(content().string(not(containsString("Secret"))));
        mvc.perform(get(page).param("scope", "me").with(asTheMember()))
                .andExpect(jsonPath("$.sinceFirst.spending").value("65.00"));
        mvc.perform(get(page).param("scope", "me").with(asGuest(guest, GUEST_EMAIL)))
                .andExpect(status().isBadRequest());
        mvc.perform(get(page + ".csv").with(asTheAdmin()))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith("text/csv"))
                .andExpect(content().string(containsString("month,2026-10,2026-10,140.00")))
                .andExpect(content().string(not(containsString("Secret"))));
    }

    @Test
    void aRecapNeverShowsSomeoneElsesPrivateMoney() throws Exception {
        UUID guest = guest();
        String month = "/api/v1/reports/recaps/monthly/2026-10";
        String year = "/api/v1/reports/recaps/yearly/2026";
        for (RequestPostProcessor who :
                List.of(asTheAdmin(), asTheMember(), asGuest(guest, GUEST_EMAIL))) {
            for (String path : List.of(month, year)) {
                mvc.perform(get(path).with(who))
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.summary.spending").value("140.00"))
                        .andExpect(jsonPath("$.netWorth.endTotal").value("1300.00"))
                        .andExpect(content().string(not(containsString("Secret"))));
                mvc.perform(get(path + ".csv").with(who))
                        .andExpect(status().isOk())
                        .andExpect(content().string(not(containsString("Secret"))));
            }
        }
        mvc.perform(get(month).param("scope", "me").with(asTheAdmin()))
                .andExpect(jsonPath("$.summary.spending").value("100.00"))
                .andExpect(content().string(not(containsString("Secret"))));
        mvc.perform(get(month).param("scope", "me").with(asTheMember()))
                .andExpect(jsonPath("$.summary.spending").value("65.00"))
                .andExpect(content().string(containsString("Secret Shop")));
    }
}
