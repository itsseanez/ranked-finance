package com.rankedfinance.plan;

import static com.rankedfinance.TestOwner.asAdmin;
import static com.rankedfinance.TestOwner.asGuest;
import static com.rankedfinance.TestOwner.asMember;
import static com.rankedfinance.plan.IncomeSourceBuilder.source;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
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
import com.rankedfinance.user.MembershipRepository;
import com.rankedfinance.user.Role;
import java.time.LocalDate;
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
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, FixedClock.class})
class IncomeSourceControllerTest {

    static final String BASE = "/api/v1/plan/income-sources";

    /** The household's date under FixedClock (New York). */
    static final LocalDate TODAY = LocalDate.of(2026, 11, 27);

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired AccountRepository accounts;
    @Autowired IncomeSourceRepository sources;
    @Autowired MembershipRepository memberships;

    UUID ownerId;
    UUID household;
    RequestPostProcessor admin;

    @BeforeEach
    void setUp() {
        ownerId = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, ownerId);
        admin = asAdmin(ownerId, TestOwner.EMAIL);
        TestHousehold.enter(household);
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private ResultActions send(
            RequestPostProcessor who, MockHttpServletRequestBuilder request, String json)
            throws Exception {
        return mvc.perform(
                request.with(who)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String json)
            throws Exception {
        return send(admin, request, json);
    }

    private ResultActions list() throws Exception {
        return mvc.perform(get(BASE).with(admin)).andExpect(status().isOk());
    }

    private UUID account(String name, AccountKind kind, String visibility) {
        return accounts.insertManual(
                household,
                ownerId,
                new NewManualAccount(
                        name,
                        null,
                        null,
                        kind,
                        "USD",
                        null,
                        null,
                        UpdateReminder.MONTHLY,
                        kind == AccountKind.DEBT ? DebtType.CARD : null,
                        visibility));
    }

    private void paid(UUID account, LocalDate date, String amount) {
        jdbc.sql(
                        """
                        insert into transactions
                            (id, household_id, account_id, date, amount, currency, pending,
                             description, merchant, merchant_key, category_id)
                        select gen_random_uuid(), :household, :account, :date, :amount::numeric,
                               'USD', false, 'ACME DIRECT DEP', 'Acme', 'ACME', c.id
                        from categories c where c.key = 'income.paycheck'
                        """)
                .param("household", household)
                .param("account", account)
                .param("date", date)
                .param("amount", amount)
                .update();
    }

    /** A valid source with {@code extra} members added, which win over the ones before them. */
    private static String body(String extra) {
        return """
               {"name":"Pay","type":"salary","schedule":"biweekly","plannedAmount":"2000"%s}
               """
                .formatted(extra.isEmpty() ? "" : "," + extra);
    }

    // --- who may ---

    @Test
    void unauthenticatedIs401() throws Exception {
        mvc.perform(get(BASE)).andExpect(status().isUnauthorized());
        mvc.perform(
                        post(BASE)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(body("")))
                .andExpect(status().isUnauthorized());
        mvc.perform(delete(BASE + "/" + UUID.randomUUID()).with(csrf()))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void aGuestReadsButNeverWrites() throws Exception {
        UUID guestId = TestOwner.addMember(jdbc, household, "guest@example.com", "Guest");
        memberships.setRole(household, guestId, Role.GUEST);
        RequestPostProcessor guest = asGuest(guestId, "guest@example.com");
        UUID id = sources.insert(household, source().details());

        mvc.perform(get(BASE).with(guest))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.sources[0].name").value("Pay"));
        send(guest, post(BASE), body("")).andExpect(status().isForbidden());
        send(guest, patch(BASE + "/" + id), "{\"name\":\"X\"}").andExpect(status().isForbidden());
        send(guest, delete(BASE + "/" + id), "").andExpect(status().isForbidden());
        send(guest, post(BASE + "/proposals/dismiss"), "{\"matchKey\":\"a:ACME\"}")
                .andExpect(status().isForbidden());
        assertThat(sources.list(household)).hasSize(1);
        assertThat(sources.dismissedMatchKeys(household)).isEmpty();
    }

    @Test
    void aMemberMayWrite() throws Exception {
        UUID memberId = TestOwner.addMember(jdbc, household, "sam@example.com", "Sam");
        RequestPostProcessor member = asMember(memberId, "sam@example.com");

        send(member, post(BASE), body("\"earnerUserId\":\"%s\"".formatted(memberId)))
                .andExpect(status().isCreated());

        list().andExpect(jsonPath("$.sources[0].earnerName").value("Sam"));
    }

    @Test
    void anotherHouseholdsSourceIsNotFound() throws Exception {
        UUID id = sources.insert(household, source().details());
        UUID other = TestOwner.createPerson(jdbc, "other@example.com", "Other");
        RequestPostProcessor stranger = asAdmin(other, "other@example.com");

        send(stranger, patch(BASE + "/" + id), "{\"name\":\"X\"}").andExpect(status().isNotFound());
        send(stranger, delete(BASE + "/" + id), "").andExpect(status().isNotFound());
        mvc.perform(get(BASE).with(stranger)).andExpect(jsonPath("$.sources.length()").value(0));
        assertThat(sources.find(household, id).orElseThrow().name()).isEqualTo("Pay");
    }

    // --- create, change, delete ---

    @Test
    void createListChangeAndDelete() throws Exception {
        UUID checking = account("Checking", AccountKind.CASH, "shared");

        String created =
                send(
                                post(BASE),
                                """
                                {"name":"  Bar  ","type":"tips","schedule":"weekly",
                                 "plannedAmount":"600","rangeLow":"520","rangeHigh":"980.5",
                                 "extraShiftAmount":"125","accountId":"%s","earnerUserId":"%s",
                                 "matchMerchantKey":" acme "}
                                """
                                        .formatted(checking, ownerId))
                        .andExpect(status().isCreated())
                        .andExpect(jsonPath("$.id").exists())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        UUID id = sources.list(household).getFirst().id();
        assertThat(created).contains(id.toString());

        list().andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.steadyMonthly").value("2400.00"))
                .andExpect(jsonPath("$.sources[0].name").value("Bar"))
                .andExpect(jsonPath("$.sources[0].type").value("tips"))
                .andExpect(jsonPath("$.sources[0].schedule").value("weekly"))
                .andExpect(jsonPath("$.sources[0].plannedAmount").value("600.00"))
                .andExpect(jsonPath("$.sources[0].monthlyAmount").value("2400.00"))
                .andExpect(jsonPath("$.sources[0].rangeLow").value("520.00"))
                .andExpect(jsonPath("$.sources[0].rangeHigh").value("980.50"))
                .andExpect(jsonPath("$.sources[0].extraShiftAmount").value("125.00"))
                .andExpect(jsonPath("$.sources[0].shiftPay").value("125.00"))
                .andExpect(jsonPath("$.sources[0].shiftPayEstimated").value(false))
                .andExpect(jsonPath("$.sources[0].accountId").value(checking.toString()))
                .andExpect(jsonPath("$.sources[0].accountName").value("Checking"))
                .andExpect(jsonPath("$.sources[0].earnerName").value("Owner"))
                .andExpect(jsonPath("$.sources[0].matchMerchantKey").value("ACME"))
                .andExpect(jsonPath("$.sources[0].active").value(true));

        // Only what is sent changes.
        send(patch(BASE + "/" + id), "{\"plannedAmount\":\"650.25\",\"schedule\":\"biweekly\"}")
                .andExpect(status().isNoContent());
        IncomeSource changed = sources.find(household, id).orElseThrow();
        assertThat(changed.plannedAmount()).isEqualTo("650.25");
        assertThat(changed.schedule()).isEqualTo(PaySchedule.BIWEEKLY);
        assertThat(changed.name()).isEqualTo("Bar");
        assertThat(changed.accountId()).isEqualTo(checking);
        assertThat(changed.details().rangeLow()).isEqualTo("520.00");

        send(
                        patch(BASE + "/" + id),
                        """
                        {"clearRange":true,"clearExtraShiftAmount":true,"clearAccount":true,
                         "clearEarner":true,"matchMerchantKey":"","active":false}
                        """)
                .andExpect(status().isNoContent());
        assertThat(sources.find(household, id).orElseThrow().details())
                .isEqualTo(
                        source().name("Bar")
                                .pays(IncomeType.TIPS, PaySchedule.BIWEEKLY, "650.25")
                                .inactive()
                                .details());
        list().andExpect(jsonPath("$.steadyMonthly").value("0.00"))
                .andExpect(jsonPath("$.sources[0].shiftPay").value("65.00"))
                .andExpect(jsonPath("$.sources[0].shiftPayEstimated").value(true));

        send(delete(BASE + "/" + id), "").andExpect(status().isNoContent());
        send(delete(BASE + "/" + id), "")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not_found"));
        send(patch(BASE + "/" + id), "{\"name\":\"X\"}").andExpect(status().isNotFound());
    }

    @Test
    void perDiemClearsExtraShiftAmountAndGigHasNoEstimate() throws Exception {
        send(
                        post(BASE),
                        """
                        {"name":"Site","type":"per_diem","schedule":"biweekly",
                         "plannedAmount":"900","extraShiftAmount":"200"}
                        """)
                .andExpect(status().isCreated());
        send(
                        post(BASE),
                        """
                        {"name":"Rideshare","type":"gig","schedule":"weekly",
                         "plannedAmount":"500"}
                        """)
                .andExpect(status().isCreated());

        list().andExpect(jsonPath("$.sources[0].type").value("per_diem"))
                .andExpect(jsonPath("$.sources[0].extraShiftAmount").value((Object) null))
                .andExpect(jsonPath("$.sources[0].shiftPay").value((Object) null))
                .andExpect(jsonPath("$.sources[0].shiftPayEstimated").value(false))
                .andExpect(jsonPath("$.sources[1].type").value("gig"))
                .andExpect(jsonPath("$.sources[1].extraShiftAmount").value((Object) null))
                .andExpect(jsonPath("$.sources[1].shiftPay").value((Object) null))
                .andExpect(jsonPath("$.sources[1].shiftPayEstimated").value(false));

        UUID gigId = sources.list(household).get(1).id();
        send(patch(BASE + "/" + gigId), "{\"extraShiftAmount\":\"95\"}")
                .andExpect(status().isNoContent());
        send(patch(BASE + "/" + gigId), "{\"type\":\"per_diem\"}")
                .andExpect(status().isNoContent());
        assertThat(sources.find(household, gigId).orElseThrow().extraShiftAmount()).isNull();
    }

    private void refused(String json, String field) throws Exception {
        send(post(BASE), json)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value(field));
    }

    @Test
    void invalidFieldsAreNamed() throws Exception {
        refused(body("\"name\":\"  \""), "name");
        refused(body("\"name\":\"%s\"".formatted("x".repeat(81))), "name");
        refused(body("\"name\":\"a\\u0000b\""), "name");
        refused(body("\"type\":\"wages\""), "type");
        refused(body("\"type\":null"), "type");
        refused(body("\"schedule\":\"daily\""), "schedule");
        for (String amount : new String[] {"0", "-5", "1.005", "abc", "", "1000000000000"}) {
            refused(body("\"plannedAmount\":\"%s\"".formatted(amount)), "plannedAmount");
        }
        refused(body("\"plannedAmount\":null"), "plannedAmount");
        refused(body("\"rangeLow\":\"-1\""), "rangeLow");
        refused(body("\"rangeHigh\":\"lots\""), "rangeHigh");
        refused(body("\"rangeLow\":\"10\",\"rangeHigh\":\"9.99\""), "rangeLow");
        refused(body("\"extraShiftAmount\":\"0\""), "extraShiftAmount");
        refused(body("\"matchMerchantKey\":\"%s\"".formatted("x".repeat(121))), "matchMerchantKey");
        assertThat(sources.list(household)).isEmpty();
    }

    @Test
    void aChangeIsCheckedAgainstWhatStays() throws Exception {
        UUID id = sources.insert(household, source().details());
        send(patch(BASE + "/" + id), "{\"rangeLow\":\"100\",\"rangeHigh\":\"200\"}")
                .andExpect(status().isNoContent());

        send(patch(BASE + "/" + id), "{\"rangeLow\":\"201\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("rangeLow"));
    }

    @Test
    void theAccountMustBeAnOpenSharedOneThatHoldsMoney() throws Exception {
        UUID closed = account("Old", AccountKind.CASH, "shared");
        accounts.setClosedOn(household, closed, TODAY.minusDays(3));
        UUID memberId = TestOwner.addMember(jdbc, household, "sam@example.com", "Sam");
        UUID theirs =
                accounts.insertManual(
                        household,
                        memberId,
                        new NewManualAccount(
                                "Sam's",
                                null,
                                null,
                                AccountKind.CASH,
                                "USD",
                                null,
                                null,
                                UpdateReminder.MONTHLY,
                                null,
                                "private"));
        for (UUID account :
                new UUID[] {
                    closed,
                    theirs,
                    account("Mine", AccountKind.CASH, "private"),
                    account("Card", AccountKind.DEBT, "shared"),
                    UUID.randomUUID()
                }) {
            refused(body("\"accountId\":\"%s\"".formatted(account)), "accountId");
        }
    }

    @Test
    void theEarnerMustBeInTheHousehold() throws Exception {
        UUID stranger = TestOwner.createPerson(jdbc, "other@example.com", "Other");

        refused(body("\"earnerUserId\":\"%s\"".formatted(stranger)), "earnerUserId");
        refused(body("\"earnerUserId\":\"%s\"".formatted(UUID.randomUUID())), "earnerUserId");
    }

    @Test
    void aClosedAccountOrAFormerMemberDoesNotBlockARename() throws Exception {
        UUID checking = account("Checking", AccountKind.CASH, "shared");
        UUID sam = TestOwner.addMember(jdbc, household, "sam@example.com", "Sam");
        String links = "\"accountId\":\"%s\",\"earnerUserId\":\"%s\"".formatted(checking, sam);
        send(post(BASE), body(links)).andExpect(status().isCreated());
        UUID id = sources.list(household).getFirst().id();
        accounts.setClosedOn(household, checking, TODAY);
        memberships.remove(household, sam);

        send(patch(BASE + "/" + id), "{\"name\":\"Old job\"," + links + "}")
                .andExpect(status().isNoContent());

        // Someone who left has no name here, though the source still knows whose pay it was.
        list().andExpect(jsonPath("$.sources[0].name").value("Old job"))
                .andExpect(jsonPath("$.sources[0].accountName").value("Checking"))
                .andExpect(jsonPath("$.sources[0].earnerUserId").value(sam.toString()))
                .andExpect(jsonPath("$.sources[0].earnerName").doesNotExist());
    }

    // --- proposals ---

    @Test
    void recentDepositsAreProposedUntilConfirmedOrDismissed() throws Exception {
        UUID checking = account("Checking", AccountKind.CASH, "shared");
        paid(checking, LocalDate.of(2026, 11, 13), "2000.00");
        paid(checking, LocalDate.of(2026, 11, 27), "2000.00");
        String matchKey = checking + ":ACME";

        list().andExpect(jsonPath("$.sources.length()").value(0))
                .andExpect(jsonPath("$.steadyMonthly").value("0.00"))
                .andExpect(jsonPath("$.proposals.length()").value(1))
                .andExpect(jsonPath("$.proposals[0].matchKey").value(matchKey))
                .andExpect(jsonPath("$.proposals[0].merchantKey").value("ACME"))
                .andExpect(jsonPath("$.proposals[0].suggestedName").value("Acme"))
                .andExpect(jsonPath("$.proposals[0].accountName").value("Checking"))
                .andExpect(jsonPath("$.proposals[0].type").value("salary"))
                .andExpect(jsonPath("$.proposals[0].schedule").value("biweekly"))
                .andExpect(jsonPath("$.proposals[0].suggestedPlannedAmount").value("2000.00"))
                .andExpect(jsonPath("$.proposals[0].averageAmount").value("2000.00"))
                .andExpect(jsonPath("$.proposals[0].depositCount").value(2))
                .andExpect(jsonPath("$.proposals[0].lastDepositDate").value("2026-11-27"));

        String dismissal = "{\"matchKey\":\"%s\"}".formatted(matchKey);
        send(post(BASE + "/proposals/dismiss"), dismissal).andExpect(status().isNoContent());
        send(post(BASE + "/proposals/dismiss"), dismissal).andExpect(status().isNoContent());
        list().andExpect(jsonPath("$.proposals.length()").value(0));

        // Entering it after all takes back the dismissal, and covers the deposits itself.
        send(
                        post(BASE),
                        body(
                                "\"accountId\":\"%s\",\"matchMerchantKey\":\"ACME\""
                                        .formatted(checking)))
                .andExpect(status().isCreated());
        assertThat(sources.dismissedMatchKeys(household)).isEmpty();
        list().andExpect(jsonPath("$.proposals.length()").value(0));

        send(delete(BASE + "/" + sources.list(household).getFirst().id()), "")
                .andExpect(status().isNoContent());
        list().andExpect(jsonPath("$.proposals.length()").value(1));
    }

    @Test
    void onlySixteenWeeksOfDepositsAreRead() throws Exception {
        UUID checking = account("Checking", AccountKind.CASH, "shared");
        paid(checking, TODAY, "2000.00");
        paid(checking, TODAY.minusDays(112), "2000.00");
        list().andExpect(jsonPath("$.proposals.length()").value(0));

        paid(checking, TODAY.minusDays(111), "2000.00");
        list().andExpect(jsonPath("$.proposals[0].depositCount").value(2));
    }

    @Test
    void depositsIntoAnAccountASourceCantUseAreNotProposed() throws Exception {
        UUID closed = account("Old", AccountKind.CASH, "shared");
        UUID secret = account("Mine", AccountKind.CASH, "private");
        for (UUID account : new UUID[] {closed, secret}) {
            paid(account, TODAY.minusDays(20), "2000.00");
            paid(account, TODAY.minusDays(6), "2000.00");
        }
        accounts.setClosedOn(household, closed, TODAY.minusDays(1));

        list().andExpect(jsonPath("$.proposals.length()").value(0));
    }

    @Test
    void aDismissalNeedsAKey() throws Exception {
        for (String json :
                new String[] {
                    "{}",
                    "{\"matchKey\":\"  \"}",
                    "{\"matchKey\":\"a\\u0000\"}",
                    "{\"matchKey\":\"%s\"}".formatted("x".repeat(201))
                }) {
            send(post(BASE + "/proposals/dismiss"), json)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("matchKey"));
        }
    }
}
