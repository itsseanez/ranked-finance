package com.rankedfinance.networth;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountMerge;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.AccountResponse;
import com.rankedfinance.accounts.AccountService;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.common.HouseholdWriteLock;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.Clock;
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

/** The fill commits through its own TransactionTemplate, so the test runs outside a transaction. */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({
    HouseholdWriteLock.class,
    TestcontainersConfiguration.class,
    SnapshotFillTest.Config.class,
    SnapshotFill.class,
    AccountRepository.class,
    AccountService.class,
    AccountMerge.class,
    com.rankedfinance.accounts.AccountMove.class,
    com.rankedfinance.accounts.AccountInUse.class,
    com.rankedfinance.common.HouseholdSwitch.class,
    UserRepository.class,
    com.rankedfinance.user.HouseholdRepository.class,
    com.rankedfinance.user.MembershipRepository.class
})
class SnapshotFillTest {

    @TestConfiguration
    static class Config {
        @Bean
        Clock clock() {
            return Clock.fixed(java.time.Instant.parse("2026-12-06T20:00:00Z"), ZoneOffset.UTC);
        }
    }

    static LocalDate dec(int day) {
        return LocalDate.of(2026, 12, day);
    }

    @Autowired SnapshotFill fill;
    @Autowired AccountRepository accounts;
    @Autowired AccountService accountService;
    @Autowired UserRepository users;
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

    private UUID account(UUID userId) {
        return accounts.insertManual(
                TestOwner.householdOf(jdbc, userId),
                userId,
                new NewManualAccount(
                        "Checking",
                        null,
                        null,
                        AccountKind.CASH,
                        "USD",
                        null,
                        null,
                        UpdateReminder.MONTHLY));
    }

    private void snap(UUID userId, UUID accountId, LocalDate date, String balance) {
        accounts.upsertSnapshot(
                TestOwner.householdOf(jdbc, userId), accountId, date, new BigDecimal(balance));
    }

    private Map<LocalDate, String> rows(UUID accountId) {
        Map<LocalDate, String> out = new LinkedHashMap<>();
        jdbc.sql("select date, balance from balance_snapshots where account_id = :id order by date")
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
    void missedDaysAreFilledWithoutOverwritingRealRows() {
        UUID id = account(owner);
        snap(owner, id, dec(1), "100.00");
        snap(owner, id, dec(3), "150.00");

        int written = fill.fillThrough(TestOwner.householdOf(jdbc, owner), dec(5));

        assertThat(written).isEqualTo(3);
        assertThat(rows(id))
                .containsExactly(
                        Map.entry(dec(1), "100.00"),
                        Map.entry(dec(2), "100.00"),
                        Map.entry(dec(3), "150.00"),
                        Map.entry(dec(4), "150.00"),
                        Map.entry(dec(5), "150.00"));
    }

    @Test
    void fillStopsTheDayBeforeAnAccountCloses() {
        UUID id = account(owner);
        snap(owner, id, dec(1), "100.00");
        accounts.setClosedOn(TestOwner.householdOf(jdbc, owner), id, dec(4));

        assertThat(fill.fillThrough(TestOwner.householdOf(jdbc, owner), dec(10))).isEqualTo(2);

        assertThat(rows(id).keySet()).containsExactly(dec(1), dec(2), dec(3));
    }

    @Test
    void accountsWithNoSnapshotAreSkipped() {
        UUID id = account(owner);

        assertThat(fill.fillThrough(TestOwner.householdOf(jdbc, owner), dec(5))).isZero();

        assertThat(rows(id)).isEmpty();
    }

    // v1 allows one user row (users_single_owner), so "another user" is an id with no accounts.
    @Test
    void otherUsersAreUntouched() {
        UUID id = account(owner);
        snap(owner, id, dec(1), "100.00");

        assertThat(fill.fillThrough(UUID.randomUUID(), dec(3))).isZero();

        assertThat(rows(id)).hasSize(1);
    }

    @Test
    void realWriteReplacesADerivedRow() {
        UUID id = account(owner);
        jdbc.sql(
                        "insert into balance_snapshots (account_id, household_id, date, balance, derived)"
                                + " values (:id, (select household_id from accounts where id = :id), :date, 40.00, true)")
                .param("id", id)
                .param("date", dec(2))
                .update();

        snap(owner, id, dec(2), "75.00");

        assertThat(rows(id)).containsExactly(Map.entry(dec(2), "75.00"));
        assertThat(
                        jdbc.sql("select derived from balance_snapshots where account_id = :id")
                                .param("id", id)
                                .query(Boolean.class)
                                .single())
                .isFalse();
    }

    @Test
    void fillingTwiceWritesNothingNew() {
        UUID id = account(owner);
        snap(owner, id, dec(1), "100.00");

        assertThat(fill.fillThrough(TestOwner.householdOf(jdbc, owner), dec(4))).isEqualTo(3);
        assertThat(fill.fillThrough(TestOwner.householdOf(jdbc, owner), dec(4))).isZero();
    }

    // Filled rows carry the last balance forward; they aren't the owner updating it.
    @Test
    void filledDaysDontCountAsAnUpdate() {
        UUID id = account(owner);
        LocalDate typed = dec(6).minusDays(40);
        snap(owner, id, typed, "100.00");

        fill.fillThrough(TestOwner.householdOf(jdbc, owner), dec(6));

        AccountResponse account = accountService.get(TestOwner.householdOf(jdbc, owner), owner, id);
        assertThat(account.balance()).isEqualTo("100.00");
        assertThat(account.balanceAsOf()).isEqualTo(typed);
        assertThat(account.needsUpdate()).isTrue();
        assertThat(
                        accountService
                                .health(TestOwner.householdOf(jdbc, owner), owner)
                                .needsAttention())
                .isEqualTo(1);
    }

    @Test
    void filledDaysDontStopADelete() {
        UUID id = account(owner);
        snap(owner, id, dec(5), "100.00");

        fill.fillThrough(TestOwner.householdOf(jdbc, owner), dec(6));

        assertThat(accountService.get(TestOwner.householdOf(jdbc, owner), owner, id).canDelete())
                .isTrue();
    }

    @Test
    void filledRowsAreMarkedAndARealWriteReplacesOne() {
        UUID id = account(owner);
        snap(owner, id, dec(4), "100.00");
        fill.fillThrough(TestOwner.householdOf(jdbc, owner), dec(6));

        snap(owner, id, dec(6), "120.00");

        assertThat(filledDates(id)).containsExactly(dec(5));
        assertThat(accountService.get(TestOwner.householdOf(jdbc, owner), owner, id).balanceAsOf())
                .isEqualTo(dec(6));
    }

    private java.util.List<LocalDate> filledDates(UUID accountId) {
        return jdbc.sql(
                        "select date from balance_snapshots where account_id = :id and filled"
                                + " order by date")
                .param("id", accountId)
                .query(LocalDate.class)
                .list();
    }

    @Test
    void runFillsThroughTheOwnersDate() {
        // Clock is 12:00 PM Dec 6 in Los Angeles (after 6 AM), so through = Dec 6.
        TestOwner.setTimeZone(jdbc, owner, "America/Los_Angeles");
        UUID id = account(owner);
        snap(owner, id, dec(4), "100.00");

        TestHousehold.runWithNone(fill::run);

        assertThat(rows(id).keySet()).containsExactly(dec(4), dec(5), dec(6));
    }

    @Test
    void runFillsEveryAccountOfTheHouseholdPrivateOnesIncluded() {
        TestOwner.setTimeZone(jdbc, owner, "America/Los_Angeles");
        UUID household = TestOwner.householdOf(jdbc, owner);
        UUID member = TestOwner.addMember(jdbc, household, "member@example.com", "Sam");
        UUID mine =
                accounts.insertManual(
                        household,
                        member,
                        new NewManualAccount(
                                "Mine",
                                null,
                                null,
                                AccountKind.CASH,
                                "USD",
                                null,
                                null,
                                UpdateReminder.MONTHLY,
                                null,
                                "private"));
        snap(owner, mine, dec(4), "100.00");

        TestHousehold.runWithNone(fill::run);

        assertThat(rows(mine).keySet()).containsExactly(dec(4), dec(5), dec(6));
        assertThat(
                        jdbc.sql(
                                        "select count(*) from balance_snapshots"
                                                + " where account_id = :id and household_id = :h")
                                .param("id", mine)
                                .param("h", household)
                                .query(Integer.class)
                                .single())
                .isEqualTo(3);
    }
}
