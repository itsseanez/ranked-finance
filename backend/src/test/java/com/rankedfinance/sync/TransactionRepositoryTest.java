package com.rankedfinance.sync;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewLinkedAccount;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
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
    TestcontainersConfiguration.class,
    TransactionRepository.class,
    ConnectionRepository.class,
    AccountRepository.class,
    UserRepository.class
})
class TransactionRepositoryTest {

    @Autowired TransactionRepository transactions;
    @Autowired ConnectionRepository connections;
    @Autowired AccountRepository accounts;
    @Autowired JdbcClient jdbc;

    UUID owner;
    UUID accountId;

    @BeforeEach
    void setUp() {
        owner = TestOwner.create(jdbc);
        UUID connectionId =
                connections.insert(owner, "plaid", "item-1", "ins_1", "Bank", new byte[] {1});
        accountId =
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
    }

    private ProviderTransaction tx(String id, String amount) {
        return new ProviderTransaction(
                id,
                "acc-1",
                LocalDate.of(2026, 12, 1),
                null,
                new BigDecimal(amount),
                "USD",
                false,
                null,
                "Coffee",
                "Cafe",
                "FOOD",
                null);
    }

    @Test
    void insertBatchWritesPostedRowsOnlyToTheUsersAccounts() {
        LocalDate day = LocalDate.of(2026, 12, 1);
        List<UUID> ids =
                transactions.insertBatch(
                        owner,
                        List.of(
                                new NewTransaction(
                                        accountId,
                                        "demo-1",
                                        day,
                                        new BigDecimal("-4.50"),
                                        "USD",
                                        "KROGER #12",
                                        "Kroger"),
                                new NewTransaction(
                                        UUID.randomUUID(),
                                        "demo-2",
                                        day,
                                        new BigDecimal("-1.00"),
                                        "USD",
                                        "NOT MINE",
                                        null)));

        assertThat(ids).hasSize(2);
        assertThat(transactions.findByAccount(owner, accountId))
                .singleElement()
                .satisfies(
                        row -> {
                            assertThat(row.id()).isEqualTo(ids.getFirst());
                            assertThat(row.providerTransactionId()).isEqualTo("demo-1");
                            assertThat(row.amount()).isEqualByComparingTo("-4.50");
                            assertThat(row.pending()).isFalse();
                        });
    }

    @Test
    void upsertBySameProviderIdUpdatesInPlace() {
        UpsertedTransaction first = transactions.upsert(owner, accountId, tx("t1", "4.50"));
        UpsertedTransaction second = transactions.upsert(owner, accountId, tx("t1", "5.25"));

        assertThat(second.id()).isEqualTo(first.id());
        assertThat(first.previousDateOrNull()).isNull();
        assertThat(second.previousDateOrNull()).isEqualTo(LocalDate.of(2026, 12, 1));
        List<StoredTransaction> rows = transactions.findByAccount(owner, accountId);
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().amount()).isEqualByComparingTo("5.25");
        assertThat(rows.getFirst().providerTransactionId()).isEqualTo("t1");
    }

    @Test
    void deleteRemovesOnlyTheGivenIds() {
        transactions.upsert(owner, accountId, tx("t1", "1.00"));
        transactions.upsert(owner, accountId, tx("t2", "2.00"));
        transactions.upsert(owner, accountId, tx("t3", "3.00"));

        List<LocalDate> deleted =
                transactions.deleteByProviderIds(owner, List.of("t1", "t3", "missing"));

        assertThat(deleted).containsExactly(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 1));
        assertThat(transactions.findByAccount(owner, accountId))
                .extracting(StoredTransaction::providerTransactionId)
                .containsExactly("t2");
        assertThat(transactions.deleteByProviderIds(owner, List.of())).isEmpty();
    }

    @Test
    void deleteTakesMoreIdsThanTheDriverCanBindOneByOne() {
        transactions.upsert(owner, accountId, tx("t1", "1.00"));
        List<String> ids = new java.util.ArrayList<>(List.of("t1"));
        for (int i = 0; i < 70_000; i++) {
            ids.add("missing-" + i);
        }

        assertThat(transactions.deleteByProviderIds(owner, ids))
                .containsExactly(LocalDate.of(2026, 12, 1));
    }
}
