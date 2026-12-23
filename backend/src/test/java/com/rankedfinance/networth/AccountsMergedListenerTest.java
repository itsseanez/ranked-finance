package com.rankedfinance.networth;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountMerge;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewLinkedAccount;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.common.HouseholdWriteLock;
import com.rankedfinance.sync.ConnectionRepository;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The listener runs before the merge commits, so the test runs outside a test-managed transaction.
 * Today is Dec 16 in the owner's zone (New York), after 6:00 AM.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({
    HouseholdWriteLock.class,
    TestcontainersConfiguration.class,
    AccountsMergedListenerTest.Config.class,
    AccountMerge.class,
    AccountsMergedListener.class,
    DerivedHistory.class,
    SnapshotFill.class,
    AccountRepository.class,
    ConnectionRepository.class,
    UserRepository.class,
    com.rankedfinance.user.HouseholdRepository.class,
    com.rankedfinance.user.MembershipRepository.class
})
class AccountsMergedListenerTest {

    @TestConfiguration
    static class Config {
        @Bean
        Clock clock() {
            return Clock.fixed(Instant.parse("2026-12-16T20:00:00Z"), ZoneOffset.UTC);
        }
    }

    static LocalDate dec(int day) {
        return LocalDate.of(2026, 12, day);
    }

    @Autowired AccountMerge merge;
    @Autowired AccountRepository accounts;
    @Autowired ConnectionRepository connections;
    @Autowired JdbcClient jdbc;

    UUID owner;

    @BeforeEach
    void setUp() {
        TestDatabase.deleteAllRows(jdbc);
        owner = TestOwner.create(jdbc);
        TestHousehold.enter(TestOwner.householdOf(jdbc, owner));
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private void row(UUID id, LocalDate day, String balance, boolean derived, boolean filled) {
        jdbc.sql(
                        """
                        insert into balance_snapshots (account_id, household_id, date, balance, derived, filled)
                        values (:id, (select household_id from accounts where id = :id), :date, :balance, :derived, :filled)
                        """)
                .param("id", id)
                .param("date", day)
                .param("balance", new BigDecimal(balance))
                .param("derived", derived)
                .param("filled", filled)
                .update();
    }

    private Map<LocalDate, String> rows(UUID accountId, String where) {
        Map<LocalDate, String> out = new LinkedHashMap<>();
        jdbc.sql(
                        "select date, balance from balance_snapshots where account_id = :id and "
                                + where
                                + " order by date")
                .param("id", accountId)
                .query(
                        (rs, i) -> {
                            out.put(rs.getDate("date").toLocalDate(), rs.getString("balance"));
                            return null;
                        })
                .list();
        return out;
    }

    @Test
    void mergedHistoryIsWorkedBackFromTheFirstRealRow() {
        UUID manual =
                accounts.insertManual(
                        TestOwner.householdOf(jdbc, owner),
                        owner,
                        new NewManualAccount(
                                "Checking",
                                "Bank",
                                null,
                                AccountKind.CASH,
                                "USD",
                                null,
                                null,
                                UpdateReminder.MONTHLY));
        accounts.upsertSnapshot(
                TestOwner.householdOf(jdbc, owner), manual, dec(10), new BigDecimal("1000.00"));
        for (int d = 11; d <= 14; d++) {
            row(manual, dec(d), "1000.00", false, true);
        }
        UUID connection =
                connections.insert(
                        TestOwner.householdOf(jdbc, owner),
                        owner,
                        "plaid",
                        "item-1",
                        "ins_1",
                        "Bank",
                        new byte[] {1});
        UUID linked =
                accounts.insertLinked(
                        TestOwner.householdOf(jdbc, owner),
                        owner,
                        new NewLinkedAccount(
                                connection,
                                "acc-1",
                                "Plaid Checking",
                                "Bank",
                                "1234",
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
                                manual));
        // The linked account's own history, worked back from its first real row on Dec 15.
        for (int d = 1; d <= 14; d++) {
            row(linked, dec(d), "700.00", true, false);
        }
        accounts.upsertSnapshot(
                TestOwner.householdOf(jdbc, owner), linked, dec(15), new BigDecimal("800.00"));
        jdbc.sql(
                        """
                        insert into transactions (id, household_id, account_id, provider_transaction_id,
                                                  date, amount, currency, pending, description)
                        values (:id, (select household_id from accounts where id = :accountId), :accountId, 't1', :date, -200.00, 'USD', false, 'x')
                        """)
                .param("id", UUID.randomUUID())
                .param("accountId", linked)
                .param("date", dec(8))
                .update();

        merge.mergeLinkedIntoManual(TestOwner.householdOf(jdbc, owner), linked, manual);

        // Worked back from Dec 10 (the manual account's first real row), from the Dec 8
        // transaction, and nothing derived on or after the anchor.
        assertThat(rows(manual, "derived"))
                .containsExactly(Map.entry(dec(8), "1000.00"), Map.entry(dec(9), "1000.00"));
        // No gaps: every day from the first row through today has a row.
        assertThat(rows(manual, "true").keySet())
                .containsExactlyElementsOf(dec(8).datesUntil(dec(17)).toList());
        assertThat(rows(manual, "not derived and not filled").keySet())
                .containsExactly(dec(10), dec(15));
    }
}
