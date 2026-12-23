package com.rankedfinance.categories;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.categories.TransferMatcher.Pair;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
    com.rankedfinance.common.HouseholdWriteLock.class,
    TestcontainersConfiguration.class,
    TransferService.class,
    TransferSuggestionRepository.class,
    MonthlyTotalsRepository.class,
    CategoryRepository.class,
    StarterData.class,
    AccountRepository.class,
    UserRepository.class
})
class TransferServiceTest {

    static final LocalDate DAY1 = LocalDate.of(2026, 11, 10);

    @Autowired TransferService service;
    @Autowired TransferSuggestionRepository suggestions;
    @Autowired MonthlyTotalsRepository totals;
    @Autowired CategoryRepository categories;
    @Autowired StarterData starterData;
    @Autowired AccountRepository accounts;
    @Autowired JdbcClient jdbc;

    UUID owner;
    UUID household;
    UUID checking;
    UUID savings;

    @BeforeEach
    void setUp() {
        starterData.load();
        owner = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);
        checking = account("Checking");
        savings = account("Savings");
    }

    private UUID account(String name) {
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
                        UpdateReminder.MONTHLY));
    }

    private UUID add(UUID accountId, int dayOffset, String amount, String categoryKey) {
        UUID id = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into transactions (id, household_id, account_id, provider_transaction_id,
                          date, amount, currency, pending, description, category_id, category_source)
                        values (:id, (select household_id from accounts where id = :a), :a, :p, :date, :amount, 'USD', false, 'x', :c, 'none')
                        """)
                .param("id", id)
                .param("a", accountId)
                .param("p", id.toString())
                .param("date", DAY1.plusDays(dayOffset))
                .param("amount", new BigDecimal(amount))
                .param("c", categories.findByKey(categoryKey).orElseThrow().id())
                .update();
        return id;
    }

    private String categoryOf(UUID txId) {
        return jdbc.sql(
                        "select c.key from transactions t join categories c on c.id = t.category_id"
                                + " where t.id = :id")
                .param("id", txId)
                .query(String.class)
                .single();
    }

    private String sourceOf(UUID txId) {
        return jdbc.sql("select category_source from transactions where id = :id")
                .param("id", txId)
                .query(String.class)
                .single();
    }

    private UUID pairIdOf(UUID txId) {
        return jdbc.sql("select transfer_pair_id from transactions where id = :id")
                .param("id", txId)
                .query((rs, n) -> rs.getObject("transfer_pair_id", UUID.class))
                .list()
                .getFirst();
    }

    private UUID suggestionFor(UUID out, UUID in) {
        return suggestions.open(household).stream()
                .filter(s -> s.outTransactionId().equals(out) && s.inTransactionId().equals(in))
                .findFirst()
                .orElseThrow()
                .id();
    }

    private BigDecimal spendingTotal() {
        totals.recompute(household, Set.of(YearMonth.of(2026, 11)));
        return totals.summary(household, YearMonth.of(2026, 11)).spending();
    }

    @Test
    void aLargeFirstSyncCanSuggestWithFortyThousandChangedIds() {
        UUID out = add(checking, 0, "-500.00", Category.UNCATEGORIZED_KEY);
        UUID in = add(savings, 1, "500.00", Category.UNCATEGORIZED_KEY);
        Set<UUID> changed = new java.util.HashSet<>(Set.of(out, in));
        while (changed.size() < 40_000) {
            changed.add(UUID.randomUUID());
        }

        service.suggest(household, changed);
        service.suggest(household, changed);

        assertThat(suggestions.open(household))
                .singleElement()
                .satisfies(s -> assertThat(s.outTransactionId()).isEqualTo(out));
    }

    @Test
    void openOutflowsCarryTheDateTheyWereReadWithForTheNextCursor() {
        UUID older = add(checking, 0, "-500.00", Category.UNCATEGORIZED_KEY);
        add(savings, 0, "500.00", Category.UNCATEGORIZED_KEY);
        UUID newer = add(checking, 3, "-70.00", Category.UNCATEGORIZED_KEY);
        add(savings, 3, "70.00", Category.UNCATEGORIZED_KEY);
        service.suggest(household, Set.of(older, newer));

        var page = suggestions.openOutflows(household, owner, null, null, 1);

        // The page's last (date, id) comes from the same read, so a row deleted by a sync after
        // the read can't break building the cursor.
        assertThat(page)
                .containsExactly(new TransferSuggestionRepository.Outflow(newer, DAY1.plusDays(3)));
        var next = page.getLast();
        jdbc.sql("delete from transactions where id = :id").param("id", newer).update();
        assertThat(suggestions.openOutflows(household, owner, next.date(), next.id(), 1))
                .containsExactly(new TransferSuggestionRepository.Outflow(older, DAY1));
    }

    @Test
    void suggestingInDateOrderedChunksFindsPairsThatSpanTwoChunks() {
        UUID late = add(checking, 20, "-40.00", Category.UNCATEGORIZED_KEY);
        UUID out = add(checking, 0, "-500.00", Category.UNCATEGORIZED_KEY);
        UUID in = add(savings, 1, "500.00", Category.UNCATEGORIZED_KEY);
        UUID lateIn = add(savings, 21, "40.00", Category.UNCATEGORIZED_KEY);
        Set<UUID> changed = new java.util.HashSet<>(Set.of(late, out, in, lateIn));
        changed.add(UUID.randomUUID()); // a row a sync deleted meanwhile

        // Chunks of one: every pair's two rows land in different chunks.
        service.suggestInChunks(household, changed, 1);

        assertThat(suggestions.open(household))
                .extracting(s -> new Pair(s.outTransactionId(), s.inTransactionId()))
                .containsExactlyInAnyOrder(new Pair(out, in), new Pair(late, lateIn));
    }

    @Test
    void confirmingPairsBothRowsAndTakesThemOutOfSpending() {
        UUID out = add(checking, 0, "-500.00", Category.UNCATEGORIZED_KEY);
        UUID in = add(savings, 1, "500.00", Category.UNCATEGORIZED_KEY);
        service.suggest(household, Set.of(out));
        UUID suggestion = suggestionFor(out, in);

        service.confirm(household, owner, suggestion);

        assertThat(pairIdOf(out)).isEqualTo(in);
        assertThat(pairIdOf(in)).isEqualTo(out);
        assertThat(categoryOf(out)).isEqualTo("transfer.between_accounts");
        assertThat(categoryOf(in)).isEqualTo("transfer.between_accounts");
        assertThat(sourceOf(out)).isEqualTo("user");
        assertThat(sourceOf(in)).isEqualTo("user");
        assertThat(spendingTotal()).isEqualByComparingTo("0.00");
        assertThat(suggestions.open(household)).isEmpty();
    }

    @Test
    void confirmingKeepsACategoryAlreadyInATransferKindAndLocksBothRows() {
        UUID out = add(checking, 0, "-200.00", "transfer.card_payment");
        UUID in = add(savings, 0, "200.00", "transfer.between_accounts");
        service.suggest(household, Set.of(out));

        service.confirm(household, owner, suggestionFor(out, in));

        // Source user on both, so a later rule or provider update can't move them into spending.
        assertThat(categoryOf(out)).isEqualTo("transfer.card_payment");
        assertThat(sourceOf(out)).isEqualTo("user");
        assertThat(categoryOf(in)).isEqualTo("transfer.between_accounts");
        assertThat(sourceOf(in)).isEqualTo("user");
    }

    @Test
    void confirmingALoanPaymentKeepsItAsSpending() {
        UUID out = add(checking, 0, "-900.00", "housing.mortgage");
        UUID in = add(savings, 0, "900.00", Category.UNCATEGORIZED_KEY);
        service.suggest(household, Set.of(out));

        service.confirm(household, owner, suggestionFor(out, in));

        assertThat(categoryOf(out)).isEqualTo("housing.mortgage");
        assertThat(sourceOf(out)).isEqualTo("user");
        assertThat(categoryOf(in)).isEqualTo("transfer.payment_received");
        assertThat(sourceOf(in)).isEqualTo("user");
        assertThat(pairIdOf(out)).isEqualTo(in);
        assertThat(pairIdOf(in)).isEqualTo(out);
        assertThat(spendingTotal()).isEqualByComparingTo("900.00");
    }

    @Test
    void confirmingOnePairLeavesTheOtherPairConfirmable() {
        UUID a = add(checking, 0, "-500.00", Category.UNCATEGORIZED_KEY);
        UUID b = add(checking, 1, "-500.00", Category.UNCATEGORIZED_KEY);
        UUID c = add(savings, 0, "500.00", Category.UNCATEGORIZED_KEY);
        UUID d = add(savings, 1, "500.00", Category.UNCATEGORIZED_KEY);
        service.suggest(household, Set.of(a, b, c, d));
        assertThat(suggestions.open(household)).hasSize(4);

        service.confirm(household, owner, suggestionFor(a, c));

        assertThat(suggestions.open(household))
                .extracting(s -> new Pair(s.outTransactionId(), s.inTransactionId()))
                .containsExactly(new Pair(b, d));
        service.confirm(household, owner, suggestionFor(b, d));
        assertThat(pairIdOf(b)).isEqualTo(d);
    }

    @Test
    void dismissedPairIsNeverProposedAgain() {
        UUID out = add(checking, 0, "-500.00", Category.UNCATEGORIZED_KEY);
        UUID in = add(savings, 1, "500.00", Category.UNCATEGORIZED_KEY);
        service.suggest(household, Set.of(out));
        service.dismiss(household, owner, suggestionFor(out, in));
        assertThat(suggestions.open(household)).isEmpty();

        service.suggest(household, Set.of(out, in));

        assertThat(suggestions.open(household)).isEmpty();
    }

    @Test
    void suggestingTwiceDoesNotDuplicateAnOpenSuggestion() {
        UUID out = add(checking, 0, "-500.00", Category.UNCATEGORIZED_KEY);
        add(savings, 1, "500.00", Category.UNCATEGORIZED_KEY);

        service.suggest(household, Set.of(out));
        service.suggest(household, Set.of(out));

        assertThat(suggestions.open(household)).hasSize(1);
    }

    @Test
    void confirmingTwiceIsAConflict() {
        UUID out = add(checking, 0, "-500.00", Category.UNCATEGORIZED_KEY);
        UUID in = add(savings, 1, "500.00", Category.UNCATEGORIZED_KEY);
        service.suggest(household, Set.of(out));
        UUID suggestion = suggestionFor(out, in);
        service.confirm(household, owner, suggestion);

        assertThatThrownBy(() -> service.confirm(household, owner, suggestion))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.CONFLICT));
    }

    @Test
    void confirmingADismissedSuggestionIsAConflict() {
        UUID out = add(checking, 0, "-500.00", Category.UNCATEGORIZED_KEY);
        UUID in = add(savings, 1, "500.00", Category.UNCATEGORIZED_KEY);
        service.suggest(household, Set.of(out));
        UUID suggestion = suggestionFor(out, in);
        service.dismiss(household, owner, suggestion);

        assertThatThrownBy(() -> service.confirm(household, owner, suggestion))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.CONFLICT));
    }

    @Test
    void unknownSuggestionIsNotFound() {
        UUID unknown = UUID.randomUUID();

        assertThatThrownBy(() -> service.confirm(household, owner, unknown))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.NOT_FOUND));
        assertThatThrownBy(() -> service.dismiss(household, owner, unknown))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    void anotherHouseholdsSuggestionIsNotFound() {
        UUID out = add(checking, 0, "-500.00", Category.UNCATEGORIZED_KEY);
        UUID in = add(savings, 1, "500.00", Category.UNCATEGORIZED_KEY);
        service.suggest(household, Set.of(out));
        UUID suggestion = suggestionFor(out, in);
        UUID stranger = UUID.randomUUID();

        assertThatThrownBy(() -> service.confirm(stranger, owner, suggestion))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.NOT_FOUND));
        assertThatThrownBy(() -> service.dismiss(stranger, owner, suggestion))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.NOT_FOUND));
    }

    @Test
    void pendingAndAlreadyPairedRowsAreNotSuggested() {
        UUID out = add(checking, 0, "-500.00", Category.UNCATEGORIZED_KEY);
        UUID pending = add(savings, 1, "500.00", Category.UNCATEGORIZED_KEY);
        jdbc.sql("update transactions set pending = true where id = :id")
                .param("id", pending)
                .update();
        UUID paired = add(savings, 2, "500.00", Category.UNCATEGORIZED_KEY);
        jdbc.sql("update transactions set transfer_pair_id = :p where id = :id")
                .param("p", add(checking, 20, "-1.00", Category.UNCATEGORIZED_KEY))
                .param("id", paired)
                .update();

        service.suggest(household, Set.of(out));

        assertThat(suggestions.open(household)).isEmpty();
    }

    @Test
    void rowsOutsideTheFiveDayWindowAreNotLoaded() {
        UUID out = add(checking, 0, "-500.00", Category.UNCATEGORIZED_KEY);
        add(savings, 6, "500.00", Category.UNCATEGORIZED_KEY);

        service.suggest(household, Set.of(out));

        assertThat(suggestions.open(household)).isEmpty();
    }

    @Test
    void aRowThatBecameSpendingLosesItsOpenSuggestion() {
        UUID out = add(checking, 0, "-500.00", Category.UNCATEGORIZED_KEY);
        add(savings, 1, "500.00", Category.UNCATEGORIZED_KEY);
        service.suggest(household, Set.of(out));
        assertThat(suggestions.open(household)).hasSize(1);
        jdbc.sql("update transactions set category_id = :c where id = :id")
                .param("c", categories.findByKey("food.restaurants").orElseThrow().id())
                .param("id", out)
                .update();

        service.suggest(household, Set.of(out));

        assertThat(suggestions.open(household)).isEmpty();
    }

    @Test
    void aTransferChangedWithSpendingYearsAwayStillFindsItsPair() {
        UUID out = add(checking, 0, "-500.00", Category.UNCATEGORIZED_KEY);
        UUID in = add(savings, 1, "500.00", Category.UNCATEGORIZED_KEY);
        UUID coffee = add(checking, 2_000, "-500.00", "food.restaurants");

        service.suggest(household, Set.of(out, coffee));

        assertThat(suggestions.open(household))
                .singleElement()
                .satisfies(
                        s -> {
                            assertThat(s.outTransactionId()).isEqualTo(out);
                            assertThat(s.inTransactionId()).isEqualTo(in);
                        });
    }

    @Test
    void confirmingAfterARowChangedIsAConflict() {
        UUID out = add(checking, 0, "-500.00", Category.UNCATEGORIZED_KEY);
        UUID in = add(savings, 1, "500.00", Category.UNCATEGORIZED_KEY);
        service.suggest(household, Set.of(out));
        UUID suggestion = suggestionFor(out, in);
        jdbc.sql("update transactions set amount = 499.00 where id = :id").param("id", in).update();

        assertThatThrownBy(() -> service.confirm(household, owner, suggestion))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.CONFLICT));
        assertThat(pairIdOf(out)).isNull();
    }

    @Test
    void confirmingARowThatBecamePendingIsAConflict() {
        UUID out = add(checking, 0, "-500.00", Category.UNCATEGORIZED_KEY);
        UUID in = add(savings, 1, "500.00", Category.UNCATEGORIZED_KEY);
        service.suggest(household, Set.of(out));
        UUID suggestion = suggestionFor(out, in);
        jdbc.sql("update transactions set pending = true where id = :id").param("id", in).update();

        assertThatThrownBy(() -> service.confirm(household, owner, suggestion))
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.CONFLICT));
    }

    @Test
    void suggestingAgainDropsStaleOpenSuggestionsButKeepsDismissedOnes() {
        UUID out = add(checking, 0, "-500.00", Category.UNCATEGORIZED_KEY);
        UUID in = add(savings, 1, "500.00", Category.UNCATEGORIZED_KEY);
        UUID other = add(savings, 2, "500.00", Category.UNCATEGORIZED_KEY);
        service.suggest(household, Set.of(out));
        service.dismiss(household, owner, suggestionFor(out, other));
        jdbc.sql("update transactions set amount = 499.00 where id = :id").param("id", in).update();

        service.suggest(household, Set.of(in));

        assertThat(suggestions.open(household)).isEmpty();
        service.suggest(household, Set.of(out, other));
        assertThat(suggestions.open(household)).isEmpty();
    }
}
