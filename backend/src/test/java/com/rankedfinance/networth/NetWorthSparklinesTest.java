package com.rankedfinance.networth;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.networth.SparklinesResponse.AccountSparkline;
import com.rankedfinance.networth.SparklinesResponse.GroupSparkline;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.time.ZonedDateTime;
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

/**
 * The sparklines through NetWorthService and real Postgres. The clock is 23:30 on Dec 22 for the
 * owner in Vancouver, when the server's UTC date is already Dec 23, so "today" is Dec 22.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
    TestcontainersConfiguration.class,
    NetWorthSparklinesTest.Config.class,
    NetWorthService.class,
    NetWorthRepository.class,
    AccountRepository.class,
    UserRepository.class,
    com.rankedfinance.user.HouseholdRepository.class
})
class NetWorthSparklinesTest {

    @TestConfiguration
    static class Config {
        @Bean
        Clock clock() {
            // Built from the local time rather than a UTC instant: British Columbia's offset
            // depends on the JVM's time-zone data (it is moving to permanent UTC-7).
            Instant lateOnDec22 =
                    ZonedDateTime.of(2026, 12, 22, 23, 30, 0, 0, ZoneId.of("America/Vancouver"))
                            .toInstant();
            return Clock.fixed(lateOnDec22, ZoneOffset.UTC);
        }
    }

    static final LocalDate TODAY = LocalDate.of(2026, 12, 22);

    @Autowired NetWorthService service;
    @Autowired AccountRepository accounts;
    @Autowired UserRepository users;
    @Autowired JdbcClient jdbc;

    UUID owner;

    @BeforeEach
    void setUp() {
        TestDatabase.deleteAllRows(jdbc);
        owner = TestOwner.create(jdbc);
        TestHousehold.enter(TestOwner.householdOf(jdbc, owner));
        TestOwner.setTimeZone(jdbc, owner, "America/Vancouver");
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private UUID account(String name, AccountKind kind, String currency) {
        return accounts.insertManual(
                TestOwner.householdOf(jdbc, owner),
                owner,
                new NewManualAccount(
                        name,
                        null,
                        null,
                        kind,
                        currency,
                        kind == AccountKind.DEBT ? new BigDecimal("20") : null,
                        null,
                        UpdateReminder.NEVER));
    }

    private UUID card(String name) {
        UUID id = account(name, AccountKind.DEBT, "USD");
        jdbc.sql("update accounts set debt_type = 'card' where id = :id").param("id", id).update();
        return id;
    }

    private void snap(UUID id, LocalDate date, String balance) {
        accounts.upsertSnapshot(
                TestOwner.householdOf(jdbc, owner), id, date, new BigDecimal(balance));
    }

    private AccountSparkline line(SparklinesResponse r, UUID id) {
        return r.accounts().stream()
                .filter(a -> a.accountId().equals(id))
                .findFirst()
                .orElseThrow();
    }

    private GroupSparkline group(SparklinesResponse r, String key) {
        return r.groups().stream().filter(g -> g.key().equals(key)).findFirst().orElseThrow();
    }

    @Test
    void sparklinesEndOnTheUsersToday() {
        SparklinesResponse r = service.sparklines(TestOwner.householdOf(jdbc, owner), owner);

        assertThat(r.to()).isEqualTo(TODAY);
        assertThat(r.from()).isEqualTo(LocalDate.of(2026, 11, 22));
    }

    @Test
    void sparklinesListOnlyVisibleOpenAccounts() {
        UUID checking = account("Checking", AccountKind.CASH, "USD");
        snap(checking, TODAY, "100.00");
        UUID hidden = account("Hidden", AccountKind.CASH, "USD");
        snap(hidden, TODAY, "100.00");
        jdbc.sql("update accounts set hidden = true where id = :id").param("id", hidden).update();
        UUID closed = account("Closed", AccountKind.CASH, "USD");
        snap(closed, TODAY.minusDays(3), "100.00");
        accounts.setClosedOn(TestOwner.householdOf(jdbc, owner), closed, TODAY);
        UUID cad = account("CAD cash", AccountKind.CASH, "CAD");
        snap(cad, TODAY, "700.00");

        SparklinesResponse r = service.sparklines(TestOwner.householdOf(jdbc, owner), owner);

        assertThat(r.accounts())
                .extracting(AccountSparkline::accountId)
                .containsExactlyInAnyOrder(checking, cad);
        // The other-currency account has its own line but stays out of the group (as /history).
        // The group counts what /history counts: the hidden account too, the closed one until
        // its close date (carried from Dec 19), never the CAD one.
        assertThat(line(r, cad).points()).containsExactly("700.00");
        assertThat(group(r, "cash").points())
                .containsExactly("100.00", "100.00", "100.00", "200.00");
    }

    @Test
    void anAccountsLineFillsThirtyOneDaysAndEndsWithItsLiveBalance() {
        UUID checking = account("Checking", AccountKind.CASH, "USD");
        snap(checking, LocalDate.of(2026, 11, 1), "1000.00");
        snap(checking, TODAY.minusDays(5), "900.00");
        snap(checking, TODAY, "760.00");

        AccountSparkline line =
                line(service.sparklines(TestOwner.householdOf(jdbc, owner), owner), checking);

        assertThat(line.points()).hasSize(31);
        assertThat(line.points().getFirst()).isEqualTo("1000.00");
        assertThat(line.points().get(25)).isEqualTo("900.00");
        assertThat(line.points().getLast()).isEqualTo("760.00");
        assertThat(line.percent()).isEqualTo("-24.0");
    }

    @Test
    void aNewAccountHasOnePointAndNoPercent() {
        UUID fresh = account("New", AccountKind.CASH, "USD");
        snap(fresh, TODAY, "50.00");

        AccountSparkline line =
                line(service.sparklines(TestOwner.householdOf(jdbc, owner), owner), fresh);

        assertThat(line.points()).containsExactly("50.00");
        assertThat(line.percent()).isNull();
    }

    @Test
    void groupLiveSumUsesRawBalances() {
        UUID card = card("Card");
        UUID otherCard = card("Other card");
        snap(card, TODAY.minusDays(30), "4000.00");
        snap(otherCard, TODAY.minusDays(30), "1000.00");
        snap(card, TODAY, "3000.00");
        snap(otherCard, TODAY, "1000.00");
        UUID checking = account("Checking", AccountKind.CASH, "USD");
        snap(checking, TODAY, "10.00");

        SparklinesResponse r = service.sparklines(TestOwner.householdOf(jdbc, owner), owner);

        // Only groups with a counted account, in the fixed order.
        assertThat(r.groups())
                .extracting(GroupSparkline::key)
                .containsExactly("cash", "credit_cards");
        GroupSparkline cards = group(r, "credit_cards");
        assertThat(cards.points()).hasSize(31);
        assertThat(cards.points().getFirst()).isEqualTo("5000.00");
        assertThat(cards.points().getLast()).isEqualTo("4000.00");
        assertThat(cards.percent()).isEqualTo("-20.0");
    }
}
