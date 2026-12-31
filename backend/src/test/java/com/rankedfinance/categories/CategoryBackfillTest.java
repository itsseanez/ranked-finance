package com.rankedfinance.categories;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewLinkedAccount;
import com.rankedfinance.sync.ConnectionRepository;
import com.rankedfinance.sync.ProviderTransaction;
import com.rankedfinance.sync.TransactionRepository;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
// No test transaction: the backfill sets each household on the connections it borrows itself.
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({
    com.rankedfinance.common.HouseholdWriteLock.class,
    TestcontainersConfiguration.class,
    CategoryBackfill.class,
    TransferService.class,
    TransferSuggestionRepository.class,
    CategorizationService.class,
    MonthlyTotalsRepository.class,
    CategoryRepository.class,
    CategoryRuleRepository.class,
    TagRepository.class,
    StarterData.class,
    TransactionRepository.class,
    ConnectionRepository.class,
    AccountRepository.class,
    UserRepository.class,
    com.rankedfinance.user.HouseholdRepository.class
})
class CategoryBackfillTest {

    @Autowired CategoryBackfill backfill;
    @Autowired StarterData starterData;
    @Autowired TransactionRepository transactions;
    @Autowired ConnectionRepository connections;
    @Autowired AccountRepository accounts;
    @Autowired MonthlyTotalsRepository monthlyTotals;
    @Autowired TransferSuggestionRepository suggestions;
    @Autowired JdbcClient jdbc;

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    @Test
    void rowsSyncedBeforeCategoriesExistedGetOne() {
        starterData.load();
        UUID owner = TestOwner.create(jdbc);
        TestHousehold.enter(TestOwner.householdOf(jdbc, owner));
        UUID connectionId =
                connections.insert(
                        TestOwner.householdOf(jdbc, owner),
                        owner,
                        "plaid",
                        "item-1",
                        "ins_1",
                        "Bank",
                        new byte[] {1});
        UUID account =
                accounts.insertLinked(
                        TestOwner.householdOf(jdbc, owner),
                        owner,
                        new NewLinkedAccount(
                                connectionId,
                                "acc-1",
                                "Checking",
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
        // upsert never writes a category, like a row synced in M2b before categories existed.
        for (int i = 0; i < 3; i++) {
            transactions.upsert(
                    TestOwner.householdOf(jdbc, owner),
                    account,
                    new ProviderTransaction(
                            "t-" + i,
                            "acc-1",
                            LocalDate.of(2026, 11 + i % 2, 1 + i),
                            null,
                            new BigDecimal("-4.50"),
                            "USD",
                            false,
                            null,
                            "Cafe",
                            "Cafe",
                            "FOOD_AND_DRINK/COFFEE",
                            null));
        }

        TestHousehold.runWithNone(backfill::run);

        assertThat(
                        jdbc.sql(
                                        """
                                        select count(*) from transactions
                                        where household_id = :h and category_id is null
                                        """)
                                .param("h", TestOwner.householdOf(jdbc, owner))
                                .query(Integer.class)
                                .single())
                .isZero();
        assertThat(
                        jdbc.sql(
                                        """
                                        select distinct t.category_source from transactions t
                                        where t.household_id = :h
                                        """)
                                .param("h", TestOwner.householdOf(jdbc, owner))
                                .query(String.class)
                                .list())
                .containsExactly("provider");
        // Two Nov rows and one Dec row, all coffee (restaurants).
        assertThat(
                        monthlyTotals
                                .summary(TestOwner.householdOf(jdbc, owner), YearMonth.of(2026, 11))
                                .spending())
                .isEqualByComparingTo("9.00");
        assertThat(
                        monthlyTotals
                                .summary(TestOwner.householdOf(jdbc, owner), YearMonth.of(2026, 12))
                                .spending())
                .isEqualByComparingTo("4.50");
    }

    @Test
    void backfilledRowsGetTransferSuggestions() {
        starterData.load();
        UUID owner = TestOwner.create(jdbc);
        TestHousehold.enter(TestOwner.householdOf(jdbc, owner));
        UUID connectionId =
                connections.insert(
                        TestOwner.householdOf(jdbc, owner),
                        owner,
                        "plaid",
                        "item-1",
                        "ins_1",
                        "Bank",
                        new byte[] {1});
        UUID checking = linked(owner, connectionId, "acc-1", "Checking");
        UUID savings = linked(owner, connectionId, "acc-2", "Savings");
        transactions.upsert(
                TestOwner.householdOf(jdbc, owner), checking, row("out", "acc-1", 10, "-500.00"));
        transactions.upsert(
                TestOwner.householdOf(jdbc, owner), savings, row("in", "acc-2", 11, "500.00"));

        TestHousehold.runWithNone(backfill::run);

        assertThat(suggestions.open(TestOwner.householdOf(jdbc, owner))).hasSize(1);
    }

    private UUID linked(UUID owner, UUID connectionId, String providerId, String name) {
        return accounts.insertLinked(
                TestOwner.householdOf(jdbc, owner),
                owner,
                new NewLinkedAccount(
                        connectionId,
                        providerId,
                        name,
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

    // No merchant and a provider category the map leaves out, so the row ends Uncategorized.
    private static ProviderTransaction row(String id, String account, int day, String amount) {
        return new ProviderTransaction(
                id,
                account,
                LocalDate.of(2026, 11, day),
                null,
                new BigDecimal(amount),
                "USD",
                false,
                null,
                "ONLINE XFER",
                null,
                null,
                null);
    }
}
