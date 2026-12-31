package com.rankedfinance.plan;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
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
@Import({TestcontainersConfiguration.class, IncomeDepositRepository.class, AccountRepository.class})
class IncomeDepositRepositoryTest {

    static final LocalDate FROM = LocalDate.of(2026, 12, 1);
    static final LocalDate TO = LocalDate.of(2026, 12, 20);
    static final LocalDate DAY = LocalDate.of(2026, 12, 10);

    @Autowired IncomeDepositRepository deposits;
    @Autowired AccountRepository accounts;
    @Autowired JdbcClient jdbc;

    UUID owner;
    UUID household;
    UUID checking;

    @BeforeEach
    void setUp() {
        owner = TestOwner.create(jdbc);
        household = TestOwner.householdOf(jdbc, owner);
        TestHousehold.enter(household);
        // The starter categories are loaded at app startup, which a slice test doesn't run.
        category("income.paycheck", "income");
        category("income.interest", "income");
        category("income.dividends", "income");
        category("income.tax_refund", "income");
        category("food.groceries", "spending");
        category("transfer.internal", "transfer");
        checking = account("Checking", "USD", "shared");
        deposit(checking, DAY, "1000.00", "income.paycheck");
    }

    private void category(String key, String kind) {
        jdbc.sql(
                        """
                        insert into categories (id, key, name, kind, position)
                        values (gen_random_uuid(), :key, :key, :kind, 1)
                        on conflict (key) do nothing
                        """)
                .param("key", key)
                .param("kind", kind)
                .update();
    }

    private UUID account(String name, String currency, String visibility) {
        return accounts.insertManual(
                household,
                owner,
                new NewManualAccount(
                        name,
                        null,
                        null,
                        AccountKind.CASH,
                        currency,
                        null,
                        null,
                        UpdateReminder.MONTHLY,
                        null,
                        visibility));
    }

    private UUID deposit(UUID account, LocalDate date, String amount, String category) {
        UUID id = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into transactions
                            (id, household_id, account_id, date, amount, currency, pending,
                             description, merchant, merchant_key, category_id)
                        select :id, a.household_id, a.id, :date, :amount, a.currency, false,
                               'ACME DIRECT DEP', 'Acme', 'ACME', c.id
                        from accounts a, categories c where a.id = :account and c.key = :category
                        """)
                .param("id", id)
                .param("account", account)
                .param("date", date)
                .param("amount", new BigDecimal(amount))
                .param("category", category)
                .update();
        return id;
    }

    /** Only the 1,000.00 paycheck from the setup counts, for both queries. */
    private void onlyThePaycheckCounts() {
        assertThat(deposits.recentDeposits(household, FROM, TO))
                .containsExactly(
                        new IncomeDeposit(
                                checking,
                                "Checking",
                                DAY,
                                new BigDecimal("1000.00"),
                                "Acme",
                                "ACME DIRECT DEP",
                                "ACME"));
        assertThat(deposits.earnedIncomeBetween(household, FROM, TO)).isEqualTo("1000.00");
    }

    @Test
    void anEarnedDepositCounts() {
        onlyThePaycheckCounts();
    }

    @Test
    void bothEndsOfTheRangeCountAndNothingOutsideIt() {
        deposit(checking, FROM, "1.00", "income.paycheck");
        deposit(checking, TO, "2.00", "income.paycheck");
        deposit(checking, FROM.minusDays(1), "40.00", "income.paycheck");
        deposit(checking, TO.plusDays(1), "80.00", "income.paycheck");

        assertThat(deposits.recentDeposits(household, FROM, TO))
                .extracting(IncomeDeposit::date)
                .isEqualTo(List.of(FROM, DAY, TO));
        assertThat(deposits.earnedIncomeBetween(household, FROM, TO)).isEqualTo("1003.00");
        assertThat(deposits.earnedIncomeBetween(household, TO.plusDays(5), TO.plusDays(9)))
                .isEqualTo("0.00");
    }

    @Test
    void privateAccountsAreLeftOut() {
        deposit(account("Mine", "USD", "private"), DAY, "500.00", "income.paycheck");

        onlyThePaycheckCounts();
    }

    @Test
    void anotherCurrencyIsLeftOut() {
        deposit(account("Loonies", "CAD", "shared"), DAY, "500.00", "income.paycheck");

        onlyThePaycheckCounts();
    }

    @Test
    void anAccountThatMayBeADuplicateIsLeftOut() {
        UUID same = account("Checking again", "USD", "shared");
        deposit(same, DAY, "1000.00", "income.paycheck");
        jdbc.sql("update accounts set possible_duplicate_of = :of where id = :id")
                .param("of", checking)
                .param("id", same)
                .update();

        onlyThePaycheckCounts();
    }

    @Test
    void depositsAfterTheAccountClosedAreLeftOut() {
        UUID old = account("Old", "USD", "shared");
        accounts.setClosedOn(household, old, DAY.minusDays(1));
        deposit(old, DAY, "500.00", "income.paycheck");

        onlyThePaycheckCounts();

        accounts.setClosedOn(household, old, DAY);
        assertThat(deposits.earnedIncomeBetween(household, FROM, TO)).isEqualTo("1500.00");
    }

    @Test
    void pendingDepositsAreLeftOut() {
        UUID pending = deposit(checking, DAY, "500.00", "income.paycheck");
        jdbc.sql("update transactions set pending = true where id = :id")
                .param("id", pending)
                .update();

        onlyThePaycheckCounts();
    }

    @Test
    void aSplitDepositCountsByItsLines() {
        UUID parent = deposit(checking, DAY, "900.00", "income.paycheck");
        UUID pay = deposit(checking, DAY, "700.00", "income.paycheck");
        UUID paidBack = deposit(checking, DAY, "200.00", "food.groceries");
        jdbc.sql("update transactions set parent_transaction_id = :parent where id in (:lines)")
                .param("parent", parent)
                .param("lines", List.of(pay, paidBack))
                .update();

        assertThat(deposits.recentDeposits(household, FROM, TO))
                .extracting(IncomeDeposit::amount)
                .containsExactlyInAnyOrder(new BigDecimal("1000.00"), new BigDecimal("700.00"));
        assertThat(deposits.earnedIncomeBetween(household, FROM, TO)).isEqualTo("1700.00");
    }

    @Test
    void onlyEarnedMoneyInCounts() {
        deposit(checking, DAY, "9.00", "income.interest");
        deposit(checking, DAY, "8.00", "income.dividends");
        deposit(checking, DAY, "700.00", "income.tax_refund");
        deposit(checking, DAY, "30.00", "food.groceries"); // a refund
        deposit(checking, DAY, "300.00", "transfer.internal");
        deposit(checking, DAY, "-50.00", "income.paycheck"); // taken back
        UUID uncategorized = deposit(checking, DAY, "60.00", "income.paycheck");
        jdbc.sql("update transactions set category_id = null where id = :id")
                .param("id", uncategorized)
                .update();

        // Proposals ignore the reversal; earned income nets it like monthly_totals does.
        assertThat(deposits.recentDeposits(household, FROM, TO))
                .extracting(IncomeDeposit::amount)
                .containsExactly(new BigDecimal("1000.00"));
        assertThat(deposits.earnedIncomeBetween(household, FROM, TO)).isEqualTo("950.00");
    }

    @Test
    void aNetReversalClampsEarnedIncomeToZero() {
        deposit(checking, DAY, "-1200.00", "income.paycheck");

        assertThat(deposits.recentDeposits(household, FROM, TO))
                .extracting(IncomeDeposit::amount)
                .containsExactly(new BigDecimal("1000.00"));
        assertThat(deposits.earnedIncomeBetween(household, FROM, TO)).isEqualTo("0.00");
    }

    @Test
    void anotherHouseholdsDepositsAreInvisible() {
        UUID other =
                TestOwner.householdOf(
                        jdbc, TestOwner.createPerson(jdbc, "other@example.com", "Other"));

        // Still inside the first household: the query's own filter keeps its rows out.
        assertThat(deposits.recentDeposits(other, FROM, TO)).isEmpty();
        assertThat(deposits.earnedIncomeBetween(other, FROM, TO)).isEqualTo("0.00");
        TestHousehold.enter(other);
        assertThat(deposits.recentDeposits(other, FROM, TO)).isEmpty();
        assertThat(deposits.recentDeposits(household, FROM, TO)).isEmpty();
    }
}
