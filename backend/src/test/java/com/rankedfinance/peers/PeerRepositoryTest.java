package com.rankedfinance.peers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.ranks.Rank;
import java.math.BigDecimal;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Random;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataAccessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.datasource.SingleConnectionDataSource;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * The peer lookups against real Postgres. The benchmark tables belong to the install and the app
 * role may only read them, so each test writes its own rows as the schema owner, on one connection
 * that is rolled back afterwards: the real rows from {@code R__peer_benchmarks.sql} come back
 * untouched for every other test. The repository under test reads on that same connection.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import(TestcontainersConfiguration.class)
class PeerRepositoryTest {

    @Autowired PostgreSQLContainer postgres;
    @Autowired JdbcClient appJdbc;

    SingleConnectionDataSource owner;
    JdbcClient ownerJdbc;
    PeerRepository repository;

    @BeforeEach
    void connectAsOwner() {
        // One connection with auto-commit off: everything below is one transaction, rolled back.
        owner =
                new SingleConnectionDataSource(
                        postgres.getJdbcUrl(), "rankedfinance", "rankedfinance", true);
        owner.setAutoCommit(false);
        ownerJdbc = JdbcClient.create(owner);
        repository = new PeerRepository(ownerJdbc);
    }

    @AfterEach
    void rollBack() throws Exception {
        owner.getConnection().rollback();
        owner.destroy();
    }

    private void deleteGroup(String metric, PeerGroup g) {
        ownerJdbc
                .sql(
                        "delete from peer_benchmarks where metric = :m and unit = :u"
                                + " and age_band = :a and household_type = :t")
                .param("m", metric)
                .param("u", g.unit())
                .param("a", g.ageBand())
                .param("t", g.householdType())
                .update();
    }

    @Test
    void cutsReturnsNinetyNineInOrder() {
        PeerGroup couples = new PeerGroup("35_44", "couple", "household");
        deleteGroup("net_worth", couples);
        List<Integer> percentiles = new ArrayList<>();
        for (int p = 1; p <= 99; p++) {
            percentiles.add(p);
        }
        // Inserted out of order, so the order comes from the query.
        Collections.shuffle(percentiles, new Random(7));
        for (int p : percentiles) {
            ownerJdbc
                    .sql(
                            """
                            insert into peer_benchmarks (source, survey_year, dollar_month, unit,
                              age_band, household_type, metric, percentile, value, sample_size)
                            values ('SIPP', 2025, '2026-11-01', 'household', '35_44', 'couple',
                              'net_worth', :p, :v, 321)
                            """)
                    .param("p", p)
                    .param("v", new BigDecimal(p * 100 - 2000 + ".50"))
                    .update();
        }

        PeerRepository.Cuts cuts = repository.cuts("net_worth", couples).orElseThrow();

        assertThat(cuts.p1to99()).hasSize(99);
        assertThat(cuts.p1to99().get(0)).isEqualByComparingTo("-1900.50");
        assertThat(cuts.p1to99().get(49)).isEqualByComparingTo("3000.50");
        assertThat(cuts.p1to99().get(98)).isEqualByComparingTo("7900.50");
        assertThat(cuts.p1to99()).isSortedAccordingTo(BigDecimal::compareTo);
        assertThat(cuts.sampleSize()).isEqualTo(321);
        assertThat(cuts.source()).isEqualTo("SIPP");
        assertThat(cuts.surveyYear()).isEqualTo(2025);
        assertThat(cuts.dollarMonth()).isEqualTo(LocalDate.of(2026, 11, 1));
        // Another metric of the same group isn't mixed in.
        assertThat(repository.cuts("income_after_tax", couples).orElseThrow().source())
                .isEqualTo("CPS");
    }

    @Test
    void missingGroupIsEmpty() {
        // Couples are households; no survey has person-level couples, and SCF has no person rows.
        assertThat(repository.cuts("net_worth", new PeerGroup("35_44", "couple", "person")))
                .isEmpty();
        assertThat(repository.shares(new PeerGroup("all", "all", "person"))).isEmpty();
        // Too-small groups are left out by the pipeline (SCF single men 75 and over).
        assertThat(repository.shares(new PeerGroup("75_plus", "single_male", "household")))
                .isEmpty();
    }

    @Test
    void sharesByRank() {
        PeerGroup singles = new PeerGroup("45_54", "single", "household");
        deleteGroup("rank_share", singles);
        String[][] rows = {
            {"legend", "0.00100"},
            {"gold", "0.30000"},
            {"bronze", "0.80000"},
            {"master", "0.05000"},
            {"silver", "0.50000"},
            {"grandmaster", "0.01000"},
            {"diamond", "0.10000"},
            {"platinum", "0.20000"},
        };
        for (String[] row : rows) {
            ownerJdbc
                    .sql(
                            """
                            insert into peer_benchmarks (source, survey_year, unit, age_band,
                              household_type, metric, rank, share, sample_size)
                            values ('SCF', 2025, 'household', '45_54', 'single', 'rank_share',
                              :rank, :share, 812)
                            """)
                    .param("rank", row[0])
                    .param("share", new BigDecimal(row[1]))
                    .update();
        }

        Map<Rank, PeerRepository.RankShare> shares = repository.shares(singles);

        // Lowest rank first, Iron never (everyone starts there).
        assertThat(shares.keySet())
                .containsExactly(
                        Rank.BRONZE,
                        Rank.SILVER,
                        Rank.GOLD,
                        Rank.PLATINUM,
                        Rank.DIAMOND,
                        Rank.MASTER,
                        Rank.GRANDMASTER,
                        Rank.LEGEND);
        assertThat(shares.get(Rank.BRONZE).share()).isEqualTo(new BigDecimal("0.80000"));
        assertThat(shares.get(Rank.LEGEND).share()).isEqualTo(new BigDecimal("0.00100"));
        // A legacy row has no household count: null, not 0.
        assertThat(shares.get(Rank.BRONZE).households()).isNull();
    }

    private void insertDepth(String rank, int value, String share, Integer households) {
        ownerJdbc
                .sql(
                        """
                        insert into peer_benchmarks (source, survey_year, unit, age_band,
                          household_type, metric, rank, value, share, sample_size, households)
                        values ('SCF', 2025, 'household', '55_64', 'couple', 'rank_depth',
                          :rank, :value, :share, 640, :households)
                        """)
                .param("rank", rank)
                .param("value", new BigDecimal(value))
                .param("share", new BigDecimal(share))
                .param("households", households)
                .update();
    }

    @Test
    void sharesCarryTheirHouseholdCount() {
        PeerGroup g = new PeerGroup("55_64", "couple", "household");
        deleteGroup("rank_share", g);
        ownerJdbc
                .sql(
                        """
                        insert into peer_benchmarks (source, survey_year, unit, age_band,
                          household_type, metric, rank, share, sample_size, households)
                        values ('SCF', 2025, 'household', '55_64', 'couple', 'rank_share',
                          'bronze', 0.70000, 640, 450), ('SCF', 2025, 'household', '55_64',
                          'couple', 'rank_share', 'silver', 0.40000, 640, null)
                        """)
                .update();

        Map<Rank, PeerRepository.RankShare> shares = repository.shares(g);

        assertThat(shares.get(Rank.BRONZE).households()).isEqualTo(450);
        assertThat(shares.get(Rank.SILVER).households()).isNull();
        assertThat(shares.get(Rank.SILVER).share()).isEqualByComparingTo("0.40000");
    }

    @Test
    void depthStepsComeBackInOrder() {
        PeerGroup g = new PeerGroup("55_64", "couple", "household");
        deleteGroup("rank_depth", g);
        insertDepth("gold", 12, "0.20000", 130);
        insertDepth("gold", 0, "0.30000", 190);
        insertDepth("gold", 6, "0.25000", 160);
        insertDepth("silver", 0, "0.50000", 320);

        List<PeerRepository.DepthStep> steps = repository.depth(g, Rank.GOLD);

        assertThat(steps).extracting(PeerRepository.DepthStep::value).containsExactly(0, 6, 12);
        assertThat(steps.get(1).share()).isEqualByComparingTo("0.25000");
        assertThat(steps.get(1).households()).isEqualTo(160);
        assertThat(repository.depth(g, Rank.LEGEND)).isEmpty();
    }

    @Test
    void aDepthRowNeedsHouseholds() {
        PeerGroup g = new PeerGroup("55_64", "couple", "household");
        deleteGroup("rank_depth", g);

        assertThatThrownBy(() -> insertDepth("gold", 12, "0.20000", null))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void aNegativeHouseholdCountIsRefused() {
        PeerGroup g = new PeerGroup("55_64", "couple", "household");
        deleteGroup("rank_depth", g);

        assertThatThrownBy(() -> insertDepth("gold", 12, "0.20000", -1))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void aPercentileRowCannotCarryHouseholds() {
        PeerGroup g = new PeerGroup("55_64", "couple", "household");
        deleteGroup("net_worth", g);

        assertThatThrownBy(
                        () ->
                                ownerJdbc
                                        .sql(
                                                """
                                                insert into peer_benchmarks (source, survey_year,
                                                  dollar_month, unit, age_band, household_type,
                                                  metric, percentile, value, sample_size,
                                                  households)
                                                values ('SIPP', 2025, '2026-11-01', 'household',
                                                  '55_64', 'couple', 'net_worth', 50, 1000.00,
                                                  640, 10)
                                                """)
                                        .update())
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void depthIgnoresAnotherGroupsRows() {
        PeerGroup g = new PeerGroup("55_64", "couple", "household");
        PeerGroup other = new PeerGroup("55_64", "single", "household");
        deleteGroup("rank_depth", g);
        deleteGroup("rank_depth", other);
        insertDepth("gold", 6, "0.25000", 160);
        ownerJdbc
                .sql(
                        """
                        insert into peer_benchmarks (source, survey_year, unit, age_band,
                          household_type, metric, rank, value, share, sample_size, households)
                        values ('SCF', 2025, 'household', '55_64', 'single', 'rank_depth',
                          'gold', 3, 0.10000, 640, 40)
                        """)
                .update();

        assertThat(repository.depth(g, Rank.GOLD))
                .extracting(PeerRepository.DepthStep::value)
                .containsExactly(6);
        assertThat(repository.depth(other, Rank.GOLD))
                .extracting(PeerRepository.DepthStep::value)
                .containsExactly(3);
    }

    private void insertSavings(String rank, String unit, int value) {
        ownerJdbc
                .sql(
                        """
                        insert into peer_benchmarks (source, survey_year, unit, age_band,
                          household_type, metric, item, rank, value, share, sample_size, households)
                        values ('SCF', 2025, 'household', '55_64', 'couple', 'savings_depth',
                          :unit, :rank, :value, 0.10000, 640, 40)
                        """)
                .param("unit", unit)
                .param("rank", rank)
                .param("value", new BigDecimal(value))
                .update();
    }

    @Test
    void savingsCurvesAreKeptApartByRankAndUnit() {
        PeerGroup g = new PeerGroup("55_64", "couple", "household");
        deleteGroup("savings_depth", g);
        insertSavings("silver", "years", 6);
        insertSavings("silver", "years", 5);
        insertSavings("silver", "months", 6);
        insertSavings("iron", "years", 6);

        Map<PeerRepository.SavingsCurve, List<PeerRepository.DepthStep>> curves =
                repository.savings(g);

        assertThat(curves)
                .containsOnlyKeys(
                        new PeerRepository.SavingsCurve(Rank.IRON, "years"),
                        new PeerRepository.SavingsCurve(Rank.SILVER, "months"),
                        new PeerRepository.SavingsCurve(Rank.SILVER, "years"));
        assertThat(curves.get(new PeerRepository.SavingsCurve(Rank.SILVER, "years")))
                .extracting(PeerRepository.DepthStep::value)
                .containsExactly(5, 6);
        // One row per step.
        assertThatThrownBy(() -> insertSavings("iron", "years", 6))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void onlySavingsRowsMayNameIronAndTheyAlwaysNameARank() {
        PeerGroup g = new PeerGroup("55_64", "couple", "household");
        deleteGroup("rank_depth", g);
        deleteGroup("savings_depth", g);

        assertThatThrownBy(() -> insertDepth("iron", 1, "0.20000", 10))
                .isInstanceOf(DataAccessException.class);
        assertThatThrownBy(() -> insertSavings(null, "years", 6))
                .isInstanceOf(DataAccessException.class);
    }

    @Test
    void aDuplicateDepthStepIsRefused() {
        PeerGroup g = new PeerGroup("55_64", "couple", "household");
        deleteGroup("rank_depth", g);
        insertDepth("gold", 6, "0.25000", 160);

        assertThatThrownBy(() -> insertDepth("gold", 6, "0.10000", 50))
                .isInstanceOf(DuplicateKeyException.class);
    }

    @Test
    void editionsNewestFirst() {
        ownerJdbc.sql("delete from peer_editions").update();
        Object[][] rows = {
            {"SCF", 2025, null, "2026-01-10T00:00:00Z"},
            {"SIPP", 2025, LocalDate.of(2026, 11, 1), "2026-12-20T15:00:00Z"},
            {"CPS", 2026, LocalDate.of(2026, 11, 1), "2026-06-01T00:00:00Z"},
        };
        for (Object[] row : rows) {
            ownerJdbc
                    .sql(
                            "insert into peer_editions (source, survey_year, dollar_month,"
                                    + " loaded_at) values (:s, :y, :d, :at)")
                    .param("s", row[0])
                    .param("y", row[1])
                    .param("d", row[2])
                    .param("at", Timestamp.from(Instant.parse((String) row[3])))
                    .update();
        }

        assertThat(repository.editions())
                .containsExactly(
                        new PeerRepository.Edition(
                                "SIPP",
                                2025,
                                LocalDate.of(2026, 11, 1),
                                Instant.parse("2026-12-20T15:00:00Z")),
                        new PeerRepository.Edition(
                                "CPS",
                                2026,
                                LocalDate.of(2026, 11, 1),
                                Instant.parse("2026-06-01T00:00:00Z")),
                        new PeerRepository.Edition(
                                "SCF", 2025, null, Instant.parse("2026-01-10T00:00:00Z")));
    }

    private void itemRow(
            String metric, String item, PeerGroup g, String share, String value, int sample) {
        ownerJdbc
                .sql(
                        """
                        insert into peer_benchmarks (source, survey_year, dollar_month, unit,
                          age_band, household_type, metric, item, share, value, sample_size)
                        values (:source, 2025, :month, :u, :a, :t, :m, :item, :share, :value, :n)
                        """)
                .param("source", metric.equals("spending_mean") ? "CE" : "SCF")
                .param("month", share == null ? LocalDate.of(2026, 11, 1) : null)
                .param("u", g.unit())
                .param("a", g.ageBand())
                .param("t", g.householdType())
                .param("m", metric)
                .param("item", item)
                .param("share", share == null ? null : new BigDecimal(share))
                .param("value", value == null ? null : new BigDecimal(value))
                .param("n", sample)
                .update();
    }

    private void cutRows(String metric, String item, PeerGroup g, int offset) {
        for (int p = 1; p <= 99; p++) {
            ownerJdbc
                    .sql(
                            """
                            insert into peer_benchmarks (source, survey_year, dollar_month, unit,
                              age_band, household_type, metric, item, percentile, value,
                              sample_size)
                            values ('SCF', 2025, '2026-11-01', :u, :a, :t, :m, :item, :p, :v, 400)
                            """)
                    .param("u", g.unit())
                    .param("a", g.ageBand())
                    .param("t", g.householdType())
                    .param("m", metric)
                    .param("item", item)
                    .param("p", p)
                    .param("v", BigDecimal.valueOf(offset + p * 10L))
                    .update();
        }
    }

    @Test
    void itemValuesReadsOneGroup() {
        PeerGroup couples = new PeerGroup("35_44", "couple", "household");
        PeerGroup singles = new PeerGroup("35_44", "single", "household");
        deleteGroup("spending_mean", couples);
        deleteGroup("spending_mean", singles);
        deleteGroup("debt_holder_median", couples);
        itemRow("spending_mean", "groceries", couples, null, "812.40", 900);
        itemRow("spending_mean", "eating_out", couples, null, "390.00", 900);
        itemRow("spending_mean", "groceries", singles, null, "410.00", 700);
        itemRow("debt_holder_median", "card", couples, null, "6100.00", 300);

        assertThat(repository.itemValues("spending_mean", couples))
                .containsOnly(
                        Map.entry("groceries", new BigDecimal("812.40")),
                        Map.entry("eating_out", new BigDecimal("390.00")));
        assertThat(repository.itemValues("debt_holder_median", couples))
                .containsOnly(Map.entry("card", new BigDecimal("6100.00")));
        assertThat(repository.itemValues("spending_mean", new PeerGroup("all", "all", "person")))
                .isEmpty();
    }

    @Test
    void itemSharesIncludesNullItem() {
        PeerGroup couples = new PeerGroup("35_44", "couple", "household");
        deleteGroup("debt_holder_share", couples);
        deleteGroup("saved_share", couples);
        itemRow("debt_holder_share", "card", couples, "0.38000", null, 900);
        itemRow("debt_holder_share", "student", couples, "0.21000", null, 900);
        itemRow("saved_share", null, couples, "0.58000", null, 900);

        assertThat(repository.itemShares("debt_holder_share", couples))
                .containsOnly(
                        Map.entry("card", new BigDecimal("0.38000")),
                        Map.entry("student", new BigDecimal("0.21000")));
        // A whole-household share has no item; it comes back under "".
        assertThat(repository.itemShares("saved_share", couples))
                .containsOnly(Map.entry("", new BigDecimal("0.58000")));
    }

    @Test
    void cutsByItem() {
        PeerGroup couples = new PeerGroup("35_44", "couple", "household");
        deleteGroup("asset", couples);
        cutRows("asset", "cash", couples, 0);
        cutRows("asset", "home_equity", couples, 100000);

        PeerRepository.Cuts cash = repository.cuts("asset", "cash", couples).orElseThrow();
        PeerRepository.Cuts equity = repository.cuts("asset", "home_equity", couples).orElseThrow();

        assertThat(cash.p1to99()).hasSize(99);
        assertThat(cash.median()).isEqualByComparingTo("500");
        assertThat(cash.low()).isEqualByComparingTo("100");
        assertThat(cash.high()).isEqualByComparingTo("900");
        assertThat(equity.p1to99()).hasSize(99);
        assertThat(equity.median()).isEqualByComparingTo("100500");
        assertThat(equity.source()).isEqualTo("SCF");
        assertThat(equity.surveyYear()).isEqualTo(2025);
        assertThat(repository.cuts("asset", "retirement", couples)).isEmpty();
    }

    @Test
    void twoArgCutsIgnoresItemRows() {
        PeerGroup couples = new PeerGroup("35_44", "couple", "household");
        deleteGroup("asset", couples);
        deleteGroup("debt_total", couples);
        cutRows("asset", "cash", couples, 0);

        // Item rows are never read as the metric's whole-group cut points.
        assertThat(repository.cuts("asset", couples)).isEmpty();
        assertThat(repository.cuts("asset", null, couples)).isEmpty();

        cutRows("debt_total", null, couples, 7);
        assertThat(repository.cuts("debt_total", couples).orElseThrow().p1to99()).hasSize(99);
        assertThat(repository.cuts("debt_total", null, couples).orElseThrow().median())
                .isEqualByComparingTo("507");
    }

    // The app's own role reads the generated rows (it has select on the peer tables).
    @Test
    void theAppRoleReadsTheGeneratedRows() {
        PeerRepository app = new PeerRepository(appJdbc);
        assertThat(app.shares(PeerGroup.ALL_HOUSEHOLDS)).hasSize(8);
        assertThat(app.cuts("net_worth", PeerGroup.ALL_HOUSEHOLDS).orElseThrow().p1to99())
                .hasSize(99);
        assertThat(app.editions()).hasSize(4);
    }
}
