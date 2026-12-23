package com.rankedfinance.categories;

import static com.rankedfinance.TestOwner.asAdmin;
import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.security.test.web.servlet.request.SecurityMockMvcRequestPostProcessors.csrf;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.patch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import com.jayway.jsonpath.JsonPath;
import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.categories.TransferMatcher.Pair;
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
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import org.springframework.test.web.servlet.request.RequestPostProcessor;

@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class ReviewControllerTest {

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired UserRepository users;
    @Autowired AccountRepository accounts;
    @Autowired CategoryRepository categories;
    @Autowired TransferSuggestionRepository suggestions;
    @Autowired MonthlyTotalsRepository monthlyTotals;

    UUID ownerId;
    UUID checking;
    RequestPostProcessor owner;

    @BeforeEach
    void setUp() {
        ownerId = TestOwner.create(jdbc);
        TestHousehold.enter(TestOwner.householdOf(jdbc, ownerId));
        owner = asAdmin(ownerId, TestOwner.EMAIL);
        checking = account("Checking");
    }

    @AfterEach
    void deleteEverything() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private UUID account(String name) {
        return account(name, AccountKind.CASH);
    }

    private UUID account(String name, AccountKind kind) {
        return accounts.insertManual(
                TestOwner.householdOf(jdbc, ownerId),
                ownerId,
                new NewManualAccount(
                        name,
                        null,
                        null,
                        kind,
                        "USD",
                        kind == AccountKind.DEBT ? new BigDecimal("6.50") : null,
                        null,
                        UpdateReminder.MONTHLY));
    }

    private UUID add(
            UUID accountId,
            String date,
            String amount,
            String merchant,
            boolean pending,
            String categoryKey) {
        UUID id = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into transactions (id, household_id, account_id, provider_transaction_id,
                          date, amount, currency, pending, description, merchant, category_id,
                          category_source, merchant_key)
                        values (:id, (select household_id from accounts where id = :a), :a, :p, :date, :amount, 'USD', :pending, :d, :m, :c, 'none',
                          :k)
                        """)
                .param("id", id)
                .param("a", accountId)
                .param("p", id.toString())
                .param("date", LocalDate.parse(date))
                .param("amount", new BigDecimal(amount))
                .param("pending", pending)
                .param("d", merchant == null ? "card purchase" : merchant + " 123")
                .param("m", merchant)
                // What the categorizer stores for a synced row.
                .param(
                        "k",
                        MerchantKey.of(
                                merchant, merchant == null ? "card purchase" : merchant + " 123"))
                .param("c", categories.findByKey(categoryKey).orElseThrow().id())
                .update();
        return id;
    }

    private UUID uncategorized(String date, String merchant) {
        return add(checking, date, "-4.50", merchant, false, "uncategorized");
    }

    private ResultActions fetch(String url) throws Exception {
        return mvc.perform(get(url).with(owner));
    }

    private ResultActions send(MockHttpServletRequestBuilder request, String json)
            throws Exception {
        return mvc.perform(
                request.with(owner)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(json));
    }

    private String categoryOf(UUID id) {
        return jdbc.sql(
                        "select c.key from transactions t join categories c on c.id = t.category_id"
                                + " where t.id = :id")
                .param("id", id)
                .query(String.class)
                .single();
    }

    private String sourceOf(UUID id) {
        return jdbc.sql("select category_source from transactions where id = :id")
                .param("id", id)
                .query(String.class)
                .single();
    }

    @Test
    void categoriesComeGroupedInOrder() throws Exception {
        String body =
                fetch("/api/v1/categories")
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        List<String> groups = JsonPath.read(body, "$[*].key");
        assertThat(groups).isNotEmpty().doesNotHaveDuplicates();
        List<String> keys = JsonPath.read(body, "$[*].categories[*].key");
        assertThat(keys).contains("food.coffee");
    }

    @Test
    void uncategorizedIsNotOfferedAsAChoice() throws Exception {
        String body =
                fetch("/api/v1/categories")
                        .andExpect(status().isOk())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        List<String> keys = JsonPath.read(body, "$[*].categories[*].key");
        assertThat(keys).doesNotContain("uncategorized");
        List<List<?>> perGroup = JsonPath.read(body, "$[*].categories");
        assertThat(perGroup).allSatisfy(categories -> assertThat(categories).isNotEmpty());
    }

    @Test
    void uncategorizedListIsPagedByDate() throws Exception {
        uncategorized("2026-11-03", "A SHOP");
        UUID middle = uncategorized("2026-11-02", "B SHOP");
        UUID oldest = uncategorized("2026-11-01", "C SHOP");

        String first =
                fetch("/api/v1/review/uncategorized?limit=2")
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.items.length()").value(2))
                        .andExpect(jsonPath("$.items[1].id").value(middle.toString()))
                        .andExpect(jsonPath("$.items[0].amount").value("-4.50"))
                        .andExpect(jsonPath("$.items[0].currency").isNotEmpty())
                        .andExpect(jsonPath("$.items[0].categoryKey").value("uncategorized"))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        String cursor = JsonPath.read(first, "$.next");

        fetch("/api/v1/review/uncategorized?limit=2&before=" + cursor)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.items.length()").value(1))
                .andExpect(jsonPath("$.items[0].id").value(oldest.toString()))
                .andExpect(jsonPath("$.next").doesNotExist());
    }

    @Test
    void aMalformedCursorIsRejected() throws Exception {
        fetch("/api/v1/review/uncategorized?before=nonsense")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("before"));
    }

    @Test
    void pendingRowsAreNotInTheReviewList() throws Exception {
        uncategorized("2026-11-02", "A SHOP");
        add(checking, "2026-11-03", "-9.00", "PENDING SHOP", true, "uncategorized");

        fetch("/api/v1/review/uncategorized").andExpect(jsonPath("$.items.length()").value(1));
        fetch("/api/v1/review/count").andExpect(jsonPath("$.uncategorized").value(1));
    }

    @Test
    void alwaysForMerchantRecategorizesTheOthers() throws Exception {
        UUID first = uncategorized("2026-11-02", "BLUE BOTTLE");
        UUID second = uncategorized("2026-11-03", "BLUE BOTTLE");

        send(
                        patch("/api/v1/transactions/" + first + "/category"),
                        "{\"categoryKey\":\"food.coffee\",\"alwaysForMerchant\":true}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categoryKey").value("food.coffee"))
                .andExpect(jsonPath("$.categorySource").value("USER"));

        assertThat(categoryOf(first)).isEqualTo("food.coffee");
        assertThat(sourceOf(first)).isEqualTo("user");
        assertThat(categoryOf(second)).isEqualTo("food.coffee");
        assertThat(sourceOf(second)).isEqualTo("user_rule");
        fetch("/api/v1/review/count").andExpect(jsonPath("$.uncategorized").value(0));
    }

    @Test
    void changingOnlyOneRowLeavesTheOthers() throws Exception {
        UUID first = uncategorized("2026-11-02", "BLUE BOTTLE");
        UUID second = uncategorized("2026-11-03", "BLUE BOTTLE");

        send(
                        patch("/api/v1/transactions/" + first + "/category"),
                        "{\"categoryKey\":\"food.coffee\",\"alwaysForMerchant\":false}")
                .andExpect(status().isOk());

        assertThat(categoryOf(first)).isEqualTo("food.coffee");
        assertThat(categoryOf(second)).isEqualTo("uncategorized");
    }

    @Test
    void unknownCategoryIsRejected() throws Exception {
        UUID id = uncategorized("2026-11-02", "A SHOP");
        send(
                        patch("/api/v1/transactions/" + id + "/category"),
                        "{\"categoryKey\":\"nope\",\"alwaysForMerchant\":false}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("categoryKey"));
    }

    @Test
    void aBlankCategoryIsRejected() throws Exception {
        UUID id = uncategorized("2026-11-02", "A SHOP");
        send(
                        patch("/api/v1/transactions/" + id + "/category"),
                        "{\"categoryKey\":\"\",\"alwaysForMerchant\":false}")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("categoryKey"));
    }

    @Test
    void changingACategoryNeedsCsrf() throws Exception {
        UUID id = uncategorized("2026-11-02", "A SHOP");
        mvc.perform(
                        patch("/api/v1/transactions/" + id + "/category")
                                .with(owner)
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"categoryKey\":\"food.coffee\",\"alwaysForMerchant\":false}"))
                .andExpect(status().isForbidden());
        assertThat(categoryOf(id)).isEqualTo("uncategorized");
    }

    @Test
    void anotherUsersTransactionIsNotFound() throws Exception {
        // The database allows one user, so a second user row can't exist. Instead the session
        // belongs to someone other than the row's owner, which is what the user_id scope guards.
        UUID id = uncategorized("2026-11-02", "A SHOP");
        RequestPostProcessor stranger =
                asAdmin(
                        TestOwner.createPerson(jdbc, "stranger@example.com", "Stranger"),
                        "stranger@example.com");
        mvc.perform(
                        patch("/api/v1/transactions/" + id + "/category")
                                .with(stranger)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(
                                        "{\"categoryKey\":\"food.coffee\",\"alwaysForMerchant\":false}"))
                .andExpect(status().isNotFound());
        assertThat(categoryOf(id)).isEqualTo("uncategorized");
    }

    @Test
    void anUnknownTransactionIsNotFound() throws Exception {
        send(
                        patch("/api/v1/transactions/" + UUID.randomUUID() + "/category"),
                        "{\"categoryKey\":\"food.coffee\",\"alwaysForMerchant\":false}")
                .andExpect(status().isNotFound());
    }

    @Test
    void transferGroupsListTheClosestCandidateFirst() throws Exception {
        UUID savings = account("Savings");
        UUID out = add(checking, "2026-11-10", "-500.00", null, false, "uncategorized");
        UUID far = add(savings, "2026-11-13", "500.00", null, false, "uncategorized");
        UUID near = add(savings, "2026-11-11", "500.00", null, false, "uncategorized");
        suggestions.saveOpen(
                TestOwner.householdOf(jdbc, ownerId),
                List.of(new Pair(out, far), new Pair(out, near)));

        String body =
                fetch("/api/v1/review/transfers")
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.items.length()").value(1))
                        .andExpect(jsonPath("$.items[0].out.id").value(out.toString()))
                        .andExpect(jsonPath("$.items[0].out.accountName").value("Checking"))
                        .andExpect(
                                jsonPath("$.items[0].candidates[0].in.id").value(near.toString()))
                        .andExpect(jsonPath("$.items[0].candidates[1].in.id").value(far.toString()))
                        .andExpect(jsonPath("$.next").doesNotExist())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        assertThat(JsonPath.<String>read(body, "$.items[0].candidates[0].suggestionId"))
                .isNotBlank();
        fetch("/api/v1/review/count").andExpect(jsonPath("$.transfers").value(1));
    }

    @Test
    void transferCardsArePagedByTheOutflowsDate() throws Exception {
        UUID savings = account("Savings");
        // Three outflows, two on the same date, each with two candidate inflows.
        UUID newest = add(checking, "2026-11-12", "-300.00", null, false, "uncategorized");
        UUID sameDayA = add(checking, "2026-11-10", "-200.00", null, false, "uncategorized");
        UUID sameDayB = add(checking, "2026-11-10", "-100.00", null, false, "uncategorized");
        List<Pair> pairs = new java.util.ArrayList<>();
        for (UUID out : List.of(newest, sameDayA, sameDayB)) {
            String amount =
                    jdbc.sql("select (-amount)::text from transactions where id = :id")
                            .param("id", out)
                            .query(String.class)
                            .single();
            pairs.add(
                    new Pair(
                            out, add(savings, "2026-11-11", amount, null, false, "uncategorized")));
            pairs.add(
                    new Pair(
                            out, add(savings, "2026-11-13", amount, null, false, "uncategorized")));
        }
        suggestions.saveOpen(TestOwner.householdOf(jdbc, ownerId), pairs);

        String first =
                fetch("/api/v1/review/transfers?limit=2")
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.items.length()").value(2))
                        .andExpect(jsonPath("$.items[0].out.id").value(newest.toString()))
                        .andExpect(jsonPath("$.items[0].candidates.length()").value(2))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        String cursor = JsonPath.read(first, "$.next");
        String second =
                fetch("/api/v1/review/transfers?limit=2&before=" + cursor)
                        .andExpect(status().isOk())
                        .andExpect(jsonPath("$.items.length()").value(1))
                        .andExpect(jsonPath("$.items[0].candidates.length()").value(2))
                        .andExpect(jsonPath("$.next").doesNotExist())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        assertThat(
                        List.of(
                                JsonPath.<String>read(first, "$.items[1].out.id"),
                                JsonPath.<String>read(second, "$.items[0].out.id")))
                .containsExactlyInAnyOrder(sameDayA.toString(), sameDayB.toString());
        fetch("/api/v1/review/count").andExpect(jsonPath("$.transfers").value(3));
    }

    @Test
    void aMalformedTransferCursorIsRejected() throws Exception {
        fetch("/api/v1/review/transfers?before=nonsense")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(jsonPath("$.errors[0].field").value("before"));
    }

    @Test
    void confirmingATransferTakesItOutOfTheCount() throws Exception {
        UUID savings = account("Savings");
        UUID out = add(checking, "2026-11-10", "-500.00", null, false, "uncategorized");
        UUID in = add(savings, "2026-11-11", "500.00", null, false, "uncategorized");
        suggestions.saveOpen(TestOwner.householdOf(jdbc, ownerId), List.of(new Pair(out, in)));
        UUID suggestion = suggestions.open(TestOwner.householdOf(jdbc, ownerId)).getFirst().id();

        fetch("/api/v1/review/count").andExpect(jsonPath("$.transfers").value(1));
        send(post("/api/v1/transfers/" + suggestion + "/confirm"), "")
                .andExpect(status().isNoContent());
        fetch("/api/v1/review/count")
                .andExpect(jsonPath("$.transfers").value(0))
                .andExpect(jsonPath("$.uncategorized").value(0));
        send(post("/api/v1/transfers/" + suggestion + "/confirm"), "")
                .andExpect(status().isConflict());
    }

    @Test
    void dismissingATransferTakesItOutOfTheList() throws Exception {
        UUID savings = account("Savings");
        UUID out = add(checking, "2026-11-10", "-500.00", null, false, "uncategorized");
        UUID in = add(savings, "2026-11-11", "500.00", null, false, "uncategorized");
        suggestions.saveOpen(TestOwner.householdOf(jdbc, ownerId), List.of(new Pair(out, in)));
        UUID suggestion = suggestions.open(TestOwner.householdOf(jdbc, ownerId)).getFirst().id();

        send(post("/api/v1/transfers/" + suggestion + "/dismiss"), "")
                .andExpect(status().isNoContent());
        fetch("/api/v1/review/transfers").andExpect(jsonPath("$.items.length()").value(0));
    }

    private String patchBody(String key, boolean always) {
        return "{\"categoryKey\":\"" + key + "\",\"alwaysForMerchant\":" + always + "}";
    }

    @Test
    void aGroupCategoryIsRejected() throws Exception {
        UUID id = uncategorized("2026-11-02", "A SHOP");
        send(patch("/api/v1/transactions/" + id + "/category"), patchBody("food", false))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("categoryKey"));
        assertThat(categoryOf(id)).isEqualTo("uncategorized");
    }

    @Test
    void uncategorizedCannotBeSetByHand() throws Exception {
        UUID id = uncategorized("2026-11-02", "A SHOP");
        send(patch("/api/v1/transactions/" + id + "/category"), patchBody("uncategorized", false))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("categoryKey"));
        assertThat(sourceOf(id)).isEqualTo("none");
    }

    @Test
    void omittingAlwaysForMerchantMeansNo() throws Exception {
        UUID first = uncategorized("2026-11-02", "BLUE BOTTLE");
        UUID second = uncategorized("2026-11-03", "BLUE BOTTLE");
        send(
                        patch("/api/v1/transactions/" + first + "/category"),
                        "{\"categoryKey\":\"food.coffee\"}")
                .andExpect(status().isOk());
        assertThat(categoryOf(second)).isEqualTo("uncategorized");
    }

    @Test
    void aRuleNeedsAMerchantKey() throws Exception {
        UUID id = uncategorized("2026-11-02", "A SHOP");
        jdbc.sql(
                        "update transactions set merchant = null, description = '12345', merchant_key = '' where id = :id")
                .param("id", id)
                .update();
        send(patch("/api/v1/transactions/" + id + "/category"), patchBody("food.coffee", true))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.errors[0].field").value("alwaysForMerchant"));
        assertThat(categoryOf(id)).isEqualTo("uncategorized");
        assertThat(
                        jdbc.sql("select count(*) from category_rules where household_id = :h")
                                .param("h", TestOwner.householdOf(jdbc, ownerId))
                                .query(Integer.class)
                                .single())
                .isZero();
    }

    private BigDecimal monthTotal(String month, String categoryKey) {
        return jdbc.sql(
                        """
                        select coalesce(sum(m.amount), 0) from monthly_totals m
                        join categories c on c.id = m.category_id
                        where m.household_id = :u and m.month = :month and c.key = :key
                        """)
                .param("u", TestOwner.householdOf(jdbc, ownerId))
                .param("month", LocalDate.parse(month))
                .param("key", categoryKey)
                .query(BigDecimal.class)
                .single();
    }

    @Test
    void alwaysForMerchantLeavesHandSetRowsAloneAndUpdatesBothMonths() throws Exception {
        UUID october = uncategorized("2026-10-20", "BLUE BOTTLE");
        UUID november = uncategorized("2026-11-02", "BLUE BOTTLE");
        UUID handSet = add(checking, "2026-11-05", "-4.50", "BLUE BOTTLE", false, "uncategorized");
        jdbc.sql(
                        "update transactions set category_id = :c, category_source = 'user'"
                                + " where id = :id")
                .param("c", categories.findByKey("shopping.clothing").orElseThrow().id())
                .param("id", handSet)
                .update();

        send(patch("/api/v1/transactions/" + october + "/category"), patchBody("food.coffee", true))
                .andExpect(status().isOk());

        assertThat(categoryOf(october)).isEqualTo("food.coffee");
        assertThat(categoryOf(november)).isEqualTo("food.coffee");
        assertThat(sourceOf(november)).isEqualTo("user_rule");
        assertThat(categoryOf(handSet)).isEqualTo("shopping.clothing");
        assertThat(sourceOf(handSet)).isEqualTo("user");
        assertThat(monthTotal("2026-10-01", "food.coffee")).isEqualByComparingTo("-4.50");
        assertThat(monthTotal("2026-10-01", "uncategorized")).isZero();
        assertThat(monthTotal("2026-11-01", "food.coffee")).isEqualByComparingTo("-4.50");
        assertThat(monthTotal("2026-11-01", "uncategorized")).isZero();
    }

    @Test
    void handPickedLoanBillOnADebtAccountInflowStaysOutOfSpending() throws Exception {
        UUID mortgage = account("Mortgage", AccountKind.DEBT);
        UUID bill =
                add(checking, "2026-11-01", "-2150.00", "LOAN SERVICER", false, "uncategorized");
        UUID arrived =
                add(mortgage, "2026-11-01", "2150.00", "PAYMENT THANK YOU", false, "uncategorized");
        send(
                        patch("/api/v1/transactions/" + bill + "/category"),
                        patchBody("housing.mortgage", false))
                .andExpect(status().isOk());

        send(
                        patch("/api/v1/transactions/" + arrived + "/category"),
                        patchBody("housing.mortgage", false))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.categoryKey").value("transfer.payment_received"))
                .andExpect(jsonPath("$.categorySource").value("USER"));

        assertThat(categoryOf(arrived)).isEqualTo("transfer.payment_received");
        assertThat(sourceOf(arrived)).isEqualTo("user");
        assertThat(
                        monthlyTotals
                                .summary(
                                        TestOwner.householdOf(jdbc, ownerId),
                                        java.time.YearMonth.of(2026, 11))
                                .spending())
                .isEqualByComparingTo("2150.00");
    }

    @Test
    void recategorizingIntoSpendingDropsItsTransferCard() throws Exception {
        UUID savings = account("Savings");
        UUID out = add(checking, "2026-11-10", "-500.00", "A SHOP", false, "uncategorized");
        UUID in = add(savings, "2026-11-11", "500.00", null, false, "uncategorized");
        suggestions.saveOpen(TestOwner.householdOf(jdbc, ownerId), List.of(new Pair(out, in)));

        send(patch("/api/v1/transactions/" + out + "/category"), patchBody("food.coffee", false))
                .andExpect(status().isOk());

        fetch("/api/v1/review/count").andExpect(jsonPath("$.transfers").value(0));
    }

    @Test
    void recategorizingIntoATransferProposesACard() throws Exception {
        UUID savings = account("Savings");
        UUID out = add(checking, "2026-11-10", "-500.00", "A SHOP", false, "food.coffee");
        add(savings, "2026-11-11", "500.00", null, false, "uncategorized");

        send(
                        patch("/api/v1/transactions/" + out + "/category"),
                        patchBody("transfer.between_accounts", false))
                .andExpect(status().isOk());

        fetch("/api/v1/review/count").andExpect(jsonPath("$.transfers").value(1));
    }

    @Test
    void aNewRuleProposesCardsForTheRowsItRecategorizes() throws Exception {
        UUID savings = account("Savings");
        UUID first = add(checking, "2026-10-01", "-75.00", "ACME MOVE", false, "food.coffee");
        add(checking, "2026-11-10", "-500.00", "ACME MOVE", false, "food.coffee");
        add(savings, "2026-11-11", "500.00", null, false, "uncategorized");

        send(
                        patch("/api/v1/transactions/" + first + "/category"),
                        patchBody("transfer.between_accounts", true))
                .andExpect(status().isOk());

        fetch("/api/v1/review/count").andExpect(jsonPath("$.transfers").value(1));
    }

    @Test
    void rowsOnTheSameDateAreNeitherSkippedNorRepeated() throws Exception {
        UUID a = uncategorized("2026-11-02", "A SHOP");
        UUID b = uncategorized("2026-11-02", "B SHOP");
        String first =
                fetch("/api/v1/review/uncategorized?limit=1")
                        .andExpect(jsonPath("$.items.length()").value(1))
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        String cursor = JsonPath.read(first, "$.next");
        String second =
                fetch("/api/v1/review/uncategorized?limit=1&before=" + cursor)
                        .andExpect(jsonPath("$.items.length()").value(1))
                        .andExpect(jsonPath("$.next").doesNotExist())
                        .andReturn()
                        .getResponse()
                        .getContentAsString();
        assertThat(
                        List.of(
                                JsonPath.<String>read(first, "$.items[0].id"),
                                JsonPath.<String>read(second, "$.items[0].id")))
                .containsExactlyInAnyOrder(a.toString(), b.toString());
    }
}
