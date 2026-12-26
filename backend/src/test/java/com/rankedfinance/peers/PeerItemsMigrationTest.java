package com.rankedfinance.peers;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.TestcontainersConfiguration;
import java.math.BigDecimal;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Types;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.testcontainers.postgresql.PostgreSQLContainer;

/**
 * V48 widens {@code peer_benchmarks} for item rows (CE spending means, SCF debts and assets). The
 * app role may only read the peer tables, so the inserts here run as the schema owner, on one
 * connection whose transaction is rolled back after each test: the shared database keeps only what
 * the generated migration wrote.
 */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import(TestcontainersConfiguration.class)
class PeerItemsMigrationTest {

    private static final String INSERT =
            """
            insert into peer_benchmarks (source, survey_year, dollar_month, unit, age_band,
              household_type, metric, item, percentile, rank, value, share, sample_size)
            values (?, 2025, null, 'household', 'all', 'all', ?, ?, ?, null, ?, ?, 300)
            """;

    @Autowired JdbcClient app;
    @Autowired PostgreSQLContainer postgres;

    Connection owner;

    @BeforeEach
    void connectAsOwner() throws SQLException {
        owner =
                DriverManager.getConnection(
                        postgres.getJdbcUrl(), postgres.getUsername(), postgres.getPassword());
        owner.setAutoCommit(false);
        // The generated R__ already has item rows for all households; clear them inside the
        // rolled-back transaction so each test's inserts are the only ones in their group.
        try (PreparedStatement s =
                owner.prepareStatement("delete from peer_benchmarks where item is not null")) {
            s.executeUpdate();
        }
    }

    @AfterEach
    void rollBack() throws SQLException {
        owner.rollback();
        owner.close();
    }

    @Test
    void oldRowsStillValid() {
        // Flyway ran the committed R__ after V48, or the context wouldn't have started; its 5C
        // rows (rank shares, net worth, income) all have a null item.
        Integer oldRows =
                app.sql(
                                """
                                select count(*) from peer_benchmarks
                                where item is null
                                  and metric in ('rank_share', 'net_worth', 'income_after_tax')
                                """)
                        .query(Integer.class)
                        .single();
        assertThat(oldRows).isPositive();
    }

    @Test
    void assetNeedsItem() throws SQLException {
        insert("SCF", "asset", "cash", 50, "1000.00", null);

        assertThatThrownBy(() -> insert("SCF", "asset", null, 50, "1000.00", null))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("peer_benchmarks_row_kind");
    }

    @Test
    void valueRowRejectsPercentile() throws SQLException {
        insert("CE", "spending_mean", "groceries", null, "812.34", null);

        assertThatThrownBy(() -> insert("CE", "spending_mean", "rent", 50, "1500.00", null))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("peer_benchmarks_row_kind");
    }

    @Test
    void sameItemTwiceRejected() throws SQLException {
        insert("CE", "spending_mean", "groceries", null, "812.34", null);
        insert("CE", "spending_mean", "rent", null, "1500.00", null);
        insert("SCF", "debt_holder_share", "card", null, null, "0.45000");

        assertThatThrownBy(() -> insert("CE", "spending_mean", "groceries", null, "900.00", null))
                .isInstanceOf(SQLException.class)
                .hasMessageContaining("peer_benchmarks_group");
    }

    private void insert(
            String source,
            String metric,
            String item,
            Integer percentile,
            String value,
            String share)
            throws SQLException {
        try (PreparedStatement s = owner.prepareStatement(INSERT)) {
            s.setString(1, source);
            s.setString(2, metric);
            s.setString(3, item);
            s.setObject(4, percentile, Types.SMALLINT);
            s.setObject(5, value == null ? null : new BigDecimal(value));
            s.setObject(6, share == null ? null : new BigDecimal(share));
            s.executeUpdate();
        }
    }
}
