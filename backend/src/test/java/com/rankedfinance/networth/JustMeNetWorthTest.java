package com.rankedfinance.networth;

import static com.rankedfinance.TestOwner.asAdmin;
import static com.rankedfinance.TestOwner.asGuest;
import static com.rankedfinance.TestOwner.asMember;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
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
import com.rankedfinance.common.Visibility;
import com.rankedfinance.user.MembershipRepository;
import com.rankedfinance.user.Role;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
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
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * Home's Just me view (households follow-ups): {@code scope=me} counts the accounts the viewer
 * owns, their private ones included, in the total, groups, history and sparklines; the household
 * view stays shared-only.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, FixedClock.class})
class JustMeNetWorthTest {

    private static final String MEMBER_EMAIL = "member@example.com";
    private static final String GUEST_EMAIL = "guest@example.com";
    private static final LocalDate SNAPSHOT_DAY = LocalDate.of(2026, 11, 1);
    private static final List<String> PATHS =
            List.of(
                    "/api/v1/net-worth",
                    "/api/v1/net-worth/history",
                    "/api/v1/net-worth/sparklines");

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired UserRepository users;
    @Autowired AccountRepository accounts;

    UUID admin;
    UUID household;
    UUID member;

    /** The admin's shared checking, the member's shared savings and private savings. */
    UUID adminChecking;

    UUID memberSavings;
    UUID memberPrivate;

    @BeforeEach
    void setUp() {
        admin = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, admin);
        TestHousehold.enter(household);
        member = TestOwner.addMember(jdbc, household, MEMBER_EMAIL, "Member");
        adminChecking = account(admin, "Checking", Visibility.SHARED, "1000.00");
        memberSavings = account(member, "Savings", Visibility.SHARED, "300.00");
        memberPrivate = account(member, "Secret savings", Visibility.PRIVATE, "7000.00");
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
        accounts.upsertSnapshot(household, id, SNAPSHOT_DAY, new BigDecimal(balance));
        return id;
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

    private String netWorth(RequestPostProcessor who, String scope) throws Exception {
        var request = get("/api/v1/net-worth").with(who);
        return body(scope == null ? request : request.param("scope", scope));
    }

    private String history(RequestPostProcessor who, String scope) throws Exception {
        var request = get("/api/v1/net-worth/history").param("range", "30d").with(who);
        return body(scope == null ? request : request.param("scope", scope));
    }

    private String sparklines(RequestPostProcessor who, String scope) throws Exception {
        var request = get("/api/v1/net-worth/sparklines").with(who);
        return body(scope == null ? request : request.param("scope", scope));
    }

    private static List<String> listedIds(String netWorth) {
        return JsonPath.read(netWorth, "$.groups[*].accounts[*].id");
    }

    private static String historyOn(String history, LocalDate date) {
        List<String> values = JsonPath.read(history, "$.points[?(@.date == '" + date + "')].value");
        return values.isEmpty() ? null : values.get(0);
    }

    private static String lastPoint(String history) {
        return JsonPath.read(history, "$.points[-1].value");
    }

    private static String cashSparklineToday(String sparklines) {
        List<String> values = JsonPath.read(sparklines, "$.groups[?(@.key == 'cash')].points[-1]");
        return values.isEmpty() ? null : values.get(0);
    }

    @Test
    void justMeNetWorthIncludesMyPrivateAccounts() throws Exception {
        String own = netWorth(asTheMember(), "me");

        assertThat((String) JsonPath.read(own, "$.total")).isEqualTo("7300.00");
        assertThat((List<String>) JsonPath.read(own, "$.groups[?(@.key == 'cash')].total"))
                .containsExactly("7300.00");
        assertThat(listedIds(own))
                .containsExactlyInAnyOrder(memberSavings.toString(), memberPrivate.toString());
        assertThat(
                        (List<Boolean>)
                                JsonPath.read(
                                        own,
                                        "$.groups[*].accounts[?(@.id == '"
                                                + memberPrivate
                                                + "')].inNetWorth"))
                .containsExactly(true);

        String history = history(asTheMember(), "me");
        assertThat(historyOn(history, SNAPSHOT_DAY)).isEqualTo("7300.00");
        assertThat(lastPoint(history)).isEqualTo("7300.00");

        String lines = sparklines(asTheMember(), "me");
        assertThat((List<String>) JsonPath.read(lines, "$.accounts[*].accountId"))
                .containsExactlyInAnyOrder(memberSavings.toString(), memberPrivate.toString());
        assertThat(cashSparklineToday(lines)).isEqualTo("7300.00");
    }

    @Test
    void justMeHomeEquitySubtractsMyPrivateLoan() throws Exception {
        UUID home = account(member, "Cabin", Visibility.PRIVATE, "200000.00");
        UUID loan = account(member, "Cabin loan", Visibility.PRIVATE, "150000.00");
        jdbc.sql("update accounts set kind = 'debt', debt_type = 'mortgage' where id = :id")
                .param("id", loan)
                .update();
        jdbc.sql("update accounts set kind = 'property', linked_loan_id = :loan where id = :id")
                .param("loan", loan)
                .param("id", home)
                .update();

        String own = netWorth(asTheMember(), "me");

        // In Just me the private loan counts, so it's owed against the home.
        assertThat(
                        (List<String>)
                                JsonPath.read(
                                        own,
                                        "$.groups[*].accounts[?(@.id == '" + home + "')].equity"))
                .containsExactly("50000.00");
        assertThat((String) JsonPath.read(own, "$.total")).isEqualTo("57300.00");
    }

    @Test
    void justMeExcludesOthersAccounts() throws Exception {
        String own = netWorth(asTheAdmin(), "me");

        assertThat((String) JsonPath.read(own, "$.total")).isEqualTo("1000.00");
        assertThat(listedIds(own)).containsExactly(adminChecking.toString());
        assertThat(lastPoint(history(asTheAdmin(), "me"))).isEqualTo("1000.00");
        assertThat(historyOn(history(asTheAdmin(), "me"), SNAPSHOT_DAY)).isEqualTo("1000.00");
        String lines = sparklines(asTheAdmin(), "me");
        assertThat((List<String>) JsonPath.read(lines, "$.accounts[*].accountId"))
                .containsExactly(adminChecking.toString());
        assertThat(cashSparklineToday(lines)).isEqualTo("1000.00");

        // Someone who owns nothing has nothing in Just me, not the household's accounts.
        UUID third = TestOwner.addMember(jdbc, household, "third@example.com", "Third");
        RequestPostProcessor asThird = asMember(third, "third@example.com");
        assertThat((String) JsonPath.read(netWorth(asThird, "me"), "$.total")).isEqualTo("0.00");
        assertThat(listedIds(netWorth(asThird, "me"))).isEmpty();
        assertThat(historyOn(history(asThird, "me"), SNAPSHOT_DAY)).isNull();
        assertThat((List<?>) JsonPath.read(sparklines(asThird, "me"), "$.groups")).isEmpty();
    }

    @Test
    void householdNetWorthUnchanged() throws Exception {
        for (String scope : java.util.Arrays.asList(null, "household")) {
            String shared = netWorth(asTheMember(), scope);
            assertThat((String) JsonPath.read(shared, "$.total")).isEqualTo("1300.00");
            // The member still sees their private account in the household view, not counted.
            assertThat(listedIds(shared))
                    .containsExactlyInAnyOrder(
                            adminChecking.toString(),
                            memberSavings.toString(),
                            memberPrivate.toString());
            assertThat(
                            (List<String>)
                                    JsonPath.read(
                                            shared,
                                            "$.groups[*].accounts[?(@.id == '"
                                                    + memberPrivate
                                                    + "')].notCountedReason"))
                    .containsExactly("private");

            String history = history(asTheMember(), scope);
            assertThat(historyOn(history, SNAPSHOT_DAY)).isEqualTo("1300.00");
            assertThat(lastPoint(history)).isEqualTo("1300.00");
            assertThat(cashSparklineToday(sparklines(asTheMember(), scope))).isEqualTo("1300.00");
        }
    }

    @Test
    void guestCannotAskForJustMeNetWorth() throws Exception {
        RequestPostProcessor asTheGuest = asGuest(guest(), GUEST_EMAIL);

        for (String path : PATHS) {
            mvc.perform(get(path).param("range", "30d").param("scope", "me").with(asTheGuest))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("validation_failed"))
                    .andExpect(jsonPath("$.errors[0].field").value("scope"));
        }
        // The household view is open to them.
        assertThat((String) JsonPath.read(netWorth(asTheGuest, null), "$.total"))
                .isEqualTo("1300.00");
    }

    @Test
    void anUnknownScopeIsValidationFailed() throws Exception {
        for (String path : PATHS) {
            mvc.perform(
                            get(path)
                                    .param("range", "30d")
                                    .param("scope", "everyone")
                                    .with(asTheAdmin()))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("validation_failed"))
                    .andExpect(jsonPath("$.errors[0].field").value("scope"));
        }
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
}
