package com.rankedfinance.sync;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewLinkedAccount;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.time.ZoneOffset;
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
import org.springframework.test.context.event.ApplicationEvents;
import org.springframework.test.context.event.RecordApplicationEvents;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The job commits through its own TransactionTemplate; the test's data is rolled back or joined.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@RecordApplicationEvents
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({
    com.rankedfinance.common.HouseholdWriteLock.class,
    TestcontainersConfiguration.class,
    PendingCleanupTest.Config.class,
    PendingCleanup.class,
    TransactionRepository.class,
    ConnectionRepository.class,
    AccountRepository.class,
    UserRepository.class,
    com.rankedfinance.user.HouseholdRepository.class,
    com.rankedfinance.user.MembershipRepository.class
})
class PendingCleanupTest {

    /** 11:30 PM on Dec 5 in Los Angeles; the UTC date is already Dec 6. */
    static final Instant NOW = Instant.parse("2026-12-06T07:30:00Z");

    @TestConfiguration
    static class Config {
        @Bean
        Clock clock() {
            return Clock.fixed(NOW, ZoneOffset.UTC);
        }
    }

    @Autowired PendingCleanup cleanup;
    @Autowired TransactionRepository transactions;
    @Autowired ConnectionRepository connections;
    @Autowired AccountRepository accounts;
    @Autowired UserRepository users;
    @Autowired JdbcClient jdbc;
    @Autowired ApplicationEvents events;

    UUID owner;
    UUID household;
    UUID accountId;

    @BeforeEach
    void setUp() {
        TestDatabase.deleteAllRows(jdbc);
        owner = TestOwner.create(jdbc);
        TestOwner.setTimeZone(jdbc, owner, "America/Los_Angeles");
        household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);
        accountId = linkedAccount(household, owner, "item-1");
    }

    private UUID linkedAccount(UUID householdId, UUID person, String item) {
        return TestHousehold.call(
                householdId, () -> insertLinkedAccount(householdId, person, item));
    }

    private UUID insertLinkedAccount(UUID householdId, UUID person, String item) {
        UUID connectionId =
                connections.insert(
                        householdId, person, "plaid", item, "ins_1", "Bank", new byte[] {1});
        return accounts.insertLinked(
                householdId,
                person,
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

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private void add(String id, String date, boolean pending) {
        add(household, accountId, id, date, pending);
    }

    private void add(UUID householdId, UUID account, String id, String date, boolean pending) {
        TestHousehold.run(
                householdId,
                () ->
                        transactions.upsert(
                                householdId,
                                account,
                                new ProviderTransaction(
                                        id,
                                        "acc-1",
                                        LocalDate.parse(date),
                                        null,
                                        new BigDecimal("-5.00"),
                                        "USD",
                                        pending,
                                        null,
                                        "Coffee",
                                        "Cafe",
                                        null,
                                        null)));
    }

    private boolean exists(String id) {
        return jdbc.sql("select count(*) from transactions where provider_transaction_id = :id")
                        .param("id", id)
                        .query(Long.class)
                        .single()
                > 0;
    }

    @Test
    void pendingFifteenDaysOldIsDropped() {
        add("old", "2026-11-20", true);

        TestHousehold.runWithNone(cleanup::run);

        assertThat(exists("old")).isFalse();
        TransactionsChanged event = events.stream(TransactionsChanged.class).findFirst().get();
        assertThat(event.householdId()).isEqualTo(household);
        assertThat(event.transactionIds()).isEmpty();
        assertThat(event.months()).containsExactly(YearMonth.of(2026, 11));
    }

    @Test
    void pendingFourteenDaysOldIsKept() {
        add("edge", "2026-11-21", true);

        TestHousehold.runWithNone(cleanup::run);

        assertThat(exists("edge")).isTrue();
        assertThat(events.stream(TransactionsChanged.class)).isEmpty();
    }

    @Test
    void postedRowsAreNeverDropped() {
        add("posted", "2026-10-01", false);

        TestHousehold.runWithNone(cleanup::run);

        assertThat(exists("posted")).isTrue();
    }

    @Test
    void cutoffUsesTheHouseholdsZone() {
        // UTC's date is Dec 6, so a UTC cutoff would be Nov 22 and drop the Nov 21 row.
        add("la-edge", "2026-11-21", true);
        add("before", "2026-11-20", true);

        TestHousehold.runWithNone(cleanup::run);

        assertThat(exists("la-edge")).isTrue();
        assertThat(exists("before")).isFalse();
    }

    @Test
    void eachHouseholdIsCleanedInItsOwnZone() {
        UUID other = TestOwner.createPerson(jdbc, "o@example.com", "O");
        UUID othersHousehold = TestOwner.householdOf(jdbc, other);
        TestOwner.setTimeZone(jdbc, other, "UTC");
        UUID othersAccount = linkedAccount(othersHousehold, other, "item-2");
        add("la-edge", "2026-11-21", true);
        // In UTC it's already Dec 6, so Nov 21 is past the cutoff there.
        add(othersHousehold, othersAccount, "utc-edge", "2026-11-21", true);

        TestHousehold.runWithNone(cleanup::run);

        assertThat(exists("la-edge")).isTrue();
        assertThat(TestHousehold.call(othersHousehold, () -> exists("utc-edge"))).isFalse();
        assertThat(events.stream(TransactionsChanged.class))
                .singleElement()
                .satisfies(e -> assertThat(e.householdId()).isEqualTo(othersHousehold));
    }
}
