package com.rankedfinance.ranks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.math.BigDecimal;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.PlatformTransactionManager;

@SpringBootTest
@Import(com.rankedfinance.TestcontainersConfiguration.class)
class RankDefinitionsTest {

    @Autowired RankDefinitions definitions;
    @Autowired JdbcClient jdbcClient;
    @Autowired PlatformTransactionManager transactionManager;

    // Other test classes truncate every table, so load again rather than rely on startup.
    @BeforeEach
    void load() {
        definitions.load();
    }

    // Put the table back after a test breaks it; other tests share the database.
    @AfterEach
    void restore() {
        definitions.load();
    }

    @Test
    void aMissingRankRowFailsWithAFixedMessage() {
        jdbcClient.sql("delete from rank_definitions where key = 'legend'").update();
        assertThatThrownBy(definitions::rules)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The rank definitions are incomplete.");
    }

    @Test
    void startupReplacesTheOldPlatinumRow() {
        // A database from before Platinum became debt only (Dec 12, 2026).
        jdbcClient
                .sql(
                        """
                        update rank_definitions
                           set measure = 'calendar_month',
                               params = '{"coverBelowApr": "5.000", "investedShare": "0.15"}'
                         where key = 'platinum'
                        """)
                .update();

        definitions.load();

        RankRules rules = definitions.rules();
        assertThat(rules.measure(Rank.PLATINUM)).isEqualTo(Measure.CURRENT);
        assertThat(rules.params(Rank.PLATINUM)).containsOnlyKeys("coverBelowApr");
    }

    @Test
    void loadsEachRanksPolicy() {
        RankRules rules = definitions.rules();
        assertThat(rules.graceDays(Rank.LEGEND)).isEqualTo(30);
        assertThat(rules.graceDays(Rank.SILVER)).isEqualTo(14);
        assertThat(rules.longestGrace()).isEqualTo(30);
        assertThat(rules.measure(Rank.PLATINUM)).isEqualTo(Measure.CURRENT);
        assertThat(rules.measure(Rank.LEGEND)).isEqualTo(Measure.ROLLING_AVERAGE);
        assertThat(rules.windowDays(Rank.LEGEND)).isEqualTo(30);
        assertThat(rules.measure(Rank.GOLD)).isEqualTo(Measure.AVERAGE_OF_MONTHS);
        assertThat(rules.measure(Rank.DIAMOND)).isEqualTo(Measure.ROLLING_AVERAGE);
        assertThat(rules.windowDays(Rank.DIAMOND)).isEqualTo(30);
        assertThat(rules.graceDays(Rank.DIAMOND)).isEqualTo(14);
    }

    @ParameterizedTest
    @CsvSource({
        "DIAMOND,AVERAGE_OF_MONTHS",
        "PLATINUM,AVERAGE_OF_MONTHS",
        "PLATINUM,ROLLING_AVERAGE",
        "GOLD,CURRENT"
    })
    void rejectsAMeasureTheRuleDoesNotSupport(Rank rank, Measure measure) {
        assertThatThrownBy(() -> TestRankRules.withMeasure(rank, measure, 30))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The rank definitions are incomplete.");
    }

    @Test
    void rejectsAWindowedMeasureWithoutAWindow() {
        assertThatThrownBy(
                        () -> TestRankRules.withMeasure(Rank.LEGEND, Measure.ROLLING_AVERAGE, null))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The rank definitions are incomplete.");
    }

    @Test
    void rejectsZeroGraceDays() {
        assertThatThrownBy(() -> TestRankRules.withGrace(Rank.GOLD, 0))
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The rank definitions are incomplete.");
    }

    @Test
    void aMissingParameterFailsWithAFixedMessage() {
        jdbcClient
                .sql("update rank_definitions set params = '{}'::jsonb where key = 'bronze'")
                .update();
        assertThatThrownBy(definitions::rules)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The rank definitions are incomplete.");
    }

    @Test
    void startupStopsWhenTheTableIsIncomplete() {
        // load() would repair the table, so this copy skips it to stand in for a bad file.
        RankDefinitions withBadData =
                new RankDefinitions(jdbcClient, transactionManager) {
                    @Override
                    public void load() {}
                };
        jdbcClient.sql("delete from rank_definitions where key = 'legend'").update();
        assertThatThrownBy(withBadData::loadOnStartup)
                .isInstanceOf(IllegalStateException.class)
                .hasMessage("The rank definitions are incomplete.");
    }

    @Test
    void everyRankIsLoadedInLadderOrder() {
        List<String> keys =
                jdbcClient
                        .sql("select key from rank_definitions order by position")
                        .query(String.class)
                        .list();
        assertThat(keys)
                .containsExactly(
                        "iron",
                        "bronze",
                        "silver",
                        "gold",
                        "platinum",
                        "diamond",
                        "master",
                        "grandmaster",
                        "legend");
        List<Integer> positions =
                jdbcClient
                        .sql("select position from rank_definitions order by position")
                        .query(Integer.class)
                        .list();
        assertThat(positions).containsExactly(0, 1, 2, 3, 4, 5, 6, 7, 8);
    }

    @Test
    void loadingTwiceChangesNothing() {
        String before = snapshot();
        definitions.load();
        assertThat(snapshot()).isEqualTo(before);
    }

    @Test
    void rulesReadTheShippedNumbers() {
        RankRules rules = definitions.rules();
        assertThat(rules.emergencyFund()).isEqualByComparingTo(new BigDecimal("1000.00"));
        assertThat(rules.maxApr()).isEqualByComparingTo(new BigDecimal("8.000"));
        assertThat(rules.graceDays(Rank.SILVER)).isEqualTo(14);
        assertThat(rules.longestGrace()).isEqualTo(30);
        assertThat(rules.params(Rank.SILVER)).containsOnlyKeys("maxApr");
        assertThat(rules.spendingMultiple(Rank.DIAMOND)).isEqualTo(1);
        assertThat(rules.spendingMultiple(Rank.MASTER)).isEqualTo(3);
        assertThat(rules.spendingMultiple(Rank.GRANDMASTER)).isEqualTo(10);
        assertThat(rules.spendingMultiple(Rank.LEGEND)).isEqualTo(25);
        assertThat(rules.spendingMonths()).isEqualTo(3);
        assertThat(rules.averageMonths()).isEqualTo(12);
        assertThat(rules.minMonths()).isEqualTo(2);
        assertThat(rules.coverBelowApr()).isEqualByComparingTo(new BigDecimal("5.000"));
        assertThat(rules.params(Rank.PLATINUM)).doesNotContainKey("windowDays");
        assertThat(rules.name(Rank.GRANDMASTER)).isEqualTo("Grandmaster");
    }

    @Test
    void aChangedRowChangesTheRules() {
        jdbcClient
                .sql(
                        "update rank_definitions set params = '{\"emergencyFund\":\"2000.00\"}'::jsonb"
                                + " where key = 'bronze'")
                .update();
        assertThat(definitions.rules().emergencyFund())
                .isEqualByComparingTo(new BigDecimal("2000.00"));
    }

    @Test
    void rankKeysRoundTripAndStack() {
        assertThat(Rank.of("gold")).isEqualTo(Rank.GOLD);
        assertThat(Rank.GOLD.key()).isEqualTo("gold");
        assertThat(Rank.GOLD.below()).contains(Rank.SILVER);
        assertThat(Rank.IRON.below()).isEmpty();
    }

    private String snapshot() {
        return jdbcClient
                .sql(
                        "select string_agg(key || name || position || grace_days || measure ||"
                                + " coalesce(window_days::text, '') || params::text, ','"
                                + " order by position) from rank_definitions")
                .query(String.class)
                .single();
    }
}
