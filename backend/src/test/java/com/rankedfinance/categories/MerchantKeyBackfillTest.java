package com.rankedfinance.categories;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.sync.ProviderTransaction;
import com.rankedfinance.sync.TransactionRepository;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.LocalDate;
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
    MerchantKeyBackfill.class,
    TransactionRepository.class,
    AccountRepository.class,
    UserRepository.class,
    com.rankedfinance.user.HouseholdRepository.class
})
class MerchantKeyBackfillTest {

    @Autowired MerchantKeyBackfill backfill;
    @Autowired TransactionRepository transactions;
    @Autowired AccountRepository accounts;
    @Autowired JdbcClient jdbc;

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private UUID account(UUID owner) {
        return accounts.insertManual(
                TestOwner.householdOf(jdbc, owner),
                owner,
                new NewManualAccount(
                        "Wallet",
                        null,
                        null,
                        AccountKind.CASH,
                        "USD",
                        null,
                        null,
                        UpdateReminder.MONTHLY));
    }

    private UUID row(UUID owner, UUID account, String id, String merchant) {
        return transactions
                .upsert(
                        TestOwner.householdOf(jdbc, owner),
                        account,
                        new ProviderTransaction(
                                id,
                                "x",
                                LocalDate.of(2026, 11, 3),
                                null,
                                new BigDecimal("-4.50"),
                                "USD",
                                false,
                                null,
                                merchant,
                                merchant,
                                null,
                                null))
                .id();
    }

    private String keyOf(UUID id) {
        return jdbc.sql("select merchant_key from transactions where id = :id")
                .param("id", id)
                .query(String.class)
                .optional()
                .orElse(null);
    }

    // The single-owner constraint means a second user can't exist, so "left alone" is shown with a
    // row that already has a key: only null keys are filled.
    @Test
    void backfillFillsMissingKeys() {
        UUID owner = TestOwner.create(jdbc);
        TestHousehold.enter(TestOwner.householdOf(jdbc, owner));
        UUID account = account(owner);
        UUID missing = row(owner, account, "t-1", "SQ *Blue Bottle #9");
        UUID hasKey = row(owner, account, "t-2", "Philz");
        jdbc.sql("update transactions set merchant_key = null where id = :id")
                .param("id", missing)
                .update();
        jdbc.sql("update transactions set merchant_key = 'KEEP' where id = :id")
                .param("id", hasKey)
                .update();

        TestHousehold.runWithNone(backfill::run);

        assertThat(keyOf(missing)).isEqualTo("BLUE BOTTLE");
        assertThat(keyOf(hasKey)).isEqualTo("KEEP");
    }
}
