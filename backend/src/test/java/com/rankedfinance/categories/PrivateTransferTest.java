package com.rankedfinance.categories;

import static com.rankedfinance.TestOwner.asAdmin;
import static com.rankedfinance.TestOwner.asMember;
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
import com.rankedfinance.common.Visibility;
import java.math.BigDecimal;
import java.time.LocalDate;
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
import org.springframework.test.web.servlet.request.RequestPostProcessor;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Money moving between a shared and a private account is a transfer, never spending or income.
 * Matching sees every account of the household; anyone but the private account's owner sees only
 * the shared side, marked {@code transferCounterpart: "private"}, and never the private account's
 * name, balance, or transactions. A suggestion that touches a private account belongs to its owner.
 */
@SpringBootTest
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
class PrivateTransferTest {

    static final LocalDate DAY = LocalDate.of(2026, 11, 10);
    static final String SECRET = "Secret Stash";

    @Autowired MockMvc mvc;
    @Autowired JdbcClient jdbc;
    @Autowired AccountRepository accounts;
    @Autowired CategoryRepository categories;
    @Autowired TransferService transfers;
    @Autowired MonthlyTotalsRepository monthlyTotals;
    @Autowired TransactionTemplate transaction;

    UUID admin;
    UUID member;
    UUID household;
    UUID joint;
    UUID stash;
    RequestPostProcessor asAdmin;
    RequestPostProcessor asMember;

    @BeforeEach
    void setUp() {
        admin = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, admin);
        TestHousehold.enter(household);
        member = TestOwner.addMember(jdbc, household, "member@example.com", "Sam");
        asAdmin = asAdmin(admin, TestOwner.EMAIL);
        asMember = asMember(member, "member@example.com");
        joint = account(admin, "Joint", Visibility.SHARED);
        stash = account(member, SECRET, Visibility.PRIVATE);
    }

    @AfterEach
    void deleteEverything() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private UUID account(UUID owner, String name, String visibility) {
        return accounts.insertManual(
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
                        UpdateReminder.MONTHLY,
                        null,
                        visibility));
    }

    private UUID add(UUID accountId, UUID owner, String amount, String categoryKey) {
        UUID id = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into transactions (id, household_id, account_id,
                          provider_transaction_id, date, amount, currency, pending, description,
                          merchant, merchant_key, category_id, category_source)
                        values (:id, :h, :a, :p, :date, :amount, 'USD', false, 'MOVE 123',
                          'Move', 'MOVE', :c, 'none')
                        """)
                .param("id", id)
                .param("h", household)
                .param("a", accountId)
                .param("p", id.toString())
                .param("date", DAY)
                .param("amount", new BigDecimal(amount))
                .param("c", categories.findByKey(categoryKey).orElseThrow().id())
                .update();
        return id;
    }

    /** A shared outflow and a private inflow of the same amount, suggested as a transfer. */
    private record Move(UUID out, UUID in, UUID suggestionId) {}

    private Move suggestedMove() {
        UUID out = add(joint, admin, "-100.00", Category.UNCATEGORIZED_KEY);
        UUID in = add(stash, member, "100.00", Category.UNCATEGORIZED_KEY);
        transaction.executeWithoutResult(s -> transfers.suggest(household, Set.of(out, in)));
        UUID suggestionId =
                jdbc.sql(
                                """
                                select id from transfer_suggestions
                                where out_transaction_id = :out and in_transaction_id = :in
                                  and state = 'open'
                                """)
                        .param("out", out)
                        .param("in", in)
                        .query(UUID.class)
                        .single();
        return new Move(out, in, suggestionId);
    }

    private String body(RequestPostProcessor who, String url) throws Exception {
        return mvc.perform(get(url).with(who))
                .andExpect(status().isOk())
                .andReturn()
                .getResponse()
                .getContentAsString();
    }

    private UUID pairOf(UUID id) {
        return jdbc.sql("select transfer_pair_id from transactions where id = :id")
                .param("id", id)
                .query((rs, n) -> rs.getObject(1, UUID.class))
                .list()
                .getFirst();
    }

    private String categoryOf(UUID id) {
        return jdbc.sql(
                        "select c.key from transactions t join categories c on c.id = t.category_id"
                                + " where t.id = :id")
                .param("id", id)
                .query(String.class)
                .single();
    }

    private BigDecimal spending() {
        transaction.executeWithoutResult(
                s -> monthlyTotals.recompute(household, Set.of(YearMonth.from(DAY))));
        return monthlyTotals.summary(household, YearMonth.from(DAY)).spending();
    }

    @Test
    void monthlyTotalsExcludePrivateAccounts() {
        add(joint, admin, "-20.00", "food.groceries");
        add(stash, member, "-50.00", "food.groceries");

        assertThat(spending()).isEqualByComparingTo("20.00");
    }

    @Test
    void sharedToPrivateMoveIsATransferNotSpending() throws Exception {
        Move move = suggestedMove();

        mvc.perform(
                        post("/api/v1/transfers/" + move.suggestionId() + "/confirm")
                                .with(asMember)
                                .with(csrf()))
                .andExpect(status().isNoContent());

        assertThat(pairOf(move.out())).isEqualTo(move.in());
        assertThat(categoryOf(move.out())).isEqualTo("transfer.between_accounts");
        assertThat(spending()).isEqualByComparingTo("0.00");
        assertThat(monthlyTotals.summary(household, YearMonth.from(DAY)).income())
                .isEqualByComparingTo("0.00");
    }

    @Test
    void othersSeeMovedToAPrivateAccountWithoutItsName() throws Exception {
        Move move = suggestedMove();
        mvc.perform(
                        post("/api/v1/transfers/" + move.suggestionId() + "/confirm")
                                .with(asMember)
                                .with(csrf()))
                .andExpect(status().isNoContent());

        String adminView = body(asAdmin, "/api/v1/accounts/" + joint + "/transactions");
        assertThat(JsonPath.<List<String>>read(adminView, "$.items[*].id"))
                .containsExactly(move.out().toString());
        assertThat(JsonPath.<String>read(adminView, "$.items[0].transferCounterpart"))
                .isEqualTo("private");
        assertThat(adminView).doesNotContain(SECRET, stash.toString(), move.in().toString());

        // The owner of the private side sees an ordinary transfer between their accounts.
        String memberView = body(asMember, "/api/v1/accounts/" + joint + "/transactions");
        assertThat(JsonPath.<Object>read(memberView, "$.items[0].transferCounterpart")).isNull();
        // And the private side itself stays theirs alone.
        mvc.perform(get("/api/v1/accounts/" + stash + "/transactions").with(asAdmin))
                .andExpect(status().isNotFound());
    }

    @Test
    void crossLineSuggestionIsListedOnlyForThePrivateOwner() throws Exception {
        Move move = suggestedMove();

        String memberCards = body(asMember, "/api/v1/review/transfers");
        assertThat(JsonPath.<List<String>>read(memberCards, "$.items[*].out.id"))
                .containsExactly(move.out().toString());
        mvc.perform(get("/api/v1/review/count").with(asMember))
                .andExpect(jsonPath("$.transfers").value(1));

        String adminCards = body(asAdmin, "/api/v1/review/transfers");
        assertThat(JsonPath.<List<Object>>read(adminCards, "$.items")).isEmpty();
        assertThat(adminCards).doesNotContain(SECRET);
        mvc.perform(get("/api/v1/review/count").with(asAdmin))
                .andExpect(jsonPath("$.transfers").value(0))
                .andExpect(jsonPath("$.uncategorized").value(1));

        // Until the owner answers, the shared side is an ordinary uncategorized outflow for
        // everyone; the private side is in its owner's Review only.
        String adminQueue = body(asAdmin, "/api/v1/review/uncategorized");
        assertThat(JsonPath.<List<String>>read(adminQueue, "$.items[*].id"))
                .containsExactly(move.out().toString());
        String memberQueue = body(asMember, "/api/v1/review/uncategorized");
        assertThat(JsonPath.<List<String>>read(memberQueue, "$.items[*].id"))
                .containsExactlyInAnyOrder(move.out().toString(), move.in().toString());
    }

    @Test
    void othersCannotAnswerACrossLineSuggestion() throws Exception {
        Move move = suggestedMove();

        mvc.perform(
                        post("/api/v1/transfers/" + move.suggestionId() + "/confirm")
                                .with(asAdmin)
                                .with(csrf()))
                .andExpect(status().isNotFound());
        mvc.perform(
                        post("/api/v1/transfers/" + move.suggestionId() + "/dismiss")
                                .with(asAdmin)
                                .with(csrf()))
                .andExpect(status().isNotFound());
        // Nor recategorize the private side.
        mvc.perform(
                        patch("/api/v1/transactions/" + move.in() + "/category")
                                .with(asAdmin)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content("{\"categoryKey\":\"food.groceries\"}"))
                .andExpect(status().isNotFound());

        assertThat(pairOf(move.out())).isNull();
        assertThat(
                        jdbc.sql("select state from transfer_suggestions where id = :id")
                                .param("id", move.suggestionId())
                                .query(String.class)
                                .single())
                .isEqualTo("open");
        assertThat(categoryOf(move.in())).isEqualTo(Category.UNCATEGORIZED_KEY);
    }

    @Test
    void handPairingRequiresOwningThePrivateSide() throws Exception {
        // Seven days apart: too far for a suggestion, so only a hand pairing can join them.
        UUID out = add(joint, admin, "-80.00", "shopping.general");
        UUID in = add(stash, member, "80.00", Category.UNCATEGORIZED_KEY);
        jdbc.sql("update transactions set date = :d where id = :id")
                .param("d", DAY.plusDays(7))
                .param("id", in)
                .update();
        String pair =
                """
                {"outTransactionId":"%s","inTransactionId":"%s"}
                """
                        .formatted(out, in);

        mvc.perform(
                        post("/api/v1/transfers/pair")
                                .with(asAdmin)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(pair))
                .andExpect(status().isNotFound());
        assertThat(pairOf(out)).isNull();

        mvc.perform(
                        post("/api/v1/transfers/pair")
                                .with(asMember)
                                .with(csrf())
                                .contentType(MediaType.APPLICATION_JSON)
                                .content(pair))
                .andExpect(status().isNoContent());
        assertThat(pairOf(out)).isEqualTo(in);
        assertThat(pairOf(in)).isEqualTo(out);
        assertThat(categoryOf(out)).isEqualTo("transfer.between_accounts");
        assertThat(spending()).isEqualByComparingTo("0.00");

        String adminView = body(asAdmin, "/api/v1/accounts/" + joint + "/transactions");
        assertThat(JsonPath.<String>read(adminView, "$.items[0].transferCounterpart"))
                .isEqualTo("private");
    }

    private org.springframework.test.web.servlet.ResultActions pairByHand(
            RequestPostProcessor viewer, UUID out, UUID in) throws Exception {
        return mvc.perform(
                post("/api/v1/transfers/pair")
                        .with(viewer)
                        .with(csrf())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(
                                """
                                {"outTransactionId":"%s","inTransactionId":"%s"}
                                """
                                        .formatted(out, in)));
    }

    /** A line of a split: a child row of {@code parent}, on the parent's account. */
    private UUID addLine(UUID parent, UUID accountId, String amount) {
        UUID id = add(accountId, admin, amount, "shopping.general");
        jdbc.sql("update transactions set parent_transaction_id = :p where id = :id")
                .param("p", parent)
                .param("id", id)
                .update();
        return id;
    }

    @Test
    void handPairingNeedsAmountsThatCancel() throws Exception {
        UUID out = add(joint, admin, "-80.00", "shopping.general");
        UUID in = add(stash, member, "79.00", Category.UNCATEGORIZED_KEY);

        pairByHand(asMember, out, in)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"));
        assertThat(pairOf(out)).isNull();
    }

    @Test
    void handPairingRefusesARowAlreadyPaired() throws Exception {
        UUID savings = account(admin, "Savings", Visibility.SHARED);
        UUID out = add(joint, admin, "-80.00", "shopping.general");
        UUID in = add(savings, admin, "80.00", Category.UNCATEGORIZED_KEY);
        pairByHand(asAdmin, out, in).andExpect(status().isNoContent());
        UUID other = add(joint, admin, "-80.00", "shopping.general");

        pairByHand(asAdmin, other, in)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("conflict"));
        assertThat(pairOf(in)).isEqualTo(out);
        assertThat(pairOf(other)).isNull();
    }

    @Test
    void handPairingRefusesAPendingRow() throws Exception {
        UUID savings = account(admin, "Savings", Visibility.SHARED);
        UUID out = add(joint, admin, "-80.00", "shopping.general");
        UUID in = add(savings, admin, "80.00", Category.UNCATEGORIZED_KEY);
        jdbc.sql("update transactions set pending = true where id = :id").param("id", in).update();

        pairByHand(asAdmin, out, in)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error").value("conflict"));
        assertThat(pairOf(out)).isNull();
    }

    @Test
    void handPairingNeedsTwoAccounts() throws Exception {
        UUID out = add(joint, admin, "-80.00", "shopping.general");
        UUID in = add(joint, admin, "80.00", Category.UNCATEGORIZED_KEY);

        pairByHand(asAdmin, out, in)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(
                        jsonPath("$.errors[0].message")
                                .value("A transfer moves money between two accounts."));
        assertThat(pairOf(out)).isNull();
    }

    @Test
    void handPairingNeedsTwoTransactions() throws Exception {
        UUID out = add(joint, admin, "-80.00", "shopping.general");

        pairByHand(asAdmin, out, out)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(
                        jsonPath("$.errors[0].message").value("Pick two different transactions."));
        assertThat(pairOf(out)).isNull();
    }

    // A split's parent is replaced by its lines in every total, and a line is part of its parent:
    // neither stands alone as one side of a transfer.
    @Test
    void handPairingRefusesASplitTransaction() throws Exception {
        UUID savings = account(admin, "Savings", Visibility.SHARED);
        UUID parent = add(joint, admin, "-100.00", "shopping.general");
        addLine(parent, joint, "-60.00");
        addLine(parent, joint, "-40.00");
        UUID in = add(savings, admin, "100.00", Category.UNCATEGORIZED_KEY);

        pairByHand(asAdmin, parent, in)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(
                        jsonPath("$.errors[0].message")
                                .value("A split transaction can't be part of a transfer."));
        assertThat(pairOf(parent)).isNull();
        assertThat(pairOf(in)).isNull();
    }

    @Test
    void handPairingRefusesALineOfASplit() throws Exception {
        UUID savings = account(admin, "Savings", Visibility.SHARED);
        UUID parent = add(joint, admin, "-150.00", "shopping.general");
        UUID line = addLine(parent, joint, "-100.00");
        addLine(parent, joint, "-50.00");
        UUID in = add(savings, admin, "100.00", Category.UNCATEGORIZED_KEY);

        pairByHand(asAdmin, line, in)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error").value("validation_failed"))
                .andExpect(
                        jsonPath("$.errors[0].message")
                                .value("A split transaction can't be part of a transfer."));
        assertThat(pairOf(line)).isNull();
        assertThat(pairOf(in)).isNull();
    }
}
