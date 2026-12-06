package com.rankedfinance.demo;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.categories.MonthlyTotalsRepository;
import com.rankedfinance.demo.DemoData.Flow;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

// The dev profile turns on Docker Compose; tests use Testcontainers instead.
@SpringBootTest(properties = "spring.docker.compose.enabled=false")
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class DemoSeederTest {

    @Autowired DemoSeeder seeder;
    @Autowired UserRepository users;
    @Autowired AccountRepository accounts;
    @Autowired MonthlyTotalsRepository totals;
    @Autowired Clock clock;
    @Autowired JdbcClient jdbc;

    UUID owner;

    @BeforeEach
    void createOwner() {
        owner = TestOwner.create(users);
    }

    @AfterEach
    void deleteEverything() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private long count(String sql) {
        return jdbc.sql(sql).param("userId", owner).query(Long.class).single();
    }

    @Test
    void seedsAccountsTransactionsAndTotals() {
        seeder.seed(1);

        LocalDate today = LocalDate.now(clock.withZone(users.timeZone(owner)));
        DemoData expected = DemoPersona.generate(DemoSeeder.SEED, today, 1);
        assertThat(count("select count(*) from accounts where user_id = :userId")).isEqualTo(15);
        assertThat(
                        count(
                                "select count(*) from accounts where user_id = :userId"
                                        + " and source = 'manual' and update_reminder = 'never'"))
                .isEqualTo(15);
        assertThat(count("select count(*) from accounts where user_id = :userId and hidden"))
                .isEqualTo(1);
        assertThat(
                        count(
                                "select count(*) from accounts where user_id = :userId"
                                        + " and closed_on is not null"))
                .isEqualTo(1);
        assertThat(count("select count(*) from transactions where user_id = :userId"))
                .isEqualTo(expected.transactions().size());
        // The seeder's categorize pass stores every row's merchant key.
        assertThat(
                        count(
                                "select count(*) from transactions"
                                        + " where user_id = :userId and merchant_key is null"))
                .isZero();
        assertThat(count("select count(*) from balance_snapshots where user_id = :userId"))
                .isEqualTo(expected.accounts().stream().mapToInt(a -> a.balances().size()).sum());

        // Categorization ran: every row has a category, and the card payments and the mortgage's
        // receiving side are transfers.
        assertThat(
                        count(
                                "select count(*) from transactions where user_id = :userId"
                                        + " and category_id is null"))
                .isZero();
        assertThat(
                        count(
                                """
                                select count(*) from transactions t
                                join categories c on c.id = t.category_id
                                where t.user_id = :userId and t.description like '%AUTOPAY%'
                                  and c.key <> 'transfer.card_payment'
                                """))
                .isZero();
        assertThat(
                        count(
                                """
                                select count(*) from transactions t
                                join categories c on c.id = t.category_id
                                join accounts a on a.id = t.account_id
                                where t.user_id = :userId and a.kind = 'debt' and t.amount > 0
                                  and t.description like '%HOME MTG%'
                                  and c.key <> 'transfer.payment_received'
                                """))
                .isZero();
        // Transfer suggestions ran.
        assertThat(
                        count(
                                "select count(*) from transfer_suggestions where user_id = :userId"
                                        + " and state = 'open'"))
                .isPositive();

        // Monthly totals ran, and last month's spending is what the generator meant to spend.
        YearMonth lastMonth = YearMonth.from(today).minusMonths(1);
        BigDecimal intended =
                expected.transactions().stream()
                        .filter(t -> t.flow() == Flow.SPENDING)
                        .filter(t -> YearMonth.from(t.date()).equals(lastMonth))
                        .map(t -> t.amount().negate())
                        .reduce(BigDecimal.ZERO, BigDecimal::add);
        assertThat(totals.summary(owner, lastMonth).spending()).isEqualByComparingTo(intended);
        assertThat(totals.summary(owner, lastMonth).income()).isPositive();
    }

    @Test
    void refusesWhenTheOwnerHasAccounts() {
        accounts.insertManual(
                owner,
                new NewManualAccount(
                        "Checking",
                        null,
                        null,
                        AccountKind.CASH,
                        "USD",
                        null,
                        null,
                        UpdateReminder.MONTHLY));

        assertThatThrownBy(() -> seeder.seed(1)).isInstanceOf(IllegalStateException.class);

        assertThat(count("select count(*) from accounts where user_id = :userId")).isEqualTo(1);
        assertThat(count("select count(*) from transactions where user_id = :userId")).isZero();
        assertThat(count("select count(*) from balance_snapshots where user_id = :userId"))
                .isZero();
    }
}
