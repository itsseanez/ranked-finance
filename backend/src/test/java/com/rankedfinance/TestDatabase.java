package com.rankedfinance;

import com.rankedfinance.categories.StarterData;
import com.rankedfinance.ranks.RankDefinitions;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;

/**
 * Empties every app table between tests. MockMvc requests commit, so tests that write call this
 * from {@code @AfterEach}. It finds the tables itself, so a table added in a later migration can't
 * be forgotten and leave rows behind for the next test.
 *
 * <p>The sweep also empties {@code categories} and {@code category_rules}, which the app loads only
 * once per Spring context at startup. Every sync categorizes its rows, so an empty category list
 * would break the next test that syncs; this method loads the starter categories and rules again
 * right after truncating. It reloads {@code rank_definitions} the same way, so every test sees the
 * nine ranks.
 */
public final class TestDatabase {

    private TestDatabase() {}

    public static void deleteAllRows(JdbcClient jdbcClient) {
        // Table names can't be bind parameters; format('%I') quotes each one as an identifier.
        String tables =
                jdbcClient
                        .sql(
                                """
                                select string_agg(format('%I', tablename), ', ')
                                from pg_tables
                                where schemaname = current_schema()
                                  and tablename <> 'flyway_schema_history'
                                """)
                        .query(String.class)
                        .single();
        jdbcClient.sql("truncate table " + tables + " cascade").update();
        NoTransactions noTransactions = new NoTransactions();
        new StarterData(jdbcClient, noTransactions).load();
        new RankDefinitions(jdbcClient, noTransactions).load();
    }

    /**
     * A transaction manager that opens no transaction, so each statement of the reload commits by
     * itself. This method only has a JdbcClient (no DataSource), and callers run outside any test
     * transaction, so nothing is lost.
     */
    private static final class NoTransactions extends AbstractPlatformTransactionManager {

        NoTransactions() {
            setTransactionSynchronization(SYNCHRONIZATION_NEVER);
        }

        @Override
        protected Object doGetTransaction() {
            return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {}

        @Override
        protected void doCommit(DefaultTransactionStatus status) {}

        @Override
        protected void doRollback(DefaultTransactionStatus status) {}
    }
}
