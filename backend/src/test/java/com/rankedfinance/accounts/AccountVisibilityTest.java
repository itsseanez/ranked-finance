package com.rankedfinance.accounts;

import static com.rankedfinance.TestOwner.asAdmin;
import static com.rankedfinance.TestOwner.asMember;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.rankedfinance.FixedClock;
import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import java.util.List;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;

/**
 * One rule decides which accounts a person sees: the household's shared accounts plus their own
 * private ones. Household totals count shared accounts only. A private account never reaches anyone
 * else, admins included, through any read or write path: those answer 404, as for an account that
 * doesn't exist.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, FixedClock.class})
class AccountVisibilityTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired AccountRepository accounts;
    @Autowired com.rankedfinance.sync.ConnectionRepository connections;

    UUID admin;
    UUID household;
    UUID member;
    RequestPostProcessor asAdmin;
    RequestPostProcessor asMember;

    @BeforeEach
    void createHousehold() {
        admin = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, admin);
        TestHousehold.enter(household);
        member = TestOwner.addMember(jdbc, household, "member@example.com", "Sam");
        asAdmin = asAdmin(admin, TestOwner.EMAIL);
        asMember = asMember(member, "member@example.com");
    }

    @AfterEach
    void deleteEverything() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private UUID create(RequestPostProcessor who, String name, String balance, String visibility)
            throws Exception {
        String extra = visibility == null ? "" : ",\"visibility\":\"" + visibility + "\"";
        String body =
                mvc.perform(
                                post("/api/v1/accounts/manual")
                                        .with(who)
                                        .with(csrf())
                                        .contentType(MediaType.APPLICATION_JSON)
                                        .content(
                                                """
                                                {"name":"%s","kind":"cash","balance":"%s"%s}
                                                """
                                                        .formatted(name, balance, extra)))
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return UUID.fromString(JsonPath.<String>read(body, "$.id"));
    }

    private List<String> listedIds(RequestPostProcessor who) throws Exception {
        String body =
                mvc.perform(get("/api/v1/accounts").with(who))
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return JsonPath.read(body, "$[*].id");
    }

    @Test
    void aPrivateAccountIsListedOnlyForItsOwner() throws Exception {
        UUID shared = create(asAdmin, "Joint", "100.00", null);
        UUID mine = create(asMember, "Mine", "50.00", "private");

        assertThat(listedIds(asMember))
                .containsExactlyInAnyOrder(shared.toString(), mine.toString());
        // The admin sees the household's shared accounts, and not the member's private one.
        assertThat(listedIds(asAdmin)).containsExactly(shared.toString());

        mvc.perform(get("/api/v1/accounts/" + mine).with(asMember))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.visibility").value("private"))
                .andExpect(jsonPath("$.ownedByYou").value(true))
                .andExpect(jsonPath("$.inNetWorth").value(false))
                .andExpect(jsonPath("$.notCountedReason").value("private"));
        // The owner's accounts panel shows it in its group, not counted.
        mvc.perform(get("/api/v1/net-worth").with(asMember))
                .andExpect(
                        jsonPath("$.groups[?(@.key == 'cash')].accounts[*].id")
                                .value(org.hamcrest.Matchers.hasItem(mine.toString())));
        mvc.perform(get("/api/v1/net-worth").with(asAdmin))
                .andExpect(
                        jsonPath("$.groups[?(@.key == 'cash')].accounts[*].id")
                                .value(
                                        org.hamcrest.Matchers.not(
                                                org.hamcrest.Matchers.hasItem(mine.toString()))));
        String sparklines =
                mvc.perform(get("/api/v1/net-worth/sparklines").with(asAdmin))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        assertThat(sparklines).doesNotContain(mine.toString());
    }

    @Test
    void accountDetailOfSomeoneElsesPrivateAccountIs404() throws Exception {
        UUID mine = create(asMember, "Mine", "50.00", "private");

        mvc.perform(get("/api/v1/accounts/" + mine).with(asAdmin)).andExpect(status().isNotFound());
        // Every write on it answers the same, so nothing tells the admin it exists.
        mvc.perform(
                        patch("/api/v1/accounts/" + mine)
                                .with(asAdmin)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"Renamed\",\"hidden\":true}"))
                .andExpect(status().isNotFound());
        mvc.perform(
                        put("/api/v1/accounts/" + mine + "/balance")
                                .with(asAdmin)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"balance\":\"1.00\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(
                        post("/api/v1/accounts/" + mine + "/close")
                                .with(asAdmin)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"closedOn\":\"2026-11-01\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(delete("/api/v1/accounts/" + mine).with(asAdmin).with(csrf()))
                .andExpect(status().isNotFound());

        mvc.perform(get("/api/v1/accounts/" + mine).with(asMember))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Mine"))
                .andExpect(jsonPath("$.hidden").value(false))
                .andExpect(jsonPath("$.balance").value("50.00"))
                .andExpect(jsonPath("$.closedOn").doesNotExist());
    }

    @Test
    void sharedAccountsCanBeChangedByAnyMember() throws Exception {
        UUID joint = create(asAdmin, "Joint", "100.00", null);

        mvc.perform(
                        patch("/api/v1/accounts/" + joint)
                                .with(asMember)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"Our joint\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Our joint"))
                .andExpect(jsonPath("$.ownedByYou").value(false));
    }

    @Test
    void netWorthIgnoresPrivateAccounts() throws Exception {
        create(asAdmin, "Joint", "100.00", null);
        create(asMember, "Mine", "50.00", "private");

        // The same household total for everyone, the private account's owner included.
        mvc.perform(get("/api/v1/net-worth").with(asMember))
                .andExpect(jsonPath("$.total").value("100.00"));
        mvc.perform(get("/api/v1/net-worth").with(asAdmin))
                .andExpect(jsonPath("$.total").value("100.00"));
        mvc.perform(get("/api/v1/net-worth/history").param("range", "30d").with(asMember))
                .andExpect(jsonPath("$.points[-1].value").value("100.00"));
    }

    @Test
    void accountsOfAnotherHouseholdAreNotVisible() throws Exception {
        UUID joint = create(asAdmin, "Joint", "100.00", null);
        UUID stranger = TestOwner.createPerson(jdbc, "stranger@example.com", "Alex");
        RequestPostProcessor asStranger = asAdmin(stranger, "stranger@example.com");
        UUID theirs = create(asStranger, "Theirs", "7.00", null);

        assertThat(listedIds(asStranger)).containsExactly(theirs.toString());
        assertThat(listedIds(asAdmin)).containsExactly(joint.toString());
        mvc.perform(get("/api/v1/accounts/" + joint).with(asStranger))
                .andExpect(status().isNotFound());
        mvc.perform(
                        patch("/api/v1/accounts/" + joint)
                                .with(asStranger)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"Mine now\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/net-worth").with(asStranger))
                .andExpect(jsonPath("$.total").value("7.00"));
    }

    @Test
    void newAccountIsSharedAndOwnedByTheCreator() throws Exception {
        UUID id = create(asMember, "Groceries", "20.00", null);

        mvc.perform(get("/api/v1/accounts/" + id).with(asMember))
                .andExpect(jsonPath("$.visibility").value("shared"))
                .andExpect(jsonPath("$.owner.id").value(member.toString()))
                .andExpect(jsonPath("$.owner.displayName").value("Sam"))
                .andExpect(jsonPath("$.ownedByYou").value(true));
        mvc.perform(get("/api/v1/accounts/" + id).with(asAdmin))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.owner.id").value(member.toString()))
                .andExpect(jsonPath("$.ownedByYou").value(false))
                .andExpect(jsonPath("$.inNetWorth").value(true));
        var row =
                jdbc.sql(
                                "select household_id, owner_user_id, visibility from accounts"
                                        + " where id = :id")
                        .param("id", id)
                        .query()
                        .singleRow();
        assertThat(row.get("household_id")).isEqualTo(household);
        assertThat(row.get("owner_user_id")).isEqualTo(member);
        assertThat(row.get("visibility")).isEqualTo("shared");
    }

    @Test
    void anUnknownVisibilityIsAValidationError() throws Exception {
        mvc.perform(
                        post("/api/v1/accounts/manual")
                                .with(asAdmin)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        """
                                        {"name":"X","kind":"cash","balance":"1.00",
                                         "visibility":"secret"}
                                        """))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"));
    }

    private String send(
            RequestPostProcessor who,
            org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder request,
            String json,
            int status)
            throws Exception {
        return mvc.perform(
                        request.with(who)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(json))
                .andExpect(status().is(status))
                .andReturn()
                .getResponse()
                .getContentAsString();
    }

    private UUID debt(RequestPostProcessor who, String visibility) throws Exception {
        String body =
                send(
                        who,
                        post("/api/v1/accounts/manual"),
                        """
                        {"name":"Loan","kind":"debt","balance":"1000.00","apr":"5",
                         "debtType":"other","visibility":"%s"}
                        """
                                .formatted(visibility),
                        201);
        return UUID.fromString(JsonPath.<String>read(body, "$.id"));
    }

    private UUID home(RequestPostProcessor who, String visibility) throws Exception {
        String body =
                send(
                        who,
                        post("/api/v1/accounts/assets"),
                        """
                        {"kind":"property","name":"Home","value":"400000","visibility":"%s"}
                        """
                                .formatted(visibility),
                        201);
        return UUID.fromString(JsonPath.<String>read(body, "$.id"));
    }

    private UUID linked(UUID ownerId) {
        UUID connectionId =
                connections.insert(
                        TestOwner.householdOf(jdbc, ownerId),
                        ownerId,
                        "plaid",
                        "item-" + UUID.randomUUID(),
                        "ins_1",
                        "Bank",
                        new byte[] {1});
        return accounts.insertLinked(
                household,
                ownerId,
                new NewLinkedAccount(
                        connectionId,
                        "acc-" + UUID.randomUUID(),
                        "Plaid Checking",
                        "Bank",
                        "0000",
                        "depository",
                        "checking",
                        AccountKind.CASH,
                        true,
                        "USD",
                        null,
                        null,
                        null,
                        null,
                        null,
                        null));
    }

    // A shared home's equity would subtract a balance nobody else may see.
    @Test
    void aPrivateLoanCannotBeLinkedToASharedHome() throws Exception {
        UUID loan = debt(asMember, "private");
        UUID shared = home(asMember, "shared");

        send(
                asMember,
                post("/api/v1/accounts/assets"),
                """
                {"kind":"property","name":"Cabin","value":"100000","linkedLoanId":"%s"}
                """
                        .formatted(loan),
                400);
        send(
                asMember,
                patch("/api/v1/accounts/" + shared),
                "{\"linkedLoanId\":\"" + loan + "\"}",
                400);
        // Both private and both the owner's: fine.
        UUID mine = home(asMember, "private");
        send(
                asMember,
                patch("/api/v1/accounts/" + mine),
                "{\"linkedLoanId\":\"" + loan + "\"}",
                200);
    }

    @Test
    void aLoanTheViewerCannotSeeIsNotShownOnAHome() throws Exception {
        UUID loan = debt(asMember, "private");
        UUID shared = home(asAdmin, "shared");
        // Data from before the rule.
        accounts.setLinkedLoan(household, shared, loan);

        mvc.perform(get("/api/v1/accounts/" + shared).with(asAdmin))
                .andExpect(jsonPath("$.linkedLoanId").doesNotExist());
        mvc.perform(get("/api/v1/accounts/" + shared).with(asMember))
                .andExpect(jsonPath("$.linkedLoanId").value(loan.toString()));
    }

    @Test
    void aDuplicateQuestionAboutAnAccountTheViewerCannotSeeIsNotShown() throws Exception {
        UUID mine = create(asMember, "Mine", "50.00", "private");
        UUID joint = create(asAdmin, "Joint", "100.00", null);
        // Data from before sync stopped offering private accounts as duplicates.
        accounts.setPossibleDuplicateOf(household, joint, mine);

        mvc.perform(get("/api/v1/accounts/" + joint).with(asAdmin))
                .andExpect(jsonPath("$.possibleDuplicate").doesNotExist());
        mvc.perform(get("/api/v1/accounts/" + joint).with(asMember))
                .andExpect(jsonPath("$.possibleDuplicate.id").value(mine.toString()));
    }

    // Sync keys a connection's rows by household and account, not by person, so a linked account
    // may fold into an account another person added.
    @Test
    void sameAsMergesAccountsAddedByDifferentPeople() throws Exception {
        UUID adminsLinked = linked(admin);
        UUID membersManual = create(asMember, "Checking", "10.00", null);

        send(
                asMember,
                post("/api/v1/accounts/" + adminsLinked + "/same-as"),
                "{\"manualAccountId\":\"" + membersManual + "\"}",
                200);

        assertThat(accounts.findById(household, member, adminsLinked)).isEmpty();
        assertThat(accounts.findById(household, member, membersManual).orElseThrow().connectionId())
                .isNotNull();
        // The bank feed stays its linker's: the member can't take it over (and then hide it).
        assertThat(accounts.findById(household, admin, membersManual).orElseThrow().ownerUserId())
                .isEqualTo(admin);
        mvc.perform(get("/api/v1/accounts/" + membersManual).with(asMember))
                .andExpect(jsonPath("$.ownedByYou").value(false));
        mvc.perform(get("/api/v1/accounts/" + membersManual).with(asAdmin))
                .andExpect(jsonPath("$.ownedByYou").value(true));
    }

    // Folding a shared account into a private one would take it out of the household.
    @Test
    void sameAsNeedsBothAccountsToHaveOneVisibility() throws Exception {
        UUID membersLinked = linked(member);
        UUID membersPrivate = create(asMember, "Checking", "10.00", "private");

        String body =
                send(
                        asMember,
                        post("/api/v1/accounts/" + membersLinked + "/same-as"),
                        "{\"manualAccountId\":\"" + membersPrivate + "\"}",
                        409);
        assertThat(JsonPath.<String>read(body, "$.error")).isEqualTo("conflict");
        assertThat(accounts.findById(household, member, membersLinked)).isPresent();
    }
}
