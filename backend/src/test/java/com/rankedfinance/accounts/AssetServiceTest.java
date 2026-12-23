package com.rankedfinance.accounts;

import static com.rankedfinance.TestOwner.asAdmin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.rankedfinance.FixedClock;
import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.user.CurrentUser;
import com.rankedfinance.user.Role;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Optional;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;

// The clock is frozen at 2026-11-28T04:30Z and the owner lives in Los Angeles, so "today" is
// 2026-11-27. The valuer is a hand-written fake, shared with the test through one bean.
@SpringBootTest
@AutoConfigureMockMvc
@Import({TestcontainersConfiguration.class, FixedClock.class, AssetServiceTest.Valuer.class})
class AssetServiceTest {

    static final LocalDate TODAY = LocalDate.of(2026, 11, 27);

    @TestConfiguration
    static class Valuer {
        @Bean
        FakePropertyValuer propertyValuer() {
            return new FakePropertyValuer();
        }
    }

    @Autowired AssetService service;
    @Autowired AccountService accountService;
    @Autowired PropertyRefresh refresh;
    @Autowired FakePropertyValuer valuer;
    @Autowired AccountRepository accounts;
    @Autowired UserRepository users;
    @Autowired JdbcClient jdbc;
    @Autowired MockMvc mvc;

    UUID ownerId;
    UUID household;

    @BeforeEach
    void setUp() {
        ownerId = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, ownerId);
        TestHousehold.enter(household);
        jdbc.sql("update households set time_zone = 'America/Los_Angeles' where id = :id")
                .param("id", household)
                .update();
        valuer.calls = 0;
        valuer.failure = null;
        valuer.duringCall = null;
        valuer.answer =
                Optional.of(
                        new PropertyEstimate(
                                new BigDecimal("420000"),
                                new BigDecimal("400000"),
                                new BigDecimal("440000")));
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private AccountResponse home(String address, String value, UUID loan) {
        return service.create(
                user(), new CreateAssetRequest("property", "Home", address, value, loan));
    }

    private static void assertValidationFailed(Runnable action) {
        assertThatThrownBy(action::run)
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED));
    }

    private UUID debt(String balance) {
        return accountService
                .createManual(
                        user(),
                        new CreateManualAccountRequest(
                                "Mortgage",
                                null,
                                null,
                                "debt",
                                balance,
                                "6.5",
                                null,
                                null,
                                null,
                                "mortgage"))
                .id();
    }

    private String sourceOf(UUID id) {
        return jdbc.sql("select valuation_source from accounts where id = :id")
                .param("id", id)
                .query(String.class)
                .single();
    }

    @Test
    void homeByAddressIsValuedByTheLookup() {
        AccountResponse r = home("1 Main St, Austin, TX 78701", null, null);

        assertThat(r.kind()).isEqualTo("property");
        assertThat(r.balance()).isEqualTo("420000.00");
        assertThat(r.valuationSource()).isEqualTo("estimate");
        assertThat(r.valueLow()).isEqualTo("400000.00");
        assertThat(r.valueHigh()).isEqualTo("440000.00");
        assertThat(r.valuedOn()).isEqualTo(TODAY);
        assertThat(r.address()).isEqualTo("1 Main St, Austin, TX 78701");
        assertThat(r.currency()).isEqualTo("USD");
        assertThat(r.updateReminder()).isEqualTo("never");
        assertThat(
                        jdbc.sql(
                                        "select balance from balance_snapshots"
                                                + " where account_id = :id and date = :d")
                                .param("id", r.id())
                                .param("d", TODAY)
                                .query(BigDecimal.class)
                                .single())
                .isEqualByComparingTo("420000");
    }

    @Test
    void typedValueIsAManualOverride() {
        AccountResponse r = home("1 Main St, Austin, TX 78701", "455000", null);

        assertThat(valuer.calls).isZero();
        assertThat(r.balance()).isEqualTo("455000.00");
        assertThat(r.valuationSource()).isEqualTo("manual");
        assertThat(r.valueLow()).isNull();
        assertThat(r.updateReminder()).isEqualTo("quarterly");
    }

    @Test
    void aBalanceEntryOnAnEstimatedHomeBecomesManual() {
        AccountResponse r = home("1 Main St, Austin, TX 78701", null, null);

        AccountResponse after =
                accountService.setBalance(household, ownerId, r.id(), new BalanceRequest("430000"));

        assertThat(after.balance()).isEqualTo("430000.00");
        assertThat(after.valuationSource()).isEqualTo("manual");
        assertThat(after.valueLow()).isNull();
        assertThat(after.updateReminder()).isEqualTo("quarterly");
    }

    @Test
    void revalueReturnsToTheEstimate() {
        AccountResponse r = home("1 Main St, Austin, TX 78701", "455000", null);
        assertThat(r.valuationSource()).isEqualTo("manual");

        AccountResponse after = service.revalue(household, ownerId, r.id());

        assertThat(after.valuationSource()).isEqualTo("estimate");
        assertThat(after.balance()).isEqualTo("420000.00");
        assertThat(after.updateReminder()).isEqualTo("never");
    }

    @Test
    void otherAssetNeedsAValueAndHasNoAddress() {
        assertValidationFailed(
                () ->
                        service.create(
                                user(),
                                new CreateAssetRequest("other_asset", "Car", null, null, null)));
        AccountResponse car =
                service.create(
                        user(), new CreateAssetRequest("other_asset", "Car", null, "18000", null));
        assertThat(car.balance()).isEqualTo("18000.00");
        assertThat(car.valuationSource()).isNull();
        assertThat(car.updateReminder()).isEqualTo("quarterly");
    }

    @Test
    void refreshRevaluesOnlyStaleEstimates() {
        UUID stale = home("1 Main St, Austin, TX 78701", null, null).id();
        UUID fresh = home("2 Main St, Austin, TX 78701", null, null).id();
        UUID manual = home("3 Main St, Austin, TX 78701", "300000", null).id();
        age(stale, 31);
        age(fresh, 29);
        age(manual, 90);
        valuer.answer =
                Optional.of(
                        new PropertyEstimate(
                                new BigDecimal("500000"),
                                new BigDecimal("480000"),
                                new BigDecimal("520000")));

        TestHousehold.runWithNone(refresh::run);

        assertThat(accounts.findById(household, ownerId, stale).orElseThrow().balance())
                .isEqualByComparingTo("500000");
        assertThat(accounts.findById(household, ownerId, stale).orElseThrow().valuedOn())
                .isEqualTo(TODAY);
        assertThat(accounts.findById(household, ownerId, fresh).orElseThrow().balance())
                .isEqualByComparingTo("420000");
        assertThat(accounts.findById(household, ownerId, manual).orElseThrow().balance())
                .isEqualByComparingTo("300000");
        assertThat(sourceOf(manual)).isEqualTo("manual");
    }

    // The lookup runs outside the lock for up to 30 s; a value typed meanwhile must survive it.
    @Test
    void refreshNeverOverwritesAValueTypedDuringTheLookup() {
        UUID id = home("1 Main St, Austin, TX 78701", null, null).id();
        age(id, 31);
        valuer.calls = 0;
        valuer.duringCall =
                () ->
                        accountService.setBalance(
                                household, ownerId, id, new BalanceRequest("455000"));
        valuer.answer =
                Optional.of(
                        new PropertyEstimate(
                                new BigDecimal("500000"),
                                new BigDecimal("480000"),
                                new BigDecimal("520000")));

        TestHousehold.runWithNone(refresh::run);

        assertThat(valuer.calls).isEqualTo(1);
        assertThat(accounts.findById(household, ownerId, id).orElseThrow().balance())
                .isEqualByComparingTo("455000");
        assertThat(sourceOf(id)).isEqualTo("manual");
    }

    @Test
    void refreshKeepsTheOldValueWhenTheLookupFails() {
        UUID stale = home("1 Main St, Austin, TX 78701", null, null).id();
        age(stale, 40);
        valuer.answer = Optional.empty();

        TestHousehold.runWithNone(refresh::run);

        assertThat(accounts.findById(household, ownerId, stale).orElseThrow().balance())
                .isEqualByComparingTo("420000");
    }

    @Test
    void anEmptyLookupIsNotRetriedUntilTheNextDay() {
        UUID stale = home("1 Main St, Austin, TX 78701", null, null).id();
        age(stale, 40);
        valuer.answer = Optional.empty();
        valuer.calls = 0;

        TestHousehold.runWithNone(refresh::run);
        TestHousehold.runWithNone(refresh::run);

        assertThat(valuer.calls).isEqualTo(1);

        jdbc.sql("update accounts set valuation_attempted_on = :d where id = :id")
                .param("d", TODAY.minusDays(1))
                .param("id", stale)
                .update();
        TestHousehold.runWithNone(refresh::run);

        assertThat(valuer.calls).isEqualTo(2);
    }

    @Test
    void anOutageIsNotRetriedUntilTheNextDay() {
        UUID stale = home("1 Main St, Austin, TX 78701", null, null).id();
        age(stale, 40);
        valuer.failure = new ApiException(ErrorCode.PROVIDER_UNAVAILABLE, "down");
        valuer.calls = 0;

        TestHousehold.runWithNone(refresh::run);
        TestHousehold.runWithNone(refresh::run);

        assertThat(valuer.calls).isEqualTo(1);
        assertThat(accounts.findById(household, ownerId, stale).orElseThrow().balance())
                .isEqualByComparingTo("420000");
    }

    /** The owner as a controller sees them: admin of their household. */
    private CurrentUser user() {
        return new CurrentUser(ownerId, household, Role.ADMIN);
    }

    private void makeCanadian() {
        jdbc.sql("update users set home_currency = 'CAD' where id = :id")
                .param("id", ownerId)
                .update();
        // The household's currency is the one that counts once the owner has a household.
        jdbc.sql("update households set home_currency = 'CAD' where id = :id")
                .param("id", TestOwner.householdOf(jdbc, ownerId))
                .update();
    }

    @Test
    void lookupIsOffOnACanadianInstall() throws Exception {
        UUID us = home("1 Main St, Austin, TX 78701", null, null).id();
        age(us, 40);
        makeCanadian();
        valuer.calls = 0;

        mvc.perform(get("/api/v1/accounts/assets/options").with(asAdmin(ownerId, TestOwner.EMAIL)))
                .andExpect(jsonPath("$.addressLookup").value(false));
        mvc.perform(
                        post("/api/v1/accounts/assets/estimate")
                                .with(asAdmin(ownerId, TestOwner.EMAIL))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"address\":\"1 Main St, Toronto, ON\"}"))
                .andExpect(status().isNotFound())
                .andExpect(jsonPath("$.error").value("provider_not_configured"));
        mvc.perform(
                        post("/api/v1/accounts/assets")
                                .with(asAdmin(ownerId, TestOwner.EMAIL))
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"kind\":\"property\",\"name\":\"Home\","
                                                + "\"address\":\"1 Main St, Toronto, ON\"}"))
                .andExpect(jsonPath("$.error").value("provider_not_configured"));
        mvc.perform(
                        post("/api/v1/accounts/" + us + "/revalue")
                                .with(asAdmin(ownerId, TestOwner.EMAIL))
                                .with(csrf()))
                .andExpect(jsonPath("$.error").value("provider_not_configured"));
        TestHousehold.runWithNone(refresh::run);

        assertThat(valuer.calls).isZero();
    }

    @Test
    void lookupIsOnForAUsInstall() throws Exception {
        mvc.perform(get("/api/v1/accounts/assets/options").with(asAdmin(ownerId, TestOwner.EMAIL)))
                .andExpect(jsonPath("$.addressLookup").value(true));
    }

    private void age(UUID id, int days) {
        jdbc.sql("update accounts set valued_on = :d where id = :id")
                .param("d", TODAY.minusDays(days))
                .param("id", id)
                .update();
    }

    @Test
    void linkedLoanMustBeYourOpenDebt() {
        UUID cash =
                accountService
                        .createManual(
                                user(),
                                new CreateManualAccountRequest(
                                        "Checking",
                                        null,
                                        null,
                                        "cash",
                                        "10",
                                        null,
                                        null,
                                        null,
                                        null,
                                        null))
                        .id();
        UUID closed = debt("1000");
        accountService.close(household, ownerId, closed, TODAY);

        for (UUID bad : new UUID[] {cash, closed, UUID.randomUUID()}) {
            assertValidationFailed(() -> home("1 Main St, Austin, TX 78701", "400000", bad));
        }
    }

    @Test
    void newHomeCantLinkALinkedLoan() {
        UUID loan = debt("250000");
        home("1 Main St, Austin, TX 78701", "400000", loan);

        assertThatThrownBy(() -> home("2 Oak St, Austin, TX 78701", "300000", loan))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> {
                            assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED);
                            assertThat(e.fieldErrors().get(0).message())
                                    .isEqualTo("This loan is already linked to Home.");
                        });
    }

    @Test
    void aLoanCanBeLinkedLaterAndOnlyToAProperty() {
        UUID loan = debt("250000");
        AccountResponse r = home("1 Main St, Austin, TX 78701", null, null);

        AccountResponse after =
                accountService.update(
                        household,
                        ownerId,
                        r.id(),
                        new UpdateAccountRequest(
                                null, null, null, null, null, null, null, null, loan, null, null,
                                null, null, null, null));

        assertThat(after.linkedLoanId()).isEqualTo(loan);
        assertValidationFailed(
                () ->
                        accountService.update(
                                household,
                                ownerId,
                                loan,
                                new UpdateAccountRequest(
                                        null, null, null, null, null, null, null, null, loan, null,
                                        null, null, null, null, null)));
    }

    @Test
    void equityIsValueMinusTheLinkedLoan() throws Exception {
        UUID loan = debt("250000");
        AccountResponse r = home("1 Main St, Austin, TX 78701", null, loan);

        mvc.perform(get("/api/v1/net-worth").with(asAdmin(ownerId, TestOwner.EMAIL)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.groups[4].accounts[0].id").value(r.id().toString()))
                .andExpect(jsonPath("$.groups[4].accounts[0].equity").value("170000.00"));
        mvc.perform(get("/api/v1/net-worth").with(asAdmin(ownerId, TestOwner.EMAIL)))
                .andExpect(jsonPath("$.groups[3].accounts[0].equity").doesNotExist());
    }

    @Test
    void assetsCountInNetWorthUnderProperty() throws Exception {
        home("1 Main St, Austin, TX 78701", null, null);
        service.create(user(), new CreateAssetRequest("other_asset", "Car", null, "18000", null));

        mvc.perform(get("/api/v1/net-worth").with(asAdmin(ownerId, TestOwner.EMAIL)))
                .andExpect(jsonPath("$.total").value("438000.00"))
                .andExpect(jsonPath("$.groups[4].key").value("property"))
                .andExpect(jsonPath("$.groups[4].total").value("438000.00"))
                .andExpect(jsonPath("$.groups[4].accounts.length()").value(2));
    }

    private String debtTypeOf(UUID id) {
        return jdbc.sql("select debt_type from accounts where id = :id")
                .param("id", id)
                .query(String.class)
                .single();
    }

    private UUID cardDebt() {
        return accountService
                .createManual(
                        user(),
                        new CreateManualAccountRequest(
                                "Odd loan",
                                null,
                                null,
                                "debt",
                                "1000",
                                "6.5",
                                null,
                                null,
                                null,
                                "other"))
                .id();
    }

    @Test
    void aLoanLinkedWhenTheHomeIsCreatedBecomesAMortgage() {
        UUID loan = cardDebt();

        home("1 Main St, Austin, TX 78701", "400000", loan);

        assertThat(debtTypeOf(loan)).isEqualTo("mortgage");
    }

    @Test
    void aLoanLinkedLaterBecomesAMortgage() {
        UUID loan = cardDebt();
        AccountResponse r = home("1 Main St, Austin, TX 78701", "400000", null);

        accountService.update(
                household,
                ownerId,
                r.id(),
                new UpdateAccountRequest(
                        null, null, null, null, null, null, null, null, loan, null, null, null,
                        null, null, null));

        assertThat(debtTypeOf(loan)).isEqualTo("mortgage");
    }
}
