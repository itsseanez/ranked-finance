package com.rankedfinance.networth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountGroups;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.DebtType;
import com.rankedfinance.accounts.NewAsset;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.accounts.ValuationSource;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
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

/** Covers the repository's SQL through NetWorthService. Today is Dec 6 (New York default zone). */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({
    TestcontainersConfiguration.class,
    NetWorthRepositoryTest.Config.class,
    NetWorthService.class,
    NetWorthRepository.class,
    AccountRepository.class,
    UserRepository.class,
    com.rankedfinance.user.HouseholdRepository.class
})
class NetWorthRepositoryTest {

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

    @Autowired NetWorthService service;
    @Autowired NetWorthRepository repository;
    @Autowired AccountRepository accounts;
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

    private UUID cash(String name) {
        return account(name, AccountKind.CASH, "USD");
    }

    private void snap(UUID id, LocalDate date, String balance) {
        accounts.upsertSnapshot(
                TestOwner.householdOf(jdbc, owner), id, date, new BigDecimal(balance));
    }

    private void markDerived(UUID id, LocalDate date) {
        jdbc.sql("update balance_snapshots set derived = true where account_id = :id and date = :d")
                .param("id", id)
                .param("d", date)
                .update();
    }

    private NetWorthGroup group(NetWorthResponse r, String key) {
        return r.groups().stream().filter(g -> g.key().equals(key)).findFirst().orElseThrow();
    }

    @Test
    void onlyCountedAccountsAddUp() {
        UUID checking = cash("Checking");
        snap(checking, dec(6), "2000.00");
        UUID savings = cash("Savings");
        snap(savings, dec(6), "500.00");
        jdbc.sql("update accounts set hidden = true where id = :id").param("id", savings).update();
        UUID card = account("Card", AccountKind.DEBT, "USD");
        snap(card, dec(6), "300.00");
        jdbc.sql("update accounts set debt_type = 'card' where id = :id")
                .param("id", card)
                .update();
        UUID duplicate = cash("Linked checking");
        snap(duplicate, dec(6), "2000.00");
        jdbc.sql("update accounts set possible_duplicate_of = :of where id = :id")
                .param("of", checking)
                .param("id", duplicate)
                .update();
        UUID cad = account("CAD cash", AccountKind.CASH, "CAD");
        snap(cad, dec(6), "1000.00");

        NetWorthResponse r = service.netWorth(TestOwner.householdOf(jdbc, owner), owner);

        assertThat(r.total()).isEqualTo("2200.00");
        assertThat(r.currency()).isEqualTo("USD");
        assertThat(r.groups())
                .extracting(NetWorthGroup::key)
                .containsExactly("cash", "investments", "credit_cards", "loans", "property");
        assertThat(group(r, "cash").total()).isEqualTo("2500.00");
        assertThat(group(r, "credit_cards").total()).isEqualTo("-300.00");
        assertThat(group(r, "loans").total()).isEqualTo("0.00");
        assertThat(group(r, "investments").total()).isEqualTo("0.00");
        NetWorthGroup cash = group(r, "cash");
        assertThat(cash.accounts())
                .extracting(NetWorthAccount::name)
                .doesNotContain("Savings")
                .contains("CAD cash");
        assertThat(cash.accountCount()).isEqualTo(cash.accounts().size());
        assertThat(cash.accounts().stream().filter(a -> a.name().equals("CAD cash")).findFirst())
                .get()
                .satisfies(
                        a -> {
                            assertThat(a.inNetWorth()).isFalse();
                            assertThat(a.notCountedReason()).isEqualTo("currency");
                        });
        assertThat(
                        cash.accounts().stream()
                                .filter(a -> a.name().equals("Linked checking"))
                                .findFirst())
                .get()
                .satisfies(
                        a -> {
                            assertThat(a.inNetWorth()).isFalse();
                            assertThat(a.notCountedReason()).isEqualTo("duplicate");
                        });
        assertThat(cash.accounts().stream().filter(a -> a.name().equals("Checking")).findFirst())
                .get()
                .satisfies(
                        a -> {
                            assertThat(a.inNetWorth()).isTrue();
                            assertThat(a.notCountedReason()).isNull();
                            assertThat(a.balance()).isEqualTo("2000.00");
                        });
        assertThat(group(r, "credit_cards").accounts().get(0).balance()).isEqualTo("300.00");
    }

    @Test
    void aCardAndAMortgageSitInSeparateGroupsAndTheTotalIsUnchanged() {
        UUID checking = cash("Checking");
        snap(checking, dec(2), "1000.00");
        UUID card = account("Card", AccountKind.DEBT, "USD");
        snap(card, dec(2), "300.00");
        jdbc.sql("update accounts set debt_type = 'card' where id = :id")
                .param("id", card)
                .update();
        UUID mortgage = account("Mortgage", AccountKind.DEBT, "USD");
        snap(mortgage, dec(2), "5000.00");
        jdbc.sql("update accounts set debt_type = 'mortgage' where id = :id")
                .param("id", mortgage)
                .update();
        UUID otherDebt = account("Default-type debt", AccountKind.DEBT, "USD");
        snap(otherDebt, dec(2), "100.00");

        NetWorthResponse r = service.netWorth(TestOwner.householdOf(jdbc, owner), owner);

        assertThat(group(r, "credit_cards").total()).isEqualTo("-300.00");
        assertThat(group(r, "credit_cards").accounts())
                .extracting(NetWorthAccount::name)
                .containsExactly("Card");
        assertThat(group(r, "loans").total()).isEqualTo("-5100.00");
        assertThat(group(r, "loans").accounts())
                .extracting(NetWorthAccount::name)
                .containsExactlyInAnyOrder("Mortgage", "Default-type debt");
        assertThat(r.total()).isEqualTo("-4400.00");
    }

    private String equityOfHome() {
        return group(service.netWorth(TestOwner.householdOf(jdbc, owner), owner), "property")
                .accounts()
                .get(0)
                .equity();
    }

    // A paid-off (closed) loan, or one not counted, is no longer owed against the home.
    @Test
    void equitySubtractsOnlyACountedOpenLoan() {
        UUID loan = account("Mortgage", AccountKind.DEBT, "USD");
        snap(loan, dec(1), "250000.00");
        UUID home =
                accounts.insertAsset(
                        TestOwner.householdOf(jdbc, owner),
                        owner,
                        new NewAsset(
                                "Home",
                                AccountKind.PROPERTY,
                                "USD",
                                UpdateReminder.QUARTERLY,
                                null,
                                ValuationSource.MANUAL,
                                null,
                                null,
                                dec(1),
                                loan));
        snap(home, dec(1), "400000.00");
        assertThat(equityOfHome()).isEqualTo("150000.00");

        jdbc.sql("update accounts set possible_duplicate_of = :of where id = :id")
                .param("of", home)
                .param("id", loan)
                .update();
        assertThat(equityOfHome()).isEqualTo("400000.00");

        accounts.setPossibleDuplicateOf(TestOwner.householdOf(jdbc, owner), loan, null);
        accounts.setClosedOn(TestOwner.householdOf(jdbc, owner), loan, dec(3));
        assertThat(equityOfHome()).isEqualTo("400000.00");
    }

    @Test
    void historyAndWeekChangeApplyTheCountingRulesAndDebtSign() {
        UUID checking = cash("Checking");
        UUID savings = cash("Savings");
        jdbc.sql("update accounts set hidden = true where id = :id").param("id", savings).update();
        UUID card = account("Card", AccountKind.DEBT, "USD");
        UUID duplicate = cash("Linked checking");
        jdbc.sql("update accounts set possible_duplicate_of = :of where id = :id")
                .param("of", checking)
                .param("id", duplicate)
                .update();
        UUID cad = account("CAD cash", AccountKind.CASH, "CAD");
        // Seven days ago the checking account held 1,500.00; on the other days 2,000.00.
        // The uncounted duplicate and CAD accounts move between the days, so a leak would show.
        for (LocalDate day : List.of(dec(6).minusDays(7), dec(3), dec(6))) {
            boolean weekAgo = day.equals(dec(6).minusDays(7));
            snap(checking, day, weekAgo ? "1500.00" : "2000.00");
            snap(savings, day, "500.00");
            snap(card, day, "300.00");
            snap(duplicate, day, weekAgo ? "2000.00" : "2500.00");
            snap(cad, day, weekAgo ? "1000.00" : "1400.00");
        }

        // Counted: 2,000 + 500 - 300 = 2,200 now; 1,500 + 500 - 300 = 1,700 a week ago.
        assertThat(service.netWorth(TestOwner.householdOf(jdbc, owner), owner).changeThisWeek())
                .isEqualTo("500.00");
        assertThat(
                        service.history(
                                        TestOwner.householdOf(jdbc, owner),
                                        NetWorthRange.THIRTY_DAYS)
                                .points())
                .filteredOn(p -> p.date().equals(dec(3)))
                .extracting(NetWorthPoint::value)
                .containsExactly("2200.00");
    }

    @Test
    void closedAccountCountsUntilItsCloseDate() {
        UUID id = cash("Old");
        for (int d = 1; d <= 5; d++) {
            snap(id, dec(d), "100.00");
        }
        accounts.setClosedOn(TestOwner.householdOf(jdbc, owner), id, dec(4));

        List<NetWorthPoint> points =
                service.history(TestOwner.householdOf(jdbc, owner), NetWorthRange.THIRTY_DAYS)
                        .points();

        assertThat(points)
                .filteredOn(p -> p.date().isBefore(dec(6)))
                .extracting(NetWorthPoint::date)
                .containsExactly(dec(1), dec(2), dec(3));
        assertThat(service.netWorth(TestOwner.householdOf(jdbc, owner), owner).total())
                .isEqualTo("0.00");
    }

    @Test
    void liveTotalUsesTheLatestRowPerAccount() {
        UUID a = cash("A");
        // An older, different balance: taking the first row or summing every row would show it.
        snap(a, dec(1), "999.00");
        snap(a, dec(3), "100.00");
        UUID b = cash("B");
        snap(b, dec(6), "50.00");

        assertThat(service.netWorth(TestOwner.householdOf(jdbc, owner), owner).total())
                .isEqualTo("150.00");
    }

    @Test
    void weekChangeComparesWithSevenDaysAgo() {
        UUID a = cash("A");
        snap(a, dec(6), "130.00");
        snap(a, dec(5), "120.00");
        snap(a, dec(6).minusDays(7), "100.00");

        assertThat(service.netWorth(TestOwner.householdOf(jdbc, owner), owner).changeThisWeek())
                .isEqualTo("30.00");
    }

    @Test
    void newAccountIsNotAGainThisWeek() {
        UUID checking = cash("Checking");
        snap(checking, dec(6).minusDays(7), "1000.00");
        snap(checking, dec(6), "1100.00");
        UUID home = account("Home", AccountKind.PROPERTY, "USD");
        snap(home, dec(6), "420000.00");

        NetWorthResponse response = service.netWorth(TestOwner.householdOf(jdbc, owner), owner);

        assertThat(response.changeThisWeek()).isEqualTo("100.00");
        assertThat(response.total()).isEqualTo("421100.00");
    }

    @Test
    void accountClosedThisWeekIsNotALoss() {
        UUID checking = cash("Checking");
        snap(checking, dec(6).minusDays(7), "1000.00");
        snap(checking, dec(6), "1100.00");
        UUID old = cash("Old");
        snap(old, dec(6).minusDays(7), "500.00");
        snap(old, dec(4), "500.00");
        accounts.setClosedOn(TestOwner.householdOf(jdbc, owner), old, dec(5));

        assertThat(service.netWorth(TestOwner.householdOf(jdbc, owner), owner).changeThisWeek())
                .isEqualTo("100.00");
    }

    @Test
    void weekChangeStillSubtractsDebtsInTheComparison() {
        UUID card = account("Card", AccountKind.DEBT, "USD");
        snap(card, dec(6).minusDays(7), "300.00");
        snap(card, dec(6), "450.00");

        assertThat(service.netWorth(TestOwner.householdOf(jdbc, owner), owner).changeThisWeek())
                .isEqualTo("-150.00");
    }

    @Test
    void weekChangeIsNullWithoutHistory() {
        snap(cash("A"), dec(6), "130.00");

        assertThat(service.netWorth(TestOwner.householdOf(jdbc, owner), owner).changeThisWeek())
                .isNull();
    }

    @Test
    void allRangeIsWeeklyAndEndsToday() {
        UUID a = cash("A");
        for (int d = 0; d < 30; d++) {
            snap(a, dec(6).minusDays(d), "100.00");
        }

        List<NetWorthPoint> points =
                service.history(TestOwner.householdOf(jdbc, owner), NetWorthRange.ALL).points();

        assertThat(points)
                .extracting(NetWorthPoint::date)
                .containsExactly(
                        dec(5).minusDays(28),
                        dec(5).minusDays(21),
                        dec(5).minusDays(14),
                        dec(5).minusDays(7),
                        dec(5),
                        dec(6));
        assertThat(points.get(points.size() - 1).value()).isEqualTo("100.00");
    }

    @Test
    void thirtyDayRangeIsDailyFromTwentyNineDaysBack() {
        UUID a = cash("A");
        for (int d = 0; d < 40; d++) {
            snap(a, dec(6).minusDays(d), "100.00");
        }

        List<NetWorthPoint> points =
                service.history(TestOwner.householdOf(jdbc, owner), NetWorthRange.THIRTY_DAYS)
                        .points();

        assertThat(points).hasSize(30);
        assertThat(points.get(0).date()).isEqualTo(dec(6).minusDays(29));
        assertThat(points.get(29).date()).isEqualTo(dec(6));
    }

    @Test
    void derivedDaysAreFlagged() {
        UUID a = cash("A");
        snap(a, dec(4), "100.00");
        snap(a, dec(5), "100.00");
        markDerived(a, dec(4));

        List<NetWorthPoint> points =
                service.history(TestOwner.householdOf(jdbc, owner), NetWorthRange.THIRTY_DAYS)
                        .points();

        assertThat(points).extracting(NetWorthPoint::derived).containsExactly(true, false, false);
    }

    @Test
    void anotherHouseholdsAccountsNeverCount() {
        UUID a = cash("A");
        snap(a, dec(5), "100.00");
        UUID stranger = UUID.randomUUID();

        assertThat(repository.history(stranger, "USD", dec(1), dec(6), 1, null)).isEmpty();
        assertThat(repository.balancesOn(stranger, dec(5))).isEmpty();
        assertThat(
                        repository.history(
                                TestOwner.householdOf(jdbc, owner), "USD", dec(1), dec(6), 1, null))
                .hasSize(1);
    }

    /**
     * A debt of the given type, or of the type the account helper gives by default when null. A
     * debt with no type at all is impossible in the database (accounts_debt_has_type); that case is
     * covered in AccountGroupsTest.
     */
    private UUID debt(String name, String debtType) {
        UUID id = account(name, AccountKind.DEBT, "USD");
        if (debtType != null) {
            jdbc.sql("update accounts set debt_type = :t where id = :id")
                    .param("t", debtType)
                    .param("id", id)
                    .update();
        }
        return id;
    }

    private List<String> values(String group) {
        return service
                .history(TestOwner.householdOf(jdbc, owner), NetWorthRange.THIRTY_DAYS, group)
                .points()
                .stream()
                .filter(p -> p.date().isBefore(dec(6)))
                .map(NetWorthPoint::value)
                .toList();
    }

    @Test
    void historyForCreditCardsCountsOnlyCards() {
        UUID checking = cash("Checking");
        UUID card = debt("Card", "card");
        UUID mortgage = debt("Mortgage", "mortgage");
        UUID otherDebt = debt("Default-type debt", null);
        for (int d = 1; d <= 3; d++) {
            snap(checking, dec(d), "1000.00");
            snap(card, dec(d), "300.00");
            snap(mortgage, dec(d), "5000.00");
            snap(otherDebt, dec(d), "100.00");
        }

        assertThat(values("credit_cards")).containsExactly("-300.00", "-300.00", "-300.00");
    }

    @Test
    void historyForLoansIncludesDebtOfTheDefaultType() {
        UUID card = debt("Card", "card");
        UUID mortgage = debt("Mortgage", "mortgage");
        UUID otherDebt = debt("Default-type debt", null);
        for (int d = 1; d <= 3; d++) {
            snap(card, dec(d), "300.00");
            snap(mortgage, dec(d), "5000.00");
            snap(otherDebt, dec(d), "100.00");
        }

        assertThat(values("loans")).containsExactly("-5100.00", "-5100.00", "-5100.00");
    }

    @Test
    void historyWithNoGroupIsUnchanged() {
        UUID checking = cash("Checking");
        UUID card = debt("Card", "card");
        UUID otherDebt = debt("Default-type debt", null);
        for (int d = 1; d <= 3; d++) {
            snap(checking, dec(d), "1000.00");
            snap(card, dec(d), "300.00");
            snap(otherDebt, dec(d), "100.00");
        }

        assertThat(values(null)).containsExactly("600.00", "600.00", "600.00");
    }

    @Test
    void theLastPointOfAGroupIsThatGroupsLiveTotal() {
        UUID checking = cash("Checking");
        UUID card = debt("Card", "card");
        snap(checking, dec(6), "1000.00");
        snap(card, dec(6), "300.00");

        List<NetWorthPoint> points =
                service.history(
                                TestOwner.householdOf(jdbc, owner),
                                NetWorthRange.THIRTY_DAYS,
                                "credit_cards")
                        .points();

        assertThat(points.get(points.size() - 1).value()).isEqualTo("-300.00");
    }

    static LocalDate nov(int day) {
        return LocalDate.of(2026, 11, day);
    }

    @Test
    void accountSnapshotsReadsTheRangeAndOneCarryIn() {
        UUID checking = cash("Checking");
        snap(checking, nov(1), "900.00");
        snap(checking, nov(20), "1000.00");
        snap(checking, dec(5), "1100.00");

        var snapshots =
                repository.accountSnapshots(
                        TestOwner.householdOf(jdbc, owner), owner, nov(22), dec(22));

        assertThat(snapshots).containsOnlyKeys(checking);
        // v1 allows one user (users_single_owner), so another user is a random id, as elsewhere.
        assertThat(repository.accountSnapshots(UUID.randomUUID(), owner, nov(22), dec(22)))
                .isEmpty();
        assertThat(snapshots.get(checking))
                .containsExactly(
                        java.util.Map.entry(nov(20), new BigDecimal("1000.00")),
                        java.util.Map.entry(dec(5), new BigDecimal("1100.00")));
    }

    @Test
    void groupDaysSumsRawBalancesPerGroup() {
        UUID card = debt("Card", "card");
        UUID otherCard = debt("Other card", "card");
        snap(card, dec(1), "3000.00");
        snap(otherCard, dec(1), "1000.00");
        UUID cad = account("CAD cash", AccountKind.CASH, "CAD");
        UUID old = cash("Old");
        for (int d = 1; d <= 5; d++) {
            snap(cad, dec(d), "1000.00");
            snap(old, dec(d), "100.00");
        }
        accounts.setClosedOn(TestOwner.householdOf(jdbc, owner), old, dec(3));

        var days =
                repository.groupDays(TestOwner.householdOf(jdbc, owner), "USD", nov(22), dec(22));

        assertThat(days).containsOnlyKeys("credit_cards", "cash");
        assertThat(days.get("credit_cards"))
                .containsExactly(java.util.Map.entry(dec(1), new BigDecimal("4000.00")));
        assertThat(days.get("cash"))
                .containsExactly(
                        java.util.Map.entry(dec(1), new BigDecimal("100.00")),
                        java.util.Map.entry(dec(2), new BigDecimal("100.00")));
        assertThat(repository.groupDays(UUID.randomUUID(), "USD", nov(22), dec(22))).isEmpty();
    }

    // The SQL group expression and AccountGroups.of are two copies of one rule; this keeps them
    // equal.
    @Test
    void sqlGroupMatchesAccountGroupsForEveryValidCombination() {
        record Combo(AccountKind kind, DebtType debtType) {}
        List<Combo> combos = new java.util.ArrayList<>();
        for (AccountKind kind : AccountKind.values()) {
            // The database requires a debt_type on a debt (accounts_debt_has_type), so a null
            // type is only ever seen in Java; AccountGroupsTest covers it.
            if (kind == AccountKind.DEBT) {
                for (DebtType t : DebtType.values()) {
                    combos.add(new Combo(kind, t));
                }
            } else {
                combos.add(new Combo(kind, null));
            }
        }
        for (Combo c : combos) {
            UUID id = account("A " + c, AccountKind.CASH, "USD");
            jdbc.sql("update accounts set kind = :k, debt_type = :t where id = :id")
                    .param("k", c.kind().name().toLowerCase())
                    .param("t", c.debtType() == null ? null : c.debtType().name().toLowerCase())
                    .param("id", id)
                    .update();
            snap(id, dec(1), "10.00");
            String expected = AccountGroups.of(c.kind(), c.debtType());
            for (String key : AccountGroups.KEYS) {
                List<NetWorthRepository.Day> days =
                        repository.history(
                                TestOwner.householdOf(jdbc, owner), "USD", dec(1), dec(1), 1, key);
                assertThat(!days.isEmpty())
                        .as("%s in group %s", c, key)
                        .isEqualTo(key.equals(expected));
            }
            jdbc.sql("delete from balance_snapshots where account_id = :id")
                    .param("id", id)
                    .update();
            jdbc.sql("delete from accounts where id = :id").param("id", id).update();
        }
    }

    private static java.util.Map<String, BigDecimal> on(
            List<NetWorthRepository.TypeDay> rows, LocalDate date) {
        java.util.Map<String, BigDecimal> out = new java.util.HashMap<>();
        rows.stream()
                .filter(r -> r.date().equals(date))
                .forEach(r -> out.put(r.group(), r.value()));
        return out;
    }

    @Test
    void byTypeUsesThePanelsGroupsWithDebtsNegative() {
        for (AccountKind kind : AccountKind.values()) {
            if (kind != AccountKind.DEBT) {
                snap(account(kind.name(), kind, "USD"), dec(6), "100.00");
            }
        }
        snap(debt("Card", "card"), dec(6), "100.00");
        snap(debt("Mortgage", "mortgage"), dec(6), "250.00");
        snap(debt("Student", "student"), dec(6), "50.00");
        // An untyped debt: the database can't hold a null debt_type (accounts_debt_has_type), so a
        // debt added without one is stored as OTHER, the unknown type. It still counts as a loan.
        snap(debt("Other", null), dec(6), "40.00");

        List<NetWorthRepository.TypeDay> rows =
                repository.byTypeBetween(
                        TestOwner.householdOf(jdbc, owner), "USD", dec(1), dec(6), false);

        NetWorthResponse home = service.netWorth(TestOwner.householdOf(jdbc, owner), owner);
        java.util.Map<String, BigDecimal> last = on(rows, dec(6));
        assertThat(last).containsOnlyKeys(AccountGroups.KEYS);
        for (NetWorthGroup g : home.groups()) {
            assertThat(last.get(g.key())).isEqualByComparingTo(g.total());
        }
        assertThat(last.get("cash")).isEqualByComparingTo("100.00");
        assertThat(last.get("investments")).isEqualByComparingTo("400.00");
        assertThat(last.get("credit_cards")).isEqualByComparingTo("-100.00");
        assertThat(last.get("loans")).isEqualByComparingTo("-340.00");
        assertThat(last.get("property")).isEqualByComparingTo("200.00");
    }

    @Test
    void monthEndsKeepsLastDayOfEachMonthAndTheEnd() {
        UUID a = cash("A");
        for (LocalDate d :
                List.of(
                        LocalDate.of(2026, 9, 29),
                        LocalDate.of(2026, 9, 30),
                        LocalDate.of(2026, 10, 15),
                        LocalDate.of(2026, 10, 31),
                        LocalDate.of(2026, 11, 30),
                        LocalDate.of(2026, 12, 2),
                        LocalDate.of(2026, 12, 5))) {
            snap(a, d, "100.00");
        }

        List<NetWorthRepository.TypeDay> rows =
                repository.byTypeBetween(
                        TestOwner.householdOf(jdbc, owner),
                        "USD",
                        LocalDate.of(2026, 9, 1),
                        dec(5),
                        true);

        assertThat(rows)
                .extracting(NetWorthRepository.TypeDay::date)
                .containsExactly(
                        LocalDate.of(2026, 9, 30),
                        LocalDate.of(2026, 10, 31),
                        LocalDate.of(2026, 11, 30),
                        dec(5));
    }

    @Test
    void closedAccountDropsAfterItsCloseDate() {
        UUID id = cash("Old");
        for (int d = 1; d <= 5; d++) {
            snap(id, dec(d), "100.00");
        }
        accounts.setClosedOn(TestOwner.householdOf(jdbc, owner), id, dec(4));

        List<NetWorthRepository.TypeDay> rows =
                repository.byTypeBetween(
                        TestOwner.householdOf(jdbc, owner), "USD", dec(1), dec(6), false);

        assertThat(rows)
                .extracting(NetWorthRepository.TypeDay::date)
                .containsExactly(dec(1), dec(2), dec(3));
    }

    @Test
    void monthEndPointsCountOnlyCountedHomeCurrencyOpenAccounts() {
        LocalDate monthEnd = LocalDate.of(2026, 10, 31);
        LocalDate to = LocalDate.of(2026, 11, 2);
        UUID counted = cash("Counted");
        UUID cad = account("CAD cash", AccountKind.CASH, "CAD");
        UUID closed = cash("Closed");
        UUID duplicate = cash("Duplicate");
        accounts.setClosedOn(
                TestOwner.householdOf(jdbc, owner), closed, LocalDate.of(2026, 10, 15));
        jdbc.sql("update accounts set possible_duplicate_of = :of where id = :id")
                .param("of", counted)
                .param("id", duplicate)
                .update();
        for (LocalDate d : List.of(monthEnd, to)) {
            snap(counted, d, "100.00");
            snap(cad, d, "900.00");
            snap(closed, d, "50.00");
            snap(duplicate, d, "70.00");
        }

        List<NetWorthRepository.TypeDay> rows =
                repository.byTypeBetween(
                        TestOwner.householdOf(jdbc, owner),
                        "USD",
                        LocalDate.of(2026, 10, 1),
                        to,
                        true);

        assertThat(rows)
                .extracting(NetWorthRepository.TypeDay::date, NetWorthRepository.TypeDay::value)
                .containsExactly(
                        tuple(monthEnd, new BigDecimal("100.00")),
                        tuple(to, new BigDecimal("100.00")));
    }

    // Household totals count shared accounts only, on every past day as well as today; the one
    // per-account read follows the viewer's rule.
    @Test
    void pastTotalsAndOthersSnapshotsLeaveOutPrivateAccounts() {
        UUID household = TestOwner.householdOf(jdbc, owner);
        UUID member = TestOwner.addMember(jdbc, household, "member@example.com", "Sam");
        UUID shared = cash("Joint");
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
                                UpdateReminder.NEVER,
                                null,
                                "private"));
        for (int d = 1; d <= 3; d++) {
            snap(shared, dec(d), "100.00");
            snap(mine, dec(d), "5000.00");
        }

        assertThat(repository.history(household, "USD", dec(1), dec(3), 1, null))
                .extracting(d -> d.value().toPlainString())
                .containsExactly("100.00", "100.00", "100.00");
        assertThat(repository.history(household, "USD", dec(1), dec(3), 1, "cash"))
                .extracting(d -> d.value().toPlainString())
                .containsExactly("100.00", "100.00", "100.00");
        assertThat(repository.byTypeBetween(household, "USD", dec(1), dec(3), false))
                .extracting(d -> d.value().toPlainString())
                .containsExactly("100.00", "100.00", "100.00");
        assertThat(repository.groupDays(household, "USD", dec(1), dec(3)).get("cash").values())
                .extracting(BigDecimal::toPlainString)
                .containsExactly("100.00", "100.00", "100.00");
        assertThat(repository.accountSnapshots(household, owner, dec(2), dec(3)))
                .containsOnlyKeys(shared);
        assertThat(repository.accountSnapshots(household, member, dec(2), dec(3)))
                .containsOnlyKeys(shared, mine);
    }

    @Test
    void earliestDateIsTheFirstDayTheViewCounts() {
        UUID household = TestOwner.householdOf(jdbc, owner);
        UUID member = TestOwner.addMember(jdbc, household, "member@example.com", "Sam");
        UUID joint = cash("Joint");
        snap(joint, dec(4), "100.00");
        UUID secret =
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
                                UpdateReminder.NEVER,
                                null,
                                "private"));
        snap(secret, dec(2), "5000.00");
        // Counted by nobody: another currency, an open duplicate question, and a row from the day
        // its account closed.
        snap(account("CAD cash", AccountKind.CASH, "CAD"), dec(1), "900.00");
        UUID duplicate = cash("Duplicate");
        snap(duplicate, dec(1), "70.00");
        jdbc.sql("update accounts set possible_duplicate_of = :of where id = :id")
                .param("of", joint)
                .param("id", duplicate)
                .update();
        UUID closed = cash("Closed");
        snap(closed, dec(1), "50.00");
        accounts.setClosedOn(household, closed, dec(1));

        assertThat(repository.earliestDate(household, null, "USD")).contains(dec(4));
        assertThat(repository.earliestDate(household, owner, "USD")).contains(dec(4));
        assertThat(repository.earliestDate(household, member, "USD")).contains(dec(2));
        assertThat(repository.earliestDate(household, null, "CAD")).contains(dec(1));

        // Closed later, the account counted until then.
        accounts.setClosedOn(household, closed, dec(3));
        assertThat(repository.earliestDate(household, null, "USD")).contains(dec(1));
        assertThat(repository.earliestDate(UUID.randomUUID(), null, "USD")).isEmpty();
    }
}
