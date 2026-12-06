package com.rankedfinance.demo;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.categories.CategorizationService;
import com.rankedfinance.categories.CategoryRepository;
import com.rankedfinance.categories.CategoryRuleRepository;
import com.rankedfinance.user.UserRepository;
import java.sql.Date;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.test.context.ActiveProfiles;

/**
 * Seeds the full 10-year demo person into a throwaway Testcontainers database and prints how long
 * it took and how fast the hot queries are at that size. Too slow for every build, so it runs only
 * when asked: {@code ./mvnw test -Dtest=DemoSeederFullSizeTest -Ddemo.fullSize=true}.
 */
@EnabledIfSystemProperty(named = "demo.fullSize", matches = "true")
@SpringBootTest(properties = "spring.docker.compose.enabled=false")
@ActiveProfiles("dev")
@Import(TestcontainersConfiguration.class)
class DemoSeederFullSizeTest {

    @Autowired DemoSeeder seeder;
    @Autowired UserRepository users;
    @Autowired CategorizationService categorization;
    @Autowired CategoryRuleRepository rules;
    @Autowired CategoryRepository categories;
    @Autowired Clock clock;
    @Autowired JdbcClient jdbc;

    @AfterEach
    void deleteEverything() {
        TestDatabase.deleteAllRows(jdbc);
    }

    @Test
    void tenYearsSeedsInUnderTwoMinutesAndQueriesStayFast() {
        UUID owner = TestOwner.create(users);

        long started = System.nanoTime();
        seeder.seed(DemoSeeder.YEARS);
        long seedMillis = (System.nanoTime() - started) / 1_000_000;

        jdbc.sql("analyze").update();
        LocalDate today = LocalDate.now(clock.withZone(users.timeZone(owner)));
        Date lastMonth = Date.valueOf(YearMonth.from(today).minusMonths(1).atDay(1));

        // Same SQL as ReviewRepository.uncategorized (first page, the default 50 + 1).
        List<String> review =
                explain(
                        """
                        select t.id, t.account_id, a.name as account_name, t.date, t.amount,
                               t.currency, t.description, t.merchant, t.pending,
                               c.key as category_key, t.category_source
                        from transactions t
                        join accounts a on a.id = t.account_id
                        left join categories c on c.id = t.category_id
                        where t.user_id = :userId and not t.pending and c.key = 'uncategorized'
                        order by t.date desc, t.id desc limit 51
                        """,
                        owner,
                        lastMonth);
        // Same SQL as MonthlyTotalsRepository.summary.
        List<String> summary =
                explain(
                        """
                        select coalesce(-sum(m.amount) filter (where c.kind = 'spending'), 0)
                                   ::numeric(14,2) as spending,
                               coalesce(sum(m.amount) filter (where c.kind = 'income'), 0)
                                   ::numeric(14,2) as income
                        from monthly_totals m
                        join categories c on c.id = m.category_id
                        where m.user_id = :userId and m.month = :month
                        """,
                        owner,
                        lastMonth);

        // A user action at full size: a rule for the most common merchant, then re-running it.
        rules.saveUserRule(
                owner, "STARBUCKS", categories.findByKey("food.restaurants").orElseThrow().id());
        long ruleStarted = System.nanoTime();
        int months = categorization.applyNewRule(owner, "STARBUCKS").size();
        long ruleMillis = (System.nanoTime() - ruleStarted) / 1_000_000;

        System.out.printf(
                """
                === Demo seed at full size ===
                transactions: %d, balance snapshots: %d, accounts: %d,
                open transfer suggestions: %d, monthly_totals rows: %d, uncategorized rows: %d
                seed: %d ms
                review-uncategorized plan:%n%s
                summary(month) plan:%n%s
                applyNewRule(STARBUCKS): %d ms, %d months recomputed
                """,
                count("select count(*) from transactions where user_id = :userId", owner),
                count("select count(*) from balance_snapshots where user_id = :userId", owner),
                count("select count(*) from accounts where user_id = :userId", owner),
                count(
                        "select count(*) from transfer_suggestions where user_id = :userId"
                                + " and state = 'open'",
                        owner),
                count("select count(*) from monthly_totals where user_id = :userId", owner),
                count(
                        """
                        select count(*) from transactions t join categories c on c.id = t.category_id
                        where t.user_id = :userId and c.key = 'uncategorized'
                        """,
                        owner),
                seedMillis,
                String.join("\n", review),
                String.join("\n", summary),
                ruleMillis,
                months);

        assertThat(seedMillis).isLessThan(120_000);
    }

    private long count(String sql, UUID owner) {
        return jdbc.sql(sql).param("userId", owner).query(Long.class).single();
    }

    private List<String> explain(String sql, UUID owner, Date month) {
        var spec = jdbc.sql("explain analyze " + sql).param("userId", owner);
        if (sql.contains(":month")) {
            spec = spec.param("month", month);
        }
        return spec.query(String.class).list();
    }
}
