package com.rankedfinance.households;

import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Deletes a household with everything it owns. Household foreign keys have no {@code on delete
 * cascade} (on purpose: nothing disappears by accident), so the rows go table by table, children
 * before the rows they point at, then the household itself.
 */
@Repository
class HouseholdDataRepository {

    /**
     * Every household-owned table, in an order where no row is deleted while another still points
     * at it: plan loan routes, goals and income sources before accounts, transfer suggestions
     * before transactions, what a tag is on before the tag, tags before transactions and category
     * rules, transactions and snapshots before accounts, accounts, tombstones and sync jobs before
     * connections. Starter category rules (no household) aren't touched.
     */
    private static final List<String> TABLES =
            List.of(
                    "invitations",
                    "saved_reports",
                    "rank_days",
                    "rank_state",
                    "rank_history",
                    "plan_loan_routes",
                    "plan_goals",
                    "plan_settings",
                    "income_sources",
                    "income_source_dismissals",
                    "monthly_totals",
                    "transfer_suggestions",
                    "balance_snapshots",
                    "transaction_tag_removals",
                    "transaction_tags",
                    "category_rule_tags",
                    "tags",
                    "transactions",
                    "deleted_provider_accounts",
                    "accounts",
                    "sync_jobs",
                    "connections",
                    "category_rules",
                    "merchant_logos",
                    "household_members");

    private final JdbcClient jdbcClient;

    HouseholdDataRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * The accounts in the household that sync through a connection, with that connection: after the
     * household's own banks are removed, these are the accounts moved in from a bank linked in
     * another household.
     */
    List<LinkedRow> linkedAccounts(UUID householdId) {
        return jdbcClient
                .sql(
                        """
                        select id, connection_id, provider_account_id from accounts
                        where household_id = :householdId and connection_id is not null
                        order by connection_id, id
                        """)
                .param("householdId", householdId)
                .query(
                        (rs, i) ->
                                new LinkedRow(
                                        rs.getObject("id", UUID.class),
                                        rs.getObject("connection_id", UUID.class),
                                        rs.getString("provider_account_id")))
                .list();
    }

    record LinkedRow(UUID accountId, UUID connectionId, String providerAccountId) {}

    /**
     * Deletes every row the household owns, then the household. Anyone whose last-used household it
     * was has none afterwards (CurrentHouseholdFilter moves them on at their next request). Runs in
     * the household (row-level security shows only its rows), inside the caller's transaction.
     */
    void deleteAll(UUID householdId) {
        for (String table : TABLES) {
            // A table name can't be a bind parameter; these come from the fixed list above.
            jdbcClient
                    .sql("delete from " + table + " where household_id = :householdId")
                    .param("householdId", householdId)
                    .update();
        }
        jdbcClient
                .sql(
                        """
                        update users set current_household_id = null
                        where current_household_id = :householdId
                        """)
                .param("householdId", householdId)
                .update();
        jdbcClient
                .sql("delete from households where id = :householdId")
                .param("householdId", householdId)
                .update();
    }
}
