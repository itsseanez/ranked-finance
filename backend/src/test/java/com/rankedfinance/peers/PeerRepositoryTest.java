package com.rankedfinance.peers;

import static org.assertj.core.api.Assertions.assertThat;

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

        Map<Rank, BigDecimal> shares = repository.shares(singles);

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
        assertThat(shares.get(Rank.BRONZE)).isEqualTo(new BigDecimal("0.80000"));
        assertThat(shares.get(Rank.LEGEND)).isEqualTo(new BigDecimal("0.00100"));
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

    // The app's own role reads the generated rows (it has select on the peer tables).
    @Test
    void theAppRoleReadsTheGeneratedRows() {
        PeerRepository app = new PeerRepository(appJdbc);
        assertThat(app.shares(PeerGroup.ALL_HOUSEHOLDS)).hasSize(8);
        assertThat(app.cuts("net_worth", PeerGroup.ALL_HOUSEHOLDS).orElseThrow().p1to99())
                .hasSize(99);
        assertThat(app.editions()).hasSize(3);
    }
}
