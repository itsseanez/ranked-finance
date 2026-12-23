package com.rankedfinance.sync;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestHousehold;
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
    UUID household;
    UUID accountId;

    @BeforeEach
    void setUp() {
        owner = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);
        UUID connectionId =
                connections.insert(
                        household, owner, "plaid", "item-1", "ins_1", "Bank", new byte[] {1});
        accountId =
                accounts.insertLinked(
                        household,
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
    void insertBatchWritesPostedRowsOnlyToTheHouseholdsAccounts() {
        LocalDate day = LocalDate.of(2026, 12, 1);
        List<UUID> ids =
                transactions.insertBatch(
                        household,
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
        assertThat(transactions.findByAccount(household, accountId))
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
        UpsertedTransaction first = transactions.upsert(household, accountId, tx("t1", "4.50"));
        UpsertedTransaction second = transactions.upsert(household, accountId, tx("t1", "5.25"));

        assertThat(second.id()).isEqualTo(first.id());
        assertThat(first.previousDateOrNull()).isNull();
        assertThat(second.previousDateOrNull()).isEqualTo(LocalDate.of(2026, 12, 1));
        List<StoredTransaction> rows = transactions.findByAccount(household, accountId);
        assertThat(rows).hasSize(1);
        assertThat(rows.getFirst().amount()).isEqualByComparingTo("5.25");
        assertThat(rows.getFirst().providerTransactionId()).isEqualTo("t1");
    }

    @Test
    void deleteRemovesOnlyTheGivenIds() {
        transactions.upsert(household, accountId, tx("t1", "1.00"));
        transactions.upsert(household, accountId, tx("t2", "2.00"));
        transactions.upsert(household, accountId, tx("t3", "3.00"));

        List<LocalDate> deleted =
                transactions.deleteByProviderIds(household, List.of("t1", "t3", "missing"));

        assertThat(deleted).containsExactly(LocalDate.of(2026, 12, 1), LocalDate.of(2026, 12, 1));
        assertThat(transactions.findByAccount(household, accountId))
                .extracting(StoredTransaction::providerTransactionId)
                .containsExactly("t2");
        assertThat(transactions.deleteByProviderIds(household, List.of())).isEmpty();
    }

    @Test
    void deleteTakesMoreIdsThanTheDriverCanBindOneByOne() {
        transactions.upsert(household, accountId, tx("t1", "1.00"));
        List<String> ids = new java.util.ArrayList<>(List.of("t1"));
        for (int i = 0; i < 70_000; i++) {
            ids.add("missing-" + i);
        }

        assertThat(transactions.deleteByProviderIds(household, ids))
                .containsExactly(LocalDate.of(2026, 12, 1));
    }

    @Test
    void rowsAreTheHouseholdsAndKeepTheirAccountsPerson() {
        UUID id = transactions.upsert(household, accountId, tx("t1", "1.00")).id();

        var row =
                jdbc.sql("select household_id, user_id from transactions where id = :id")
                        .param("id", id)
                        .query()
                        .singleRow();
        assertThat(row.get("household_id")).isEqualTo(household);
        // user_id stays the account's person until V40 drops it.
        assertThat(row.get("user_id")).isEqualTo(owner);
    }

    @Test
    void anotherHouseholdsAccountGetsNoRows() {
        UUID other =
                TestOwner.householdOf(jdbc, TestOwner.createPerson(jdbc, "o@example.com", "O"));

        transactions.insertBatch(
                other,
                List.of(
                        new NewTransaction(
                                accountId,
                                "demo-1",
                                LocalDate.of(2026, 12, 1),
                                new BigDecimal("-4.50"),
                                "USD",
                                "KROGER",
                                null)));
        transactions.upsert(household, accountId, tx("t1", "1.00"));

        assertThat(transactions.findByAccount(other, accountId)).isEmpty();
        assertThat(transactions.deleteByProviderIds(other, List.of("t1"))).isEmpty();
        assertThat(transactions.findByAccount(household, accountId)).hasSize(1);
    }

    // After a merge the connection's account may belong to someone else; the provider's id is
    // still the household's one row.
    @Test
    void aProviderIdIsOneRowPerHouseholdWhoeverOwnsTheAccount() {
        UUID first = transactions.upsert(household, accountId, tx("t1", "1.00")).id();
        UUID member = TestOwner.addMember(jdbc, household, "m@example.com", "Mo");
        jdbc.sql("update accounts set owner_user_id = :m, user_id = :m where id = :id")
                .param("m", member)
                .param("id", accountId)
                .update();

        UUID second = transactions.upsert(household, accountId, tx("t1", "2.00")).id();

        assertThat(second).isEqualTo(first);
        assertThat(transactions.findByAccount(household, accountId)).hasSize(1);
    }
}
