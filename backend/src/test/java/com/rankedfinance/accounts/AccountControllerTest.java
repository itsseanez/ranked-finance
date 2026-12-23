package com.rankedfinance.accounts;

import static com.rankedfinance.TestOwner.asAdmin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.FixedClock;
import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.sync.ConnectionRepository;
import com.rankedfinance.user.HouseholdRepository;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

// The clock is frozen at 2026-11-28T04:30Z and the owner lives in Los Angeles, so "today" is
// 2026-11-27 for everything here.
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, FixedClock.class})
class AccountControllerTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbcClient;
    @Autowired HouseholdRepository households;
    @Autowired AccountRepository accounts;
    @Autowired ConnectionRepository connections;

    UUID ownerId;
    UUID household;
    RequestPostProcessor owner;

    @BeforeEach
    void createOwner() {
        ownerId = TestOwner.create(jdbcClient);
        household = TestOwner.householdOf(jdbcClient, ownerId);
        TestHousehold.enter(household);
        jdbcClient
                .sql("update households set time_zone = 'America/Los_Angeles' where id = :id")
                .param("id", household)
                .update();
        owner = asAdmin(ownerId, TestOwner.EMAIL);
    }

    @AfterEach
    void deleteEverything() {
        TestDatabase.deleteAllRows(jdbcClient);
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String json)
            throws Exception {
        return mvc.perform(
                request.with(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json));
    }

    private static String createJson(String name, String kind, String balance, String apr) {
        return """
                {"name":"%s","kind":"%s","balance":"%s"%s}
                """
                .formatted(name, kind, balance, apr == null ? "" : ",\"apr\":\"" + apr + "\"");
    }

    private UUID create(String name, String kind, String balance) throws Exception {
        String body =
                send(post("/api/v1/accounts/manual"), createJson(name, kind, balance, null))
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return UUID.fromString(com.jayway.jsonpath.JsonPath.<String>read(body, "$.id"));
    }

    private int snapshotCount(UUID id) {
        return jdbcClient
                .sql("select count(*) from balance_snapshots where account_id = :id")
                .param("id", id)
                .query(Integer.class)
                .single();
    }

    @Test
    void getReturnsTheAccount() throws Exception {
        UUID id = create("Checking", "cash", "12.50");

        mvc.perform(get("/api/v1/accounts/" + id).with(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(id.toString()))
                .andExpect(jsonPath("$.name").value("Checking"));
    }

    // Account detail reads the group and whether the account counts from the server, like Home.
    @Test
    void getSaysWhichGroupAndWhyAnAccountIsNotCounted() throws Exception {
        UUID counted = create("Checking", "cash", "12.50");
        UUID duplicate = create("Checking again", "cash", "12.50");
        accounts.setPossibleDuplicateOf(household, duplicate, counted);
        UUID cad =
                accounts.insertManual(
                        household,
                        ownerId,
                        new NewManualAccount(
                                "Loonie",
                                null,
                                null,
                                AccountKind.INVESTMENT,
                                "CAD",
                                null,
                                null,
                                UpdateReminder.MONTHLY));

        mvc.perform(get("/api/v1/accounts/" + counted).with(owner))
                .andExpect(jsonPath("$.group").value("cash"))
                .andExpect(jsonPath("$.inNetWorth").value(true))
                .andExpect(jsonPath("$.notCountedReason").doesNotExist());
        mvc.perform(get("/api/v1/accounts/" + duplicate).with(owner))
                .andExpect(jsonPath("$.inNetWorth").value(false))
                .andExpect(jsonPath("$.notCountedReason").value("duplicate"));
        mvc.perform(get("/api/v1/accounts/" + cad).with(owner))
                .andExpect(jsonPath("$.group").value("investments"))
                .andExpect(jsonPath("$.inNetWorth").value(false))
                .andExpect(jsonPath("$.notCountedReason").value("currency"));
    }

    @Test
    void getAnotherUsersOrUnknownAccountIsNotFound() throws Exception {
        UUID id = create("Theirs", "cash", "7");
        RequestPostProcessor stranger =
                asAdmin(
                        TestOwner.createPerson(jdbcClient, "stranger@example.com", "Stranger"),
                        "stranger@example.com");

        mvc.perform(get("/api/v1/accounts/" + id).with(stranger))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not_found"));
        mvc.perform(get("/api/v1/accounts/" + UUID.randomUUID()).with(owner))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not_found"));
    }

    @Test
    void balanceIsDatedInTheUsersTimeZone() throws Exception {
        send(post("/api/v1/accounts/manual"), createJson("Savings", "cash", "10", null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.balanceAsOf").value("2026-11-27"));
    }

    @Test
    void secondBalanceTheSameDayReplacesTheFirst() throws Exception {
        UUID id = create("Savings", "cash", "10");
        send(put("/api/v1/accounts/" + id + "/balance"), "{\"balance\":\"20\"}")
                .andExpect(status().isOk());
        send(put("/api/v1/accounts/" + id + "/balance"), "{\"balance\":\"30.5\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value("30.50"));
        assertThat(snapshotCount(id)).isEqualTo(1);
    }

    @Test
    void moneyIsSentAsDecimalStrings() throws Exception {
        send(post("/api/v1/accounts/manual"), createJson("Brokerage", "investment", "8950", null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.balance").value("8950.00"))
                .andExpect(jsonPath("$.balance").isString())
                .andExpect(jsonPath("$.currency").value("USD"))
                .andExpect(jsonPath("$.updateReminder").value("monthly"));
    }

    @Test
    void manualDebtRequiresAnApr() throws Exception {
        send(post("/api/v1/accounts/manual"), createJson("Card", "debt", "500", null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("apr"));
    }

    private String factsOf(UUID id, String column) {
        return jdbcClient
                .sql("select " + column + "::text from accounts where id = :id")
                .param("id", id)
                .query(String.class)
                .single();
    }

    @Test
    void emergencyFundOnlyOnCash() throws Exception {
        UUID cash = create("Savings", "cash", "100");
        UUID brokerage = create("Brokerage", "investment", "100");

        send(patch("/api/v1/accounts/" + brokerage), "{\"emergencyFund\":true}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("emergencyFund"))
                .andExpect(
                        jsonPath("$.errors[0].message")
                                .value("Only a cash account can be your emergency fund."));
        send(patch("/api/v1/accounts/" + cash), "{\"emergencyFund\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.emergencyFund").value(true));
    }

    @Test
    void settingPrimaryResidenceClearsTheOther() throws Exception {
        UUID a = create("House A", "property", "300000");
        UUID b = create("House B", "property", "200000");

        send(patch("/api/v1/accounts/" + a), "{\"primaryResidence\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.primaryResidence").value(true));
        send(patch("/api/v1/accounts/" + b), "{\"primaryResidence\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.primaryResidence").value(true));

        mvc.perform(get("/api/v1/accounts/" + a).with(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.primaryResidence").value(false));
    }

    private UUID createLoan(String name) throws Exception {
        String body =
                send(
                                post("/api/v1/accounts/manual"),
                                createJson(name, "debt", "1000", "5")
                                        .replace("}", ",\"debtType\":\"mortgage\"}"))
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return UUID.fromString(com.jayway.jsonpath.JsonPath.<String>read(body, "$.id"));
    }

    @Test
    void secondPropertyCantLinkTheSameLoan() throws Exception {
        UUID a = create("House A", "property", "300000");
        UUID b = create("House B", "property", "200000");
        UUID loan = createLoan("Mortgage");
        send(patch("/api/v1/accounts/" + a), "{\"linkedLoanId\":\"" + loan + "\"}")
                .andExpect(status().isOk());

        send(patch("/api/v1/accounts/" + b), "{\"linkedLoanId\":\"" + loan + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("linkedLoanId"))
                .andExpect(
                        jsonPath("$.errors[0].message")
                                .value("This loan is already linked to House A."));

        mvc.perform(get("/api/v1/accounts/" + b).with(owner))
                .andExpect(jsonPath("$.linkedLoanId").doesNotExist());
    }

    @Test
    void relinkingItsOwnLoanIsAllowed() throws Exception {
        UUID a = create("House A", "property", "300000");
        UUID loan = createLoan("Mortgage");
        send(patch("/api/v1/accounts/" + a), "{\"linkedLoanId\":\"" + loan + "\"}")
                .andExpect(status().isOk());

        send(patch("/api/v1/accounts/" + a), "{\"linkedLoanId\":\"" + loan + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.linkedLoanId").value(loan.toString()));
    }

    private void link(UUID property, UUID loan) throws Exception {
        send(patch("/api/v1/accounts/" + property), "{\"linkedLoanId\":\"" + loan + "\"}")
                .andExpect(status().isOk());
    }

    @Test
    void legacySharedLoanStillResavesAndStillBlocksAThirdProperty() throws Exception {
        UUID a = create("House A", "property", "300000");
        UUID b = create("House B", "property", "200000");
        UUID c = create("House C", "property", "100000");
        UUID loan = createLoan("Mortgage");
        link(a, loan);
        accounts.setLinkedLoan(household, b, loan); // old data, bypasses the check

        link(a, loan);
        send(patch("/api/v1/accounts/" + c), "{\"linkedLoanId\":\"" + loan + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("linkedLoanId"))
                .andExpect(
                        jsonPath("$.errors[0].message")
                                .value("This loan is already linked to House A."));
    }

    @Test
    void aClosedPropertysLinkDoesNotBlockTheLoan() throws Exception {
        UUID a = create("House A", "property", "300000");
        UUID b = create("House B", "property", "200000");
        UUID loan = createLoan("Mortgage");
        link(a, loan);
        accounts.setClosedOn(household, a, LocalDate.of(2026, 11, 1));

        link(b, loan);
    }

    @Test
    void switchingToADifferentFreeLoanIsAllowed() throws Exception {
        UUID a = create("House A", "property", "300000");
        UUID l1 = createLoan("Mortgage 1");
        UUID l2 = createLoan("Mortgage 2");
        link(a, l1);

        link(a, l2);

        mvc.perform(get("/api/v1/accounts/" + a).with(owner))
                .andExpect(jsonPath("$.linkedLoanId").value(l2.toString()));
    }

    private boolean flagged(UUID id) {
        return jdbcClient
                .sql("select primary_residence from accounts where id = :id")
                .param("id", id)
                .query(Boolean.class)
                .single();
    }

    @Test
    void ownsNoHomeClearsTheFlag() throws Exception {
        UUID a = create("House A", "property", "300000");
        send(patch("/api/v1/accounts/" + a), "{\"primaryResidence\":true}")
                .andExpect(status().isOk());

        send(put("/api/v1/accounts/residence"), "{\"ownsNoHome\":true}")
                .andExpect(status().isNoContent());

        mvc.perform(get("/api/v1/accounts/" + a).with(owner))
                .andExpect(jsonPath("$.primaryResidence").value(false));
        assertThat(households.ownsNoHome(household)).isTrue();
    }

    @Test
    void emptyBodyIsRejected() throws Exception {
        UUID home = create("Home", "property", "300000");
        send(put("/api/v1/accounts/residence"), "{\"ownsNoHome\":true}")
                .andExpect(status().isNoContent());

        for (String body :
                new String[] {
                    "{}",
                    "{\"account_id\":\"" + home + "\"}",
                    "{\"ownsNoHome\":false}",
                    "{\"accountId\":\"" + home + "\",\"ownsNoHome\":true}"
                }) {
            send(put("/api/v1/accounts/residence"), body)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("accountId"))
                    .andExpect(
                            jsonPath("$.errors[0].message")
                                    .value("Choose a property or say you don't own your home."));
        }

        assertThat(households.ownsNoHome(household)).isTrue();
        assertThat(flagged(home)).isFalse();
    }

    @Test
    void flaggingAPropertyClearsOwnsNoHome() throws Exception {
        UUID a = create("House A", "property", "300000");
        send(put("/api/v1/accounts/residence"), "{\"ownsNoHome\":true}")
                .andExpect(status().isNoContent());

        send(put("/api/v1/accounts/residence"), "{\"accountId\":\"" + a + "\"}")
                .andExpect(status().isNoContent());

        assertThat(flagged(a)).isTrue();
        assertThat(households.ownsNoHome(household)).isFalse();
    }

    @Test
    void patchPrimaryResidenceClearsOwnsNoHome() throws Exception {
        UUID a = create("House A", "property", "300000");
        send(put("/api/v1/accounts/residence"), "{\"ownsNoHome\":true}")
                .andExpect(status().isNoContent());

        send(patch("/api/v1/accounts/" + a), "{\"primaryResidence\":true}")
                .andExpect(status().isOk());

        assertThat(households.ownsNoHome(household)).isFalse();
    }

    // The household has one answer to "do you own your home?" (V40 moved it to households): a
    // member saying no answers for everyone, and an admin choosing the home replaces that answer.
    @Test
    void theResidenceAnswerIsTheHouseholds() throws Exception {
        UUID member = TestOwner.addMember(jdbcClient, household, "member@example.com", "Member");
        UUID a = create("House A", "property", "300000");
        mvc.perform(
                        put("/api/v1/accounts/residence")
                                .with(TestOwner.asMember(member, "member@example.com"))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"ownsNoHome\":true}"))
                .andExpect(status().isNoContent());
        assertThat(households.ownsNoHome(household)).isTrue();

        send(put("/api/v1/accounts/residence"), "{\"accountId\":\"" + a + "\"}")
                .andExpect(status().isNoContent());

        assertThat(flagged(a)).isTrue();
        assertThat(households.ownsNoHome(household)).isFalse();
    }

    @Test
    void residenceMustBeAnOpenProperty() throws Exception {
        UUID home = create("Home", "property", "300000");
        send(patch("/api/v1/accounts/" + home), "{\"primaryResidence\":true}")
                .andExpect(status().isOk());
        UUID cash = create("Savings", "cash", "100");
        UUID closed = create("Old house", "property", "100000");
        send(post("/api/v1/accounts/" + closed + "/close"), "{\"closedOn\":\"2026-11-27\"}")
                .andExpect(status().isOk());

        for (UUID bad : new UUID[] {cash, closed, UUID.randomUUID()}) {
            send(put("/api/v1/accounts/residence"), "{\"accountId\":\"" + bad + "\"}")
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.errors[0].field").value("accountId"))
                    .andExpect(
                            jsonPath("$.errors[0].message")
                                    .value("Choose one of your open properties."));
        }

        assertThat(households.ownsNoHome(household)).isFalse();
        assertThat(flagged(home)).isTrue();
        assertThat(flagged(cash)).isFalse();
        assertThat(flagged(closed)).isFalse();
    }

    private UUID createPrivateProperty(String name) throws Exception {
        String body =
                send(
                                post("/api/v1/accounts/manual"),
                                "{\"name\":\""
                                        + name
                                        + "\",\"kind\":\"property\",\"balance\":\"300000\","
                                        + "\"visibility\":\"private\"}")
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return UUID.fromString(com.jayway.jsonpath.JsonPath.<String>read(body, "$.id"));
    }

    // The residence is the household's, and a private account counts toward none of its totals.
    @Test
    void aPrivatePropertyCantBeChosenAsTheResidence() throws Exception {
        UUID home = createPrivateProperty("My flat");

        send(put("/api/v1/accounts/residence"), "{\"accountId\":\"" + home + "\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("accountId"))
                .andExpect(
                        jsonPath("$.errors[0].message")
                                .value(
                                        "A private property can't be the household's primary"
                                                + " residence. Share it first."));

        assertThat(flagged(home)).isFalse();
    }

    @Test
    void aPrivatePropertyCantBeTickedAsTheResidence() throws Exception {
        UUID home = createPrivateProperty("My flat");

        send(patch("/api/v1/accounts/" + home), "{\"primaryResidence\":true}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("primaryResidence"))
                .andExpect(
                        jsonPath("$.errors[0].message")
                                .value(
                                        "A private property can't be the household's primary"
                                                + " residence. Share it first."));

        assertThat(flagged(home)).isFalse();
    }

    @Test
    void untickingTheResidenceClearsIt() throws Exception {
        UUID home = create("Home", "property", "300000");
        send(patch("/api/v1/accounts/" + home), "{\"primaryResidence\":true}")
                .andExpect(status().isOk());

        send(patch("/api/v1/accounts/" + home), "{\"primaryResidence\":false}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.primaryResidence").value(false));

        mvc.perform(get("/api/v1/accounts/" + home).with(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.primaryResidence").value(false));
    }

    @Test
    void primaryResidenceOnlyForProperty() throws Exception {
        UUID cash = create("Savings", "cash", "100");

        send(patch("/api/v1/accounts/" + cash), "{\"primaryResidence\":true}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("primaryResidence"))
                .andExpect(
                        jsonPath("$.errors[0].message")
                                .value("Only a property can be your primary residence."));
    }

    @Test
    void paysInFullOnlyOnCards() throws Exception {
        UUID card = createDebt("Card", "card");
        UUID mortgage = createDebt("Home loan", "mortgage");
        UUID cash = create("Savings", "cash", "100");

        send(patch("/api/v1/accounts/" + mortgage), "{\"paysInFull\":true}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("paysInFull"));
        send(patch("/api/v1/accounts/" + cash), "{\"paysInFull\":true}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("paysInFull"));
        send(patch("/api/v1/accounts/" + card), "{\"paysInFull\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paysInFull").value(true));
    }

    @Test
    void changingACardsTypeAwayClearsPaysInFull() throws Exception {
        UUID card = createDebt("Card", "card");
        send(patch("/api/v1/accounts/" + card), "{\"paysInFull\":true}").andExpect(status().isOk());

        send(patch("/api/v1/accounts/" + card), "{\"debtType\":\"auto\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.debtType").value("auto"))
                .andExpect(jsonPath("$.paysInFull").value(false));
    }

    @Test
    void aLinkedRetirementAccountTakesAContribution() throws Exception {
        UUID retirement = linked(AccountKind.RETIREMENT, null);

        send(patch("/api/v1/accounts/" + retirement), "{\"monthlyContribution\":\"200\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.monthlyContribution").value("200.00"));
    }

    @Test
    void monthlyContributionOnlyOnInvestmentKinds() throws Exception {
        UUID cash = create("Savings", "cash", "100");
        UUID retirement = create("401k", "retirement", "100");

        send(patch("/api/v1/accounts/" + cash), "{\"monthlyContribution\":\"50.00\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("monthlyContribution"));
        send(patch("/api/v1/accounts/" + retirement), "{\"monthlyContribution\":\"-1\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("monthlyContribution"));
        send(patch("/api/v1/accounts/" + retirement), "{\"monthlyContribution\":\"500\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.monthlyContribution").value("500.00"));
    }

    @Test
    void aUserCanMarkARetirementAccountRoth() throws Exception {
        UUID retirement = create("401k", "retirement", "100");
        UUID cash = create("Savings", "cash", "100");

        mvc.perform(get("/api/v1/accounts/" + retirement).with(owner))
                .andExpect(jsonPath("$.taxTreatment").value("pre_tax"));
        mvc.perform(get("/api/v1/accounts/" + cash).with(owner))
                .andExpect(jsonPath("$.taxTreatment").doesNotExist());

        send(patch("/api/v1/accounts/" + retirement), "{\"taxTreatment\":\"roth\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.taxTreatment").value("roth"));
        mvc.perform(get("/api/v1/accounts/" + retirement).with(owner))
                .andExpect(jsonPath("$.taxTreatment").value("roth"));

        send(patch("/api/v1/accounts/" + cash), "{\"taxTreatment\":\"roth\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("taxTreatment"))
                .andExpect(
                        jsonPath("$.errors[0].message")
                                .value("Only a retirement account has a tax treatment."));
        send(patch("/api/v1/accounts/" + retirement), "{\"taxTreatment\":\"after_tax\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("taxTreatment"));
    }

    @Test
    void aZeroContributionIsStoredAsNone() throws Exception {
        UUID retirement = create("401k", "retirement", "100");

        send(patch("/api/v1/accounts/" + retirement), "{\"monthlyContribution\":\"250\"}")
                .andExpect(jsonPath("$.monthlyContribution").value("250.00"));
        for (String zero : new String[] {"0", "0.00"}) {
            send(patch("/api/v1/accounts/" + retirement), "{\"monthlyContribution\":\"250\"}");
            send(
                            patch("/api/v1/accounts/" + retirement),
                            "{\"monthlyContribution\":\"" + zero + "\"}")
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.monthlyContribution").doesNotExist());
            mvc.perform(get("/api/v1/accounts/" + retirement).with(owner))
                    .andExpect(jsonPath("$.monthlyContribution").doesNotExist());
        }
    }

    @Test
    void manualDebtNeedsAType() throws Exception {
        send(post("/api/v1/accounts/manual"), createJson("Card", "debt", "500", "19.99"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("debtType"));
        send(
                        post("/api/v1/accounts/manual"),
                        "{\"name\":\"Card\",\"kind\":\"debt\",\"balance\":\"5\","
                                + "\"apr\":\"19.99\",\"debtType\":\"loanshark\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("debtType"));
        send(
                        post("/api/v1/accounts/manual"),
                        "{\"name\":\"Savings\",\"kind\":\"cash\",\"balance\":\"5\","
                                + "\"debtType\":\"card\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("debtType"));
    }

    @Test
    void patchSetsAndReadsBackTheFourFacts() throws Exception {
        UUID card = createDebt("Card", "card");
        UUID cash = create("Savings", "cash", "100");
        UUID retirement = create("401k", "retirement", "100");

        send(patch("/api/v1/accounts/" + card), "{\"debtType\":\"other\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.debtType").value("other"));
        send(patch("/api/v1/accounts/" + card), "{\"debtType\":\"card\",\"paysInFull\":true}")
                .andExpect(status().isOk());
        send(patch("/api/v1/accounts/" + cash), "{\"emergencyFund\":true}")
                .andExpect(status().isOk());
        send(patch("/api/v1/accounts/" + retirement), "{\"monthlyContribution\":\"250.5\"}")
                .andExpect(status().isOk());

        mvc.perform(get("/api/v1/accounts/" + card).with(owner))
                .andExpect(jsonPath("$.debtType").value("card"))
                .andExpect(jsonPath("$.paysInFull").value(true))
                .andExpect(jsonPath("$.emergencyFund").value(false))
                .andExpect(jsonPath("$.monthlyContribution").doesNotExist());
        mvc.perform(get("/api/v1/accounts/" + cash).with(owner))
                .andExpect(jsonPath("$.emergencyFund").value(true))
                .andExpect(jsonPath("$.debtType").doesNotExist());
        mvc.perform(get("/api/v1/accounts/" + retirement).with(owner))
                .andExpect(jsonPath("$.monthlyContribution").value("250.50"));
        assertThat(factsOf(card, "debt_type")).isEqualTo("card");
    }

    private UUID createDebt(String name, String debtType) throws Exception {
        String body =
                send(
                                post("/api/v1/accounts/manual"),
                                "{\"name\":\"%s\",\"kind\":\"debt\",\"balance\":\"500\",\"apr\":\"19.99\",\"debtType\":\"%s\"}"
                                        .formatted(name, debtType))
                        .andExpect(status().isCreated())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        return UUID.fromString(com.jayway.jsonpath.JsonPath.<String>read(body, "$.id"));
    }

    @Test
    void manualAccountInTheOtherCurrencyIsRejected() throws Exception {
        // The owner's home currency is USD.
        send(
                        post("/api/v1/accounts/manual"),
                        "{\"name\":\"Maple\",\"kind\":\"cash\",\"balance\":\"10\","
                                + "\"currency\":\"CAD\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("currency"));
        send(
                        post("/api/v1/accounts/manual"),
                        "{\"name\":\"Maple\",\"kind\":\"cash\",\"balance\":\"10\","
                                + "\"currency\":\"USD\"}")
                .andExpect(status().isCreated());
    }

    @Test
    void manualMaskMustBeFourDigits() throws Exception {
        send(
                        post("/api/v1/accounts/manual"),
                        "{\"name\":\"X\",\"kind\":\"cash\",\"balance\":\"1\",\"mask\":\"12a4\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("mask"));
        send(
                        post("/api/v1/accounts/manual"),
                        "{\"name\":\"X\",\"kind\":\"cash\",\"balance\":\"1\",\"mask\":\"1234\"}")
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.mask").value("1234"));
    }

    @Test
    void aprOutsideZeroToOneHundredIsRejected() throws Exception {
        send(post("/api/v1/accounts/manual"), createJson("Card", "debt", "500", "100.5"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("apr"));
    }

    @Test
    void negativeBalanceIsOnlyAllowedForCash() throws Exception {
        send(post("/api/v1/accounts/manual"), createJson("Fund", "investment", "-5.00", null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("balance"));
        send(post("/api/v1/accounts/manual"), createJson("Checking", "cash", "-5.00", null))
                .andExpect(status().isCreated());
    }

    @Test
    void fractionsOfACentAreRejected() throws Exception {
        send(post("/api/v1/accounts/manual"), createJson("Checking", "cash", "8.999", null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("balance"));
    }

    @Test
    void anUnknownKindIsAValidationErrorNotAServerError() throws Exception {
        send(post("/api/v1/accounts/manual"), createJson("X", "boat", "1", null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("kind"));
    }

    @Test
    void matchesFindsAManualAccountWithTheSameName() throws Exception {
        UUID id = create("Savings", "cash", "10");
        send(post("/api/v1/accounts/matches"), createJson(" savings ", "cash", "0", null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].id").value(id.toString()))
                .andExpect(jsonPath("$[0].name").value("Savings"));
        send(post("/api/v1/accounts/matches"), createJson("Other", "cash", "0", null))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$").isEmpty());
    }

    @Test
    void closeCannotBeInTheFuture() throws Exception {
        UUID id = create("Savings", "cash", "10");
        // 2026-11-28 is tomorrow in Los Angeles.
        send(post("/api/v1/accounts/" + id + "/close"), "{\"closedOn\":\"2026-11-28\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("closedOn"));
        send(post("/api/v1/accounts/" + id + "/close"), "{\"closedOn\":\"2026-11-27\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.closedOn").value("2026-11-27"));
    }

    @Test
    void closedAccountsCannotBeUpdated() throws Exception {
        UUID id = create("Savings", "cash", "10");
        send(post("/api/v1/accounts/" + id + "/close"), "{\"closedOn\":\"2026-11-27\"}")
                .andExpect(status().isOk());
        send(put("/api/v1/accounts/" + id + "/balance"), "{\"balance\":\"20\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("conflict"));
        send(patch("/api/v1/accounts/" + id), "{\"name\":\"New\"}")
                .andExpect(status().isConflict());
        send(post("/api/v1/accounts/" + id + "/reopen"), "{}").andExpect(status().isOk());
        send(patch("/api/v1/accounts/" + id), "{\"name\":\"New\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("New"));
    }

    @Test
    void patchLeavesAbsentFieldsUnchanged() throws Exception {
        UUID id = create("Savings", "cash", "10");
        send(patch("/api/v1/accounts/" + id), "{\"hidden\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Savings"))
                .andExpect(jsonPath("$.hidden").value(true))
                .andExpect(jsonPath("$.updateReminder").value("monthly"));
    }

    @Test
    void anAccountWithHistoryIsDeleted() throws Exception {
        UUID id = create("Savings", "cash", "10");
        accounts.upsertSnapshot(
                household, id, LocalDate.of(2026, 11, 1), new java.math.BigDecimal("5"));
        mvc.perform(get("/api/v1/accounts").with(owner))
                .andExpect(jsonPath("$[?(@.id=='%s')].canDelete", id).value(true));
        mvc.perform(delete("/api/v1/accounts/" + id).with(owner).with(csrf()))
                .andExpect(status().isNoContent());
        assertThat(accounts.findById(household, ownerId, id)).isEmpty();
    }

    // Deleting a linked account is permanent: the next sync skips it (see the tombstone).
    @Test
    void aLinkedAccountIsDeleted() throws Exception {
        UUID linked = linked(AccountKind.CASH, null);

        mvc.perform(get("/api/v1/accounts").with(owner))
                .andExpect(jsonPath("$[?(@.id=='%s')].canDelete", linked).value(true));
        mvc.perform(delete("/api/v1/accounts/" + linked).with(owner).with(csrf()))
                .andExpect(status().isNoContent());
        assertThat(accounts.findById(household, ownerId, linked)).isEmpty();
    }

    @Test
    void unknownAccountIsNotFound() throws Exception {
        UUID id = UUID.randomUUID();
        send(put("/api/v1/accounts/" + id + "/balance"), "{\"balance\":\"1\"}")
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not_found"));
        mvc.perform(delete("/api/v1/accounts/" + id).with(owner).with(csrf()))
                .andExpect(status().isNotFound());
    }

    @Test
    void listPutsClosedAccountsLastAndHealthCountsOpenOnes() throws Exception {
        UUID closed = create("Aaa", "cash", "1");
        create("Zzz", "cash", "1");
        send(post("/api/v1/accounts/" + closed + "/close"), "{\"closedOn\":\"2026-11-27\"}")
                .andExpect(status().isOk());
        mvc.perform(get("/api/v1/accounts").with(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].name").value("Zzz"))
                .andExpect(jsonPath("$[1].name").value("Aaa"))
                .andExpect(jsonPath("$[1].canDelete").value(true));
        mvc.perform(get("/api/v1/accounts/health").with(owner))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.upToDate").value(1))
                .andExpect(jsonPath("$.needsAttention").value(0));
    }

    @Test
    void exponentNotationIsRejectedAndReturnsQuickly() throws Exception {
        for (String bad : new String[] {"1e3", "1e99999999", "0x10", "1,000", " "}) {
            send(post("/api/v1/accounts/manual"), createJson("X", "cash", bad, null))
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.error").value("validation_failed"))
                    .andExpect(jsonPath("$.errors[0].field").value("balance"));
        }
        send(post("/api/v1/accounts/manual"), createJson("X", "debt", "1", "1e99999999"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("apr"));
    }

    @Test
    void amountsTooLargeForTheColumnAreRejected() throws Exception {
        send(post("/api/v1/accounts/manual"), createJson("X", "cash", "1000000000000", null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("balance"));
        send(
                        post("/api/v1/accounts/manual"),
                        "{\"name\":\"X\",\"kind\":\"cash\",\"balance\":\"1\","
                                + "\"minimumPayment\":\"1000000000000\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("minimumPayment"));
        send(post("/api/v1/accounts/manual"), createJson("Big", "cash", "999999999999.99", null))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.balance").value("999999999999.99"));
    }

    // Postgres rejects a NUL byte in text with an error, which would be a 500.
    @Test
    void controlCharactersInNamesAreRejected() throws Exception {
        send(
                        post("/api/v1/accounts/manual"),
                        "{\"name\":\"Sav\\u0000ings\",\"kind\":\"cash\",\"balance\":\"1\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("name"));
        send(
                        post("/api/v1/accounts/manual"),
                        "{\"name\":\"Savings\",\"institutionName\":\"Bank\\u0000\","
                                + "\"kind\":\"cash\",\"balance\":\"1\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("institutionName"));

        UUID id = create("Savings", "cash", "10");
        send(patch("/api/v1/accounts/" + id), "{\"name\":\"New\\u0000\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("name"));
        send(patch("/api/v1/accounts/" + id), "{\"institutionName\":\"\\u0007Bank\"}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("institutionName"));
    }

    @Test
    void namesLongerThanOneHundredCharactersAreRejected() throws Exception {
        String longest = "a".repeat(100);
        String tooLong = "a".repeat(101);
        send(post("/api/v1/accounts/manual"), createJson(tooLong, "cash", "1", null))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("name"));
        send(
                        post("/api/v1/accounts/manual"),
                        "{\"name\":\"X\",\"institutionName\":\"%s\",\"kind\":\"cash\",\"balance\":\"1\"}"
                                .formatted(tooLong))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("institutionName"));

        UUID id = create(longest, "cash", "10");
        send(patch("/api/v1/accounts/" + id), "{\"name\":\"%s\"}".formatted(tooLong))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("name"));
        send(patch("/api/v1/accounts/" + id), "{\"institutionName\":\"%s\"}".formatted(tooLong))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("institutionName"));
        send(patch("/api/v1/accounts/" + id), "{\"institutionName\":\"%s\"}".formatted(longest))
                .andExpect(status().isOk());
    }

    // v1 allows one user (a unique index, and the app's DB user can't drop it), so a second user
    // row can't exist. Instead the account belongs to the owner and the requests are made as a
    // different signed-in id, which is what another user's request looks like to the queries.
    @Test
    void anotherUsersAccountIsNotFoundAndStaysUnchanged() throws Exception {
        UUID id = create("Theirs", "cash", "7");
        RequestPostProcessor stranger =
                asAdmin(
                        TestOwner.createPerson(jdbcClient, "stranger@example.com", "Stranger"),
                        "stranger@example.com");
        String url = "/api/v1/accounts/" + id;
        mvc.perform(
                        put(url + "/balance")
                                .with(stranger)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"balance\":\"1\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("not_found"));
        mvc.perform(
                        patch(url)
                                .with(stranger)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"name\":\"Mine\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(
                        post(url + "/close")
                                .with(stranger)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"closedOn\":\"2026-11-27\"}"))
                .andExpect(status().isNotFound());
        mvc.perform(
                        post(url + "/reopen")
                                .with(stranger)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{}"))
                .andExpect(status().isNotFound());
        mvc.perform(delete(url).with(stranger).with(csrf())).andExpect(status().isNotFound());
        Account theirs = accounts.findById(household, ownerId, id).orElseThrow();
        assertThat(theirs.name()).isEqualTo("Theirs");
        assertThat(theirs.closedOn()).isNull();
        assertThat(theirs.balance()).isEqualByComparingTo("7");
    }

    @Test
    void settingTheBalanceOfANonManualAccountIsAConflict() throws Exception {
        // An import account has no connection, so it can be inserted directly.
        UUID id = insertOwnedAccount("import");
        send(put("/api/v1/accounts/" + id + "/balance"), "{\"balance\":\"1\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("conflict"));
    }

    private UUID insertOwnedAccount(String source) {
        UUID id = UUID.randomUUID();
        jdbcClient
                .sql(
                        """
                        insert into accounts (id, household_id, owner_user_id, added_by_user_id,
                                              source, name, kind, currency)
                        values (:id, :householdId, :userId, :userId, :source, 'Imported', 'cash',
                                'USD')
                        """)
                .param("id", id)
                .param("householdId", household)
                .param("userId", ownerId)
                .param("source", source)
                .update();
        return id;
    }

    private UUID linked(AccountKind kind, UUID possibleDuplicateOf) {
        UUID connectionId =
                connections.insert(
                        TestOwner.householdOf(jdbcClient, ownerId),
                        ownerId,
                        "plaid",
                        "item-" + UUID.randomUUID(),
                        "ins_1",
                        "Bank",
                        new byte[] {1});
        UUID id =
                accounts.insertLinked(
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
                                kind,
                                true,
                                "USD",
                                null,
                                null,
                                null,
                                null,
                                null,
                                possibleDuplicateOf));
        accounts.upsertSnapshot(
                household, id, LocalDate.of(2026, 11, 20), new BigDecimal("110.00"));
        return id;
    }

    private int countedAccounts() {
        return jdbcClient
                .sql("select count(*) from counted_accounts where household_id = :id")
                .param("id", household)
                .query(Integer.class)
                .single();
    }

    @Test
    void answeringNoCountsTheAccount() throws Exception {
        UUID manual = create("Checking", "cash", "100");
        UUID linked = linked(AccountKind.CASH, manual);
        assertThat(countedAccounts()).isEqualTo(1);
        mvc.perform(get("/api/v1/accounts").with(owner))
                .andExpect(
                        jsonPath("$[?(@.id=='%s')].possibleDuplicate.name", linked)
                                .value("Checking"))
                .andExpect(jsonPath("$[?(@.id=='%s')].connectionStatus", linked).value("active"));

        send(post("/api/v1/accounts/" + linked + "/same-as"), "{\"manualAccountId\":null}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(linked.toString()))
                .andExpect(jsonPath("$.possibleDuplicate").doesNotExist());

        assertThat(countedAccounts()).isEqualTo(2);
    }

    @Test
    void sameAsMergesIntoTheManualAccount() throws Exception {
        UUID manual = create("Checking", "cash", "100");
        UUID linked = linked(AccountKind.CASH, manual);

        send(
                        post("/api/v1/accounts/" + linked + "/same-as"),
                        "{\"manualAccountId\":\"" + manual + "\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.id").value(manual.toString()))
                .andExpect(jsonPath("$.name").value("Checking"))
                .andExpect(jsonPath("$.source").value("provider"))
                .andExpect(jsonPath("$.mask").value("0000"))
                .andExpect(jsonPath("$.connectionId").isString());

        assertThat(accounts.findById(household, ownerId, linked)).isEmpty();
        assertThat(countedAccounts()).isEqualTo(1);
    }

    @Test
    void sameAsAnAccountOfAnotherKindIsAConflict() throws Exception {
        UUID investment = create("Brokerage", "investment", "100");
        UUID closedCash = create("Old checking", "cash", "100");
        send(post("/api/v1/accounts/" + closedCash + "/close"), "{\"closedOn\":\"2026-11-27\"}")
                .andExpect(status().isOk());
        UUID linked = linked(AccountKind.CASH, null);

        for (UUID target : java.util.List.of(investment, closedCash)) {
            send(
                            post("/api/v1/accounts/" + linked + "/same-as"),
                            "{\"manualAccountId\":\"" + target + "\"}")
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error").value("conflict"));
        }
        assertThat(accounts.findById(household, ownerId, linked)).isPresent();
    }

    @Test
    void sameAsAnAccountInAnotherCurrencyIsAConflict() throws Exception {
        UUID manual = create("Checking", "cash", "100");
        jdbcClient
                .sql("update accounts set currency = 'CAD' where id = :id")
                .param("id", manual)
                .update();
        UUID linked = linked(AccountKind.CASH, null);

        send(
                        post("/api/v1/accounts/" + linked + "/same-as"),
                        "{\"manualAccountId\":\"" + manual + "\"}")
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("conflict"));
        assertThat(accounts.findById(household, ownerId, linked)).isPresent();
        assertThat(accounts.findById(household, ownerId, manual).orElseThrow().currency())
                .isEqualTo("CAD");
    }

    @Test
    void reopeningAnAccountClosedByTheBankKeepsItAsManual() throws Exception {
        UUID linked = linked(AccountKind.CASH, null);
        accounts.closeByProvider(household, linked, LocalDate.of(2026, 11, 25));

        send(post("/api/v1/accounts/" + linked + "/reopen"), "{}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.source").value("manual"))
                .andExpect(jsonPath("$.closedOn").doesNotExist())
                .andExpect(jsonPath("$.closedByProvider").value(false))
                .andExpect(jsonPath("$.connectionId").doesNotExist())
                .andExpect(jsonPath("$.balance").value("110.00"));
    }

    @Test
    void ownerKindChangeOnALinkedAccountIsKept() throws Exception {
        UUID linked = linked(AccountKind.CASH, null);

        send(patch("/api/v1/accounts/" + linked), "{\"kind\":\"debt\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.kind").value("debt"))
                .andExpect(jsonPath("$.kindConfirmed").value(true))
                .andExpect(jsonPath("$.needsApr").value(true));

        assertThat(accounts.findById(household, ownerId, linked).orElseThrow().kindSetByOwner())
                .isTrue();
    }

    @Test
    void linkedAccountAcceptsOnlyNameKindAprAndHidden() throws Exception {
        UUID linked = linked(AccountKind.CASH, null);
        String url = "/api/v1/accounts/" + linked;

        for (String body :
                java.util.List.of(
                        "{\"mask\":\"1234\"}",
                        "{\"updateReminder\":\"never\"}",
                        "{\"minimumPayment\":\"25\"}",
                        "{\"institutionName\":\"Other\"}")) {
            send(patch(url), body)
                    .andExpect(status().isConflict())
                    .andExpect(jsonPath("$.error").value("conflict"));
        }
        send(put(url + "/balance"), "{\"balance\":\"1\"}").andExpect(status().isConflict());

        send(patch(url), "{\"name\":\"Bills\",\"apr\":\"1.5\",\"hidden\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.name").value("Bills"))
                .andExpect(jsonPath("$.apr").value("1.500"))
                .andExpect(jsonPath("$.hidden").value(true))
                .andExpect(jsonPath("$.mask").value("0000"));
    }

    @Test
    void kindCanOnlyBeChangedOnALinkedAccount() throws Exception {
        UUID manual = create("Checking", "cash", "100");
        send(patch("/api/v1/accounts/" + manual), "{\"kind\":\"investment\"}")
                .andExpect(status().isConflict());
    }
}
