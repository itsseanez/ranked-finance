package com.rankedfinance.categories;

import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.categories.Categorizer.Assignment;
import com.rankedfinance.categories.Categorizer.TransactionFacts;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Objects;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Service;

/**
 * Runs the {@link Categorizer} over stored transactions and saves what changed. Reads only the
 * normalized tables: the provider comes from the account's connection, and accounts without one
 * (manual and imported) are {@code manual}, which has no provider map, so only rules apply.
 *
 * <p>Callers supply the transaction: the sync's listener runs inside the sync, and the backfill
 * wraps each batch.
 */
@Service
public class CategorizationService {

    static final int BATCH_SIZE = 1_000;

    // Postgres orders uuids by their bytes, unsigned, so the all-zero uuid sorts before every id.
    private static final UUID FIRST = new UUID(0, 0);

    private final JdbcClient jdbcClient;
    // JdbcClient has no batch API; NamedParameterJdbcTemplate.batchUpdate sends many updates in one
    // round trip.
    private final NamedParameterJdbcTemplate batchJdbc;
    private final CategoryRepository categories;
    private final CategoryRuleRepository rules;
    private final MonthlyTotalsRepository monthlyTotals;
    private final TransferService transfers;
    private final TagRepository tags;
    private final ProviderCategoryMap providerMap = ProviderCategoryMap.load();

    public CategorizationService(
            JdbcClient jdbcClient,
            NamedParameterJdbcTemplate batchJdbc,
            CategoryRepository categories,
            CategoryRuleRepository rules,
            MonthlyTotalsRepository monthlyTotals,
            TransferService transfers,
            TagRepository tags) {
        this.jdbcClient = jdbcClient;
        this.batchJdbc = batchJdbc;
        this.categories = categories;
        this.rules = rules;
        this.monthlyTotals = monthlyTotals;
        this.transfers = transfers;
        this.tags = tags;
    }

    /** The rows whose category changed, and their months. */
    record Changed(Set<UUID> ids, Set<YearMonth> months) {
        static Changed none() {
            return new Changed(new HashSet<>(), new HashSet<>());
        }

        void add(Changed other) {
            ids.addAll(other.ids());
            months.addAll(other.months());
        }
    }

    /** One stored row, with what the categorizer needs. */
    private record Row(UUID id, YearMonth month, String storedKey, TransactionFacts facts) {}

    /** The categorizer and the household's rules, loaded once per call. */
    private record Pipeline(Categorizer categorizer, List<CategoryRule> userRules) {}

    /**
     * Categorizes these rows of the household. Rules are the household's, and apply to every
     * account of it, private ones included, so categorization is the same everywhere.
     */
    public void categorize(UUID householdId, Set<UUID> transactionIds) {
        Pipeline pipeline = pipeline(householdId);
        if (pipeline == null) {
            return;
        }
        List<UUID> ids = List.copyOf(transactionIds);
        for (int from = 0; from < ids.size(); from += BATCH_SIZE) {
            apply(
                    householdId,
                    pipeline,
                    ids.subList(from, Math.min(ids.size(), from + BATCH_SIZE)));
        }
    }

    /**
     * Re-runs the pipeline on the household's rows with this merchant key, except those set by
     * hand. Refreshes the transfer suggestions for the rows whose category changed (a category
     * decides whether a row can be a transfer) and recomputes their months' totals, here so every
     * caller gets both, and returns those months. The rule's tags go on every row of the merchant,
     * those categorized by hand included.
     */
    public Set<YearMonth> applyNewRule(UUID householdId, String merchantKey) {
        Pipeline pipeline = pipeline(householdId);
        if (pipeline == null) {
            return Set.of();
        }
        // The key is stored (written by categorize and MerchantKeyBackfill), so this is one
        // indexed read; hand-set rows are excluded.
        List<UUID> matching =
                jdbcClient
                        .sql(
                                """
                                select id from transactions
                                where household_id = :householdId and merchant_key = :merchantKey
                                  and category_source is distinct from 'user'
                                """)
                        .param("householdId", householdId)
                        .param("merchantKey", merchantKey)
                        .query(UUID.class)
                        .list();
        Changed changed = Changed.none();
        for (int from = 0; from < matching.size(); from += BATCH_SIZE) {
            changed.add(
                    apply(
                            householdId,
                            pipeline,
                            matching.subList(from, Math.min(matching.size(), from + BATCH_SIZE))));
        }
        tags.applyTagRulesForMerchant(householdId, merchantKey);
        // Totals last, from the rows as changed above.
        transfers.suggest(householdId, changed.ids());
        monthlyTotals.recompute(householdId, changed.months());
        return changed.months();
    }

    /** Re-runs the pipeline on every row the household has, in batches, then the totals. */
    public void recategorizeAll(UUID householdId) {
        Pipeline pipeline = pipeline(householdId);
        if (pipeline == null) {
            return;
        }
        Set<YearMonth> months = new HashSet<>();
        UUID after = FIRST;
        while (true) {
            List<UUID> batch = nextIds(householdId, after, false);
            if (batch.isEmpty()) {
                break;
            }
            months.addAll(apply(householdId, pipeline, batch).months());
            after = batch.getLast();
        }
        monthlyTotals.recompute(householdId, months);
    }

    /**
     * Categorizes the household's rows that have no category yet, in batches, and returns those
     * rows and their months. Used by {@link CategoryBackfill}.
     */
    Changed categorizeUncategorized(UUID householdId) {
        Changed changed = Changed.none();
        Pipeline pipeline = pipeline(householdId);
        if (pipeline == null) {
            return changed;
        }
        UUID after = FIRST;
        while (true) {
            List<UUID> batch = nextIds(householdId, after, true);
            if (batch.isEmpty()) {
                return changed;
            }
            changed.add(apply(householdId, pipeline, batch));
            after = batch.getLast();
        }
    }

    // A keyset page: the ids after the last one seen, in the database's own uuid order.
    private List<UUID> nextIds(UUID householdId, UUID after, boolean uncategorizedOnly) {
        return jdbcClient
                .sql(
                        """
                        select id from transactions
                        where household_id = :householdId and id > :after
                          and (not :uncategorizedOnly or category_id is null)
                        order by id
                        limit :limit
                        """)
                .param("householdId", householdId)
                .param("after", after)
                .param("uncategorizedOnly", uncategorizedOnly)
                .param("limit", BATCH_SIZE)
                .query(UUID.class)
                .list();
    }

    /** Null when the category list isn't loaded yet; the backfill picks those rows up later. */
    private Pipeline pipeline(UUID householdId) {
        List<Category> all = categories.findAll();
        if (all.isEmpty()) {
            return null;
        }
        return new Pipeline(
                new Categorizer(all, rules.starterRules(), providerMap),
                rules.householdRules(householdId));
    }

    /**
     * Categorizes these rows, saves the changed ones, and returns them with their months. Then the
     * household's rules add their tags, which match on the merchant key saved here.
     */
    private Changed apply(UUID householdId, Pipeline pipeline, Collection<UUID> ids) {
        Changed changed = Changed.none();
        if (ids.isEmpty()) {
            return changed;
        }
        List<UUID> changedIds = new ArrayList<>();
        List<UUID> newCategories = new ArrayList<>();
        List<String> newSources = new ArrayList<>();
        List<String> newKeys = new ArrayList<>();
        List<SqlParameterSource> keyOnly = new ArrayList<>();
        for (Row row : load(householdId, ids)) {
            Assignment a = pipeline.categorizer().categorize(row.facts(), pipeline.userRules());
            // Every row given gets its key, hand-set ones included.
            String key = MerchantKey.of(row.facts().merchant(), row.facts().description());
            if (Objects.equals(a.categoryId(), row.facts().currentCategoryId())
                    && a.source() == row.facts().currentSource()) {
                if (!key.equals(row.storedKey())) {
                    keyOnly.add(
                            new MapSqlParameterSource()
                                    .addValue("householdId", householdId)
                                    .addValue("id", row.id())
                                    .addValue("key", key));
                }
                continue;
            }
            changed.ids().add(row.id());
            changed.months().add(row.month());
            changedIds.add(row.id());
            newCategories.add(a.categoryId());
            newSources.add(a.source().dbValue());
            newKeys.add(key);
        }
        if (!keyOnly.isEmpty()) {
            batchJdbc.batchUpdate(
                    "update transactions set merchant_key = :key"
                            + " where household_id = :householdId and id = :id",
                    keyOnly.toArray(SqlParameterSource[]::new));
        }
        if (!changedIds.isEmpty()) {
            // One statement for the whole batch rather than a JDBC batch of one update per row:
            // the new values go in as parallel arrays, which unnest turns back into rows to join
            // on (like zipping arrays in JavaScript).
            jdbcClient
                    .sql(
                            """
                            update transactions t
                            set category_id = v.category_id, category_source = v.source,
                                merchant_key = v.merchant_key
                            from unnest(:ids, :categoryIds, :sources, :keys)
                                as v(id, category_id, source, merchant_key)
                            where t.household_id = :householdId and t.id = v.id
                            """)
                    .param("householdId", householdId)
                    .param("ids", new SqlArrayValue("uuid", changedIds.toArray()))
                    .param("categoryIds", new SqlArrayValue("uuid", newCategories.toArray()))
                    .param("sources", new SqlArrayValue("text", newSources.toArray()))
                    .param("keys", new SqlArrayValue("text", newKeys.toArray()))
                    .update();
        }
        tags.applyTagRules(householdId, ids);
        return changed;
    }

    private List<Row> load(UUID householdId, Collection<UUID> ids) {
        return jdbcClient
                .sql(
                        """
                        select t.id, t.date, t.merchant, t.description, t.amount,
                               t.provider_category, t.category_id, t.category_source, t.merchant_key,
                               a.kind, coalesce(c.provider, 'manual') as provider
                        from transactions t
                        join accounts a on a.id = t.account_id and a.household_id = t.household_id
                        left join connections c on c.id = a.connection_id
                            and c.household_id = t.household_id
                        where t.household_id = :householdId and t.id = any(:ids)
                        """)
                .param("householdId", householdId)
                .param("ids", new SqlArrayValue("uuid", ids.toArray()))
                .query(
                        (rs, rowNum) -> {
                            String source = rs.getString("category_source");
                            return new Row(
                                    rs.getObject("id", UUID.class),
                                    YearMonth.from(rs.getDate("date").toLocalDate()),
                                    rs.getString("merchant_key"),
                                    new TransactionFacts(
                                            rs.getString("merchant"),
                                            rs.getString("description"),
                                            rs.getBigDecimal("amount"),
                                            rs.getString("provider"),
                                            rs.getString("provider_category"),
                                            AccountKind.valueOf(
                                                    rs.getString("kind").toUpperCase(Locale.ROOT)),
                                            source == null ? null : CategorySource.fromDb(source),
                                            rs.getObject("category_id", UUID.class)));
                        })
                .list();
    }
}
