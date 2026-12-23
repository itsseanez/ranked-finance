package com.rankedfinance.categories;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.FixedClock;
import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.AccountService;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

// The delete commits through AccountService, so the listener runs as it does in the app.
@SpringBootTest
@Import({TestcontainersConfiguration.class, FixedClock.class})
class AccountDeletedListenerTest {

    static final YearMonth OCT = YearMonth.of(2026, 10);
    static final YearMonth NOV = YearMonth.of(2026, 11);

    @Autowired AccountService service;
    @Autowired AccountRepository accounts;
    @Autowired CategoryRepository categories;
    @Autowired MonthlyTotalsRepository totals;
    @Autowired JdbcClient jdbc;

    UUID owner;
    UUID checking;
    UUID savings;

    @BeforeEach
    void setUp() {
        owner = TestOwner.create(jdbc);
        TestHousehold.enter(TestOwner.householdOf(jdbc, owner));
        checking = account("Checking");
        savings = account("Savings");
    }

    @AfterEach
    void deleteEverything() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private UUID account(String name) {
        return accounts.insertManual(
                TestOwner.householdOf(jdbc, owner),
                owner,
                new NewManualAccount(
                        name,
                        null,
                        null,
                        AccountKind.CASH,
                        "USD",
                        null,
                        null,
                        UpdateReminder.MONTHLY));
    }

    private UUID add(UUID accountId, LocalDate date, String amount, String categoryKey) {
        UUID id = UUID.randomUUID();
        jdbc.sql(
                        """
                        insert into transactions (id, household_id, account_id, provider_transaction_id,
                          date, amount, currency, pending, description, category_id)
                        values (:id, (select household_id from accounts where id = :a), :a, :p, :date, :amount, 'USD', false, 'x', :c)
                        """)
                .param("id", id)
                .param("a", accountId)
                .param("p", id.toString())
                .param("date", date)
                .param("amount", new BigDecimal(amount))
                .param("c", categories.findByKey(categoryKey).orElseThrow().id())
                .update();
        return id;
    }

    private List<Map<String, Object>> stored(YearMonth month) {
        return jdbc.sql(
                        """
                        select category_id, amount from monthly_totals
                        where household_id = :h and month = :m order by category_id
                        """)
                .param("h", TestOwner.householdOf(jdbc, owner))
                .param("m", month.atDay(1))
                .query()
                .listOfRows();
    }

    @Test
    void deletingRecomputesThatMonthsTotals() {
        add(checking, LocalDate.of(2026, 10, 3), "-40.00", "food.groceries");
        add(checking, LocalDate.of(2026, 11, 3), "-25.00", "food.groceries");
        add(savings, LocalDate.of(2026, 11, 4), "-10.00", "food.groceries");
        add(savings, LocalDate.of(2026, 11, 5), "300.00", "income.paycheck");
        totals.recompute(TestOwner.householdOf(jdbc, owner), Set.of(OCT, NOV));

        service.delete(TestOwner.householdOf(jdbc, owner), owner, checking);

        List<Map<String, Object>> oct = stored(OCT);
        List<Map<String, Object>> nov = stored(NOV);
        assertThat(oct).isEmpty();
        assertThat(totals.summary(TestOwner.householdOf(jdbc, owner), NOV).spending())
                .isEqualByComparingTo("10.00");
        totals.recompute(TestOwner.householdOf(jdbc, owner), Set.of(OCT, NOV));
        assertThat(stored(OCT)).isEqualTo(oct);
        assertThat(stored(NOV)).isEqualTo(nov);
    }

    @Test
    void theOtherHalfOfATransferStaysATransfer() {
        UUID out =
                add(checking, LocalDate.of(2026, 10, 31), "-500.00", "transfer.between_accounts");
        UUID in = add(savings, LocalDate.of(2026, 11, 2), "500.00", "transfer.between_accounts");
        add(savings, LocalDate.of(2026, 11, 4), "-10.00", "food.groceries");
        jdbc.sql(
                        """
                        update transactions set transfer_pair_id =
                          case when id = :out then :in else :out end
                        where id in (:out, :in)
                        """)
                .param("out", out)
                .param("in", in)
                .update();
        totals.recompute(TestOwner.householdOf(jdbc, owner), Set.of(OCT, NOV));
        List<Map<String, Object>> novBefore = stored(NOV);
        var before = totals.summary(TestOwner.householdOf(jdbc, owner), NOV);

        service.delete(TestOwner.householdOf(jdbc, owner), owner, checking);

        Map<String, Object> row =
                jdbc.sql(
                                """
                                select c.kind, t.transfer_pair_id from transactions t
                                join categories c on c.id = t.category_id where t.id = :id
                                """)
                        .param("id", in)
                        .query()
                        .singleRow();
        assertThat(row.get("kind")).isEqualTo("transfer");
        assertThat(row.get("transfer_pair_id")).isNull();
        assertThat(stored(NOV)).isEqualTo(novBefore);
        var after = totals.summary(TestOwner.householdOf(jdbc, owner), NOV);
        assertThat(after.spending()).isEqualByComparingTo(before.spending());
        assertThat(after.income()).isEqualByComparingTo(before.income());
        assertThat(stored(OCT)).isEmpty();
    }
}
