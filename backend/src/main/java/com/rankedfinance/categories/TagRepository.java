package com.rankedfinance.categories;

import com.rankedfinance.common.Visibility;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Repository;

/**
 * The household's tags, the transactions they are on, and the tags its merchant rules add. Tags are
 * labels only: nothing here writes a category or a total. Tags are household-wide and sit on
 * private accounts' transactions too, so anything that reports on transactions to a person takes
 * the viewer; the rest trusts its caller ({@link TagService}) to have checked the ids.
 */
@Repository
public class TagRepository {

    private static final String HAS_TAG =
            "exists (select 1 from transaction_tags tt where tt.transaction_id = t.id"
                    + " and tt.household_id = :householdId and tt.tag_id in (:tagIds))";

    private static final String UNTAGGED =
            "not exists (select 1 from transaction_tags tt where tt.transaction_id = t.id"
                    + " and tt.household_id = :householdId)";

    /** Counts what the viewer sees; a split parent isn't listed anywhere, so it doesn't count. */
    private static final String VIEW =
            """
            select tg.id, tg.name, tg.color, coalesce(n.n, 0)::int as transaction_count
            from tags tg
            left join (
                select tt.tag_id, count(*) as n
                from transaction_tags tt
                join transactions t on t.id = tt.transaction_id
                join accounts a on a.id = t.account_id and a.household_id = t.household_id
                where tt.household_id = :householdId and t.household_id = :householdId
                  and %s
                  and not exists (select 1 from transactions c where c.parent_transaction_id = t.id)
                group by tt.tag_id
            ) n on n.tag_id = tg.id
            where tg.household_id = :householdId
            """
                    .formatted(Visibility.VISIBLE_TO_VIEWER);

    /**
     * Adds the tags of the household's merchant rules to the matching transactions ({@code t}).
     * Only ever adds: a tag already there keeps its source, and one removed by hand stays off.
     */
    private static final String APPLY_RULES =
            """
            insert into transaction_tags (transaction_id, tag_id, household_id, source)
            select t.id, crt.tag_id, t.household_id, 'rule'
            from transactions t
            join category_rules r on r.household_id = t.household_id and r.match = 'exact'
              and upper(r.pattern) = upper(t.merchant_key)
            join category_rule_tags crt on crt.rule_id = r.id and crt.household_id = r.household_id
            where t.household_id = :householdId and %s
              and not exists (
                select 1 from transaction_tag_removals x
                where x.transaction_id = t.id and x.tag_id = crt.tag_id)
            on conflict (transaction_id, tag_id) do nothing
            """;

    private final JdbcClient jdbcClient;

    public TagRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /**
     * The condition a tag filter adds to a query over {@code transactions t}, starting with {@code
     * and}, or nothing. It needs {@code :householdId}, and {@code :tagIds} when {@code byTag}. Rows
     * with any of the tags, rows with no tag, or either.
     */
    public static String tagCondition(boolean byTag, boolean untagged) {
        if (byTag && untagged) {
            return " and (" + HAS_TAG + " or " + UNTAGGED + ")";
        }
        return byTag ? " and " + HAS_TAG : untagged ? " and " + UNTAGGED : "";
    }

    /** Every tag of the household, by name. */
    public List<TagView> list(UUID householdId, UUID viewerId) {
        return jdbcClient
                .sql(VIEW + " order by lower(tg.name), tg.name")
                .param("householdId", householdId)
                .param("viewerId", viewerId)
                .query(TagRepository::view)
                .list();
    }

    public Optional<TagView> find(UUID householdId, UUID viewerId, UUID id) {
        return jdbcClient
                .sql(VIEW + " and tg.id = :id")
                .param("householdId", householdId)
                .param("viewerId", viewerId)
                .param("id", id)
                .query(TagRepository::view)
                .optional();
    }

    /** The tags among these ids that the household has, by name; the others are missing. */
    public List<TagChip> findByIds(UUID householdId, Collection<UUID> ids) {
        if (ids.isEmpty()) {
            return List.of();
        }
        return jdbcClient
                .sql(
                        """
                        select tg.id, tg.name, tg.color from tags tg
                        where tg.household_id = :householdId and tg.id = any(:ids)
                        order by lower(tg.name), tg.name
                        """)
                .param("householdId", householdId)
                .param("ids", uuids(ids))
                .query(TagRepository::chip)
                .list();
    }

    public Set<UUID> findAllIds(UUID householdId) {
        return new HashSet<>(
                jdbcClient
                        .sql("select id from tags where household_id = :householdId")
                        .param("householdId", householdId)
                        .query(UUID.class)
                        .list());
    }

    /** The colors in use, one entry per tag. */
    List<String> colors(UUID householdId) {
        return jdbcClient
                .sql("select color from tags where household_id = :householdId")
                .param("householdId", householdId)
                .query(String.class)
                .list();
    }

    /** A name the household already has, in any case, is a 409. */
    public UUID create(UUID householdId, String name, String color) {
        UUID id = UUID.randomUUID();
        try {
            jdbcClient
                    .sql(
                            """
                            insert into tags (id, household_id, name, color)
                            values (:id, :householdId, :name, :color)
                            """)
                    .param("id", id)
                    .param("householdId", householdId)
                    .param("name", name)
                    .param("color", color)
                    .update();
        } catch (DuplicateKeyException e) {
            throw nameTaken(name);
        }
        return id;
    }

    /**
     * Renames and recolors; false when the household has no such tag. Another tag's name, in any
     * case, is a 409 (the tag's own name in another case is fine: it's the same row).
     */
    public boolean update(UUID householdId, UUID id, String name, String color) {
        try {
            return jdbcClient
                            .sql(
                                    """
                                    update tags set name = :name, color = :color
                                    where household_id = :householdId and id = :id
                                    """)
                            .param("householdId", householdId)
                            .param("id", id)
                            .param("name", name)
                            .param("color", color)
                            .update()
                    > 0;
        } catch (DuplicateKeyException e) {
            throw nameTaken(name);
        }
    }

    private static ApiException nameTaken(String name) {
        return new ApiException(
                ErrorCode.CONFLICT, "This household already has a tag called '" + name + "'.");
    }

    /**
     * Takes the tag off every transaction and rule too. False when the household has no such tag.
     */
    public boolean delete(UUID householdId, UUID id) {
        return jdbcClient
                        .sql("delete from tags where household_id = :householdId and id = :id")
                        .param("householdId", householdId)
                        .param("id", id)
                        .update()
                > 0;
    }

    /**
     * Makes every {@code sourceId} a {@code targetId} and deletes the source: on transactions, in
     * rules, and in what was removed by hand. A transaction that has either tag ends up with the
     * target, so a removal is kept only where neither was on. Call inside a transaction.
     */
    public void merge(UUID householdId, UUID sourceId, UUID targetId) {
        run(
                """
                insert into transaction_tags (transaction_id, tag_id, household_id, source, created_at)
                select transaction_id, :target, household_id, source, created_at
                from transaction_tags
                where household_id = :householdId and tag_id = :source
                on conflict (transaction_id, tag_id) do update set source =
                  case when transaction_tags.source = 'user' or excluded.source = 'user'
                       then 'user' else 'rule' end
                """,
                householdId,
                sourceId,
                targetId);
        run(
                """
                delete from transaction_tag_removals x
                using transaction_tags tt
                where x.household_id = :householdId and x.tag_id = :target
                  and tt.household_id = :householdId and tt.tag_id = :source
                  and tt.transaction_id = x.transaction_id
                """,
                householdId,
                sourceId,
                targetId);
        run(
                """
                insert into transaction_tag_removals (transaction_id, tag_id, household_id, removed_at)
                select x.transaction_id, :target, x.household_id, x.removed_at
                from transaction_tag_removals x
                where x.household_id = :householdId and x.tag_id = :source
                  and not exists (
                    select 1 from transaction_tags tt
                    where tt.transaction_id = x.transaction_id and tt.tag_id = :target)
                on conflict (transaction_id, tag_id) do nothing
                """,
                householdId,
                sourceId,
                targetId);
        run(
                """
                insert into category_rule_tags (rule_id, tag_id, household_id)
                select rule_id, :target, household_id from category_rule_tags
                where household_id = :householdId and tag_id = :source
                on conflict (rule_id, tag_id) do nothing
                """,
                householdId,
                sourceId,
                targetId);
        delete(householdId, sourceId);
    }

    private void run(String sql, UUID householdId, UUID sourceId, UUID targetId) {
        jdbcClient
                .sql(sql)
                .param("householdId", householdId)
                .param("source", sourceId)
                .param("target", targetId)
                .update();
    }

    /** Each transaction's tags by name, in one read; a transaction with none has no entry. */
    public Map<UUID, List<TagChip>> tagsByTransactions(
            UUID householdId, Collection<UUID> transactionIds) {
        Map<UUID, List<TagChip>> out = new HashMap<>();
        if (transactionIds.isEmpty()) {
            return out;
        }
        jdbcClient
                .sql(
                        """
                        select tt.transaction_id, tg.id, tg.name, tg.color
                        from transaction_tags tt
                        join tags tg on tg.id = tt.tag_id
                        where tt.household_id = :householdId and tt.transaction_id = any(:ids)
                        order by lower(tg.name), tg.name
                        """)
                .param("householdId", householdId)
                .param("ids", uuids(transactionIds))
                .query(
                        (rs, i) ->
                                out.computeIfAbsent(
                                                rs.getObject("transaction_id", UUID.class),
                                                k -> new ArrayList<>())
                                        .add(chip(rs, i)))
                .list();
        return out;
    }

    /** The same rows with their tags. The caller has checked that the viewer may see the rows. */
    public List<TransactionRow> attach(UUID householdId, List<TransactionRow> rows) {
        Map<UUID, List<TagChip>> byId =
                tagsByTransactions(householdId, rows.stream().map(TransactionRow::id).toList());
        return rows.stream()
                .map(r -> byId.containsKey(r.id()) ? r.withTags(byId.get(r.id())) : r)
                .toList();
    }

    /**
     * Makes these the transaction's tags. A tag added is the person's own; one taken off is
     * remembered, so no rule adds it back; one that stays is left as it was.
     */
    public void setTransactionTags(UUID householdId, UUID transactionId, Set<UUID> desiredTagIds) {
        Set<UUID> current =
                new HashSet<>(
                        jdbcClient
                                .sql(
                                        """
                                        select tag_id from transaction_tags
                                        where household_id = :householdId
                                          and transaction_id = :transactionId
                                        """)
                                .param("householdId", householdId)
                                .param("transactionId", transactionId)
                                .query(UUID.class)
                                .list());
        Set<UUID> added = new HashSet<>(desiredTagIds);
        added.removeAll(current);
        current.removeAll(desiredTagIds);
        bulkUpdateTags(householdId, List.of(transactionId), added, current);
    }

    /**
     * Adds and removes tags on many transactions at once, as a person's own choice. A removal is
     * remembered only where the tag was on. Call inside a transaction.
     */
    public void bulkUpdateTags(
            UUID householdId,
            Collection<UUID> transactionIds,
            Set<UUID> addTagIds,
            Set<UUID> removeTagIds) {
        if (!addTagIds.isEmpty()) {
            bulk(
                    """
                    insert into transaction_tags (transaction_id, tag_id, household_id, source)
                    select t.id, tg.id, :householdId, 'user'
                    from unnest(:ids) as t(id) cross join unnest(:tagIds) as tg(id)
                    on conflict (transaction_id, tag_id) do update set source = 'user'
                    """,
                    householdId,
                    transactionIds,
                    addTagIds);
            bulk(
                    """
                    delete from transaction_tag_removals
                    where household_id = :householdId and transaction_id = any(:ids)
                      and tag_id = any(:tagIds)
                    """,
                    householdId,
                    transactionIds,
                    addTagIds);
        }
        if (!removeTagIds.isEmpty()) {
            bulk(
                    """
                    with gone as (
                      delete from transaction_tags
                      where household_id = :householdId and transaction_id = any(:ids)
                        and tag_id = any(:tagIds)
                      returning transaction_id, tag_id, household_id)
                    insert into transaction_tag_removals (transaction_id, tag_id, household_id)
                    select transaction_id, tag_id, household_id from gone
                    on conflict (transaction_id, tag_id) do nothing
                    """,
                    householdId,
                    transactionIds,
                    removeTagIds);
        }
    }

    private void bulk(
            String sql, UUID householdId, Collection<UUID> transactionIds, Set<UUID> tagIds) {
        jdbcClient
                .sql(sql)
                .param("householdId", householdId)
                .param("ids", uuids(transactionIds))
                .param("tagIds", uuids(tagIds))
                .update();
    }

    /** Adds tags to a merchant rule; the ones it already adds stay. */
    public void addRuleTags(UUID householdId, UUID ruleId, Collection<UUID> tagIds) {
        jdbcClient
                .sql(
                        """
                        insert into category_rule_tags (rule_id, tag_id, household_id)
                        select :ruleId, tg.id, :householdId from unnest(:tagIds) as tg(id)
                        on conflict (rule_id, tag_id) do nothing
                        """)
                .param("ruleId", ruleId)
                .param("householdId", householdId)
                .param("tagIds", uuids(tagIds))
                .update();
    }

    /** Adds the tags of the household's rules to those of these transactions they match. */
    public void applyTagRules(UUID householdId, Collection<UUID> transactionIds) {
        if (transactionIds.isEmpty()) {
            return;
        }
        jdbcClient
                .sql(APPLY_RULES.formatted("t.id = any(:ids)"))
                .param("householdId", householdId)
                .param("ids", uuids(transactionIds))
                .update();
    }

    /**
     * The same for every transaction of one merchant, private accounts' too: a rule is the
     * household's, and only the owner sees those transactions.
     */
    public void applyTagRulesForMerchant(UUID householdId, String merchantKey) {
        jdbcClient
                .sql(APPLY_RULES.formatted("t.merchant_key = :merchantKey"))
                .param("householdId", householdId)
                .param("merchantKey", merchantKey)
                .update();
    }

    /** One array parameter, however many ids (see TransactionRepository.deleteByProviderIds). */
    private static SqlArrayValue uuids(Collection<UUID> ids) {
        return new SqlArrayValue("uuid", ids.toArray());
    }

    private static TagView view(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new TagView(
                rs.getObject("id", UUID.class),
                rs.getString("name"),
                rs.getString("color"),
                rs.getInt("transaction_count"));
    }

    private static TagChip chip(java.sql.ResultSet rs, int i) throws java.sql.SQLException {
        return new TagChip(
                rs.getObject("id", UUID.class), rs.getString("name"), rs.getString("color"));
    }
}
