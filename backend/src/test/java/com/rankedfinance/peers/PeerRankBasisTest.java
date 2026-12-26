package com.rankedfinance.peers;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.ranks.RankDefinitions;
import java.util.List;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * The SCF rank shares in {@code peer_benchmarks} were computed with the thresholds in {@code
 * peer_rank_basis}, which the generated {@code R__peer_benchmarks.sql} writes. This fails when
 * {@code ranks.json} (loaded into {@code rank_definitions}) changes a threshold the shares used, so
 * the shares can't silently describe different rules than the app's: rerun the pipeline.
 *
 * <p>There is no foreign key from the peer tables to {@code rank_definitions} (that table is filled
 * after Flyway, at startup), so this test is also what catches a rank key that drifted.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({TestcontainersConfiguration.class, RankDefinitions.class})
class PeerRankBasisTest {

    @Autowired JdbcClient jdbcClient;
    @Autowired RankDefinitions definitions;

    // A slice test has no ApplicationReadyEvent, so load ranks.json the way startup does.
    @BeforeEach
    void load() {
        definitions.load();
    }

    @Test
    void peerBasisMatchesRankDefinitions() {
        List<String> basisRanks =
                jdbcClient
                        .sql("select rank from peer_rank_basis order by rank")
                        .query(String.class)
                        .list();
        List<String> definedRanks =
                jdbcClient
                        .sql("select key from rank_definitions order by key")
                        .query(String.class)
                        .list();
        assertThat(basisRanks).isNotEmpty().isEqualTo(definedRanks);

        // Each stored threshold must equal the app's; parameters the pipeline doesn't read
        // (Gold's averageMonths, Legend's growth) may differ freely. @> is jsonb containment.
        List<String> drifted =
                jdbcClient
                        .sql(
                                """
                                select b.rank
                                from peer_rank_basis b
                                join rank_definitions d on d.key = b.rank
                                where not d.params @> b.params
                                order by b.rank
                                """)
                        .query(String.class)
                        .list();
        assertThat(drifted).isEmpty();
    }

    @Test
    void theAppRoleCanOnlyReadThePeerTables() {
        for (String table : List.of("peer_benchmarks", "peer_rank_basis", "peer_editions")) {
            assertThat(privilege(table, "select")).as(table + " select").isTrue();
            for (String write : List.of("insert", "update", "delete", "truncate")) {
                assertThat(privilege(table, write)).as(table + " " + write).isFalse();
            }
        }
    }

    @Test
    void theGeneratedMigrationFilledEveryTable() {
        for (String metric : List.of("rank_share", "net_worth", "income_after_tax")) {
            assertThat(
                            jdbcClient
                                    .sql("select count(*) from peer_benchmarks where metric = ?")
                                    .param(metric)
                                    .query(Integer.class)
                                    .single())
                    .as(metric)
                    .isPositive();
        }
        assertThat(
                        jdbcClient
                                .sql("select source from peer_editions order by source")
                                .query(String.class)
                                .list())
                .containsExactly("CE", "CPS", "SCF", "SIPP");
    }

    private boolean privilege(String table, String privilege) {
        return jdbcClient
                .sql("select has_table_privilege(current_user, ?, ?)")
                .param(table)
                .param(privilege)
                .query(Boolean.class)
                .single();
    }
}
