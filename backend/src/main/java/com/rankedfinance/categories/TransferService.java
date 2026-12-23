package com.rankedfinance.categories;

import com.rankedfinance.categories.TransferMatcher.Candidate;
import com.rankedfinance.common.HouseholdWriteLock;
import com.rankedfinance.common.Visibility;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import java.sql.Date;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collection;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.jdbc.support.SqlArrayValue;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Suggests transfers between the household's own accounts and applies a person's decision. Matching
 * runs over every account of the household, private ones included, so money moved between a shared
 * and a private account is a transfer, never spending or income. A suggestion is answered only by
 * someone who sees both halves, so one touching a private account by its owner. Nothing is paired
 * until someone confirms it, or pairs two rows by hand.
 */
@Service
public class TransferService {

    private final JdbcClient jdbcClient;
    private final TransferSuggestionRepository suggestions;
    private final CategoryRepository categories;
    private final MonthlyTotalsRepository monthlyTotals;
    private final HouseholdWriteLock writeLock;

    public TransferService(
            JdbcClient jdbcClient,
            TransferSuggestionRepository suggestions,
            CategoryRepository categories,
            MonthlyTotalsRepository monthlyTotals,
            HouseholdWriteLock writeLock) {
        this.jdbcClient = jdbcClient;
        this.suggestions = suggestions;
        this.categories = categories;
        this.monthlyTotals = monthlyTotals;
        this.writeLock = writeLock;
    }

    /** A stored row with its category, as the matcher and confirm need it. */
    /** {@code split}: a split's parent (it has lines) or one of its lines. */
    private record Row(Candidate candidate, boolean paired, boolean pending, boolean split) {}

    /** Looks for matches for the changed rows among the unpaired settled rows near them. */
    public void suggest(UUID householdId, Set<UUID> changedIds) {
        if (changedIds.isEmpty()) {
            return;
        }
        // What was proposed before may no longer be true (an amount or date moved), so redo the
        // open ones for these rows; dismissed ones stay.
        suggestions.deleteOpenInvolving(householdId, changedIds);
        List<Candidate> changed =
                load(
                        "t.id = any(:ids) and t.pending = false and t.transfer_pair_id is null",
                        householdId,
                        changedIds);
        // Only a row that can be a transfer starts a pair (the matcher skips the rest), so the
        // window is around those rows alone: a rule that turns years of a merchant's rows into
        // spending reads no neighbors at all.
        List<Candidate> eligible = changed.stream().filter(TransferMatcher::eligible).toList();
        if (eligible.isEmpty()) {
            return;
        }
        LocalDate from =
                eligible.stream().map(Candidate::date).min(LocalDate::compareTo).orElseThrow();
        LocalDate to =
                eligible.stream().map(Candidate::date).max(LocalDate::compareTo).orElseThrow();
        // Ranges on the raw date column so Postgres can use the (household_id, date) index. Every
        // account of the household, whoever owns it and whether or not it is private.
        List<Candidate> nearby =
                jdbcClient
                        .sql(
                                SELECT
                                        + """
                                        where t.household_id = :householdId
                                          and t.date >= :from and t.date <= :to
                                          and t.pending = false and t.transfer_pair_id is null
                                        """)
                        .param("householdId", householdId)
                        .param("from", Date.valueOf(from.minusDays(TransferMatcher.MAX_DAYS_APART)))
                        .param("to", Date.valueOf(to.plusDays(TransferMatcher.MAX_DAYS_APART)))
                        .query(TransferService::candidate)
                        .list();
        suggestions.saveOpen(householdId, TransferMatcher.match(eligible, nearby));
    }

    /**
     * {@link #suggest} binds the ids as one array, so any number fits; a large set (a backfill, the
     * demo seed) still goes in chunks, in date order, so each call's nearby window, held in memory,
     * stays a few months rather than years. A pair split across two chunks is found again by the
     * second chunk.
     */
    static final int SUGGEST_CHUNK = 5_000;

    /** {@link #suggest} for a large set of ids: in date-ordered chunks of 5,000. */
    public void suggestInChunks(UUID householdId, Collection<UUID> changedIds) {
        suggestInChunks(householdId, changedIds, SUGGEST_CHUNK);
    }

    void suggestInChunks(UUID householdId, Collection<UUID> changedIds, int chunkSize) {
        if (changedIds.isEmpty()) {
            return;
        }
        // Rows deleted meanwhile drop out here; they have no suggestions left to redo.
        List<UUID> ordered =
                jdbcClient
                        .sql(
                                """
                                select id from transactions
                                where household_id = :householdId and id = any(:ids)
                                order by date, id
                                """)
                        .param("householdId", householdId)
                        .param("ids", new SqlArrayValue("uuid", changedIds.toArray()))
                        .query(UUID.class)
                        .list();
        for (int from = 0; from < ordered.size(); from += chunkSize) {
            suggest(
                    householdId,
                    new HashSet<>(
                            ordered.subList(from, Math.min(ordered.size(), from + chunkSize))));
        }
    }

    /**
     * Pairs the two rows and takes them out of spending (a loan payment stays spending; only its
     * receiving side becomes a transfer). One transaction: either everything below happens or
     * nothing does. Joins the caller's transaction when there is one. A suggestion the viewer can't
     * see both halves of is a 404, as if it didn't exist.
     */
    @Transactional
    public void confirm(UUID householdId, UUID viewerId, UUID suggestionId) {
        // First, so a sync writing the same household's rows runs before or after, never
        // interleaved.
        writeLock.lock(householdId);
        TransferSuggestion suggestion =
                suggestions.findOpen(householdId, viewerId, suggestionId).orElse(null);
        if (suggestion == null) {
            throw suggestions.exists(householdId, viewerId, suggestionId)
                    ? new ApiException(ErrorCode.CONFLICT, "This suggestion was already handled.")
                    : notFound();
        }
        UUID out = suggestion.outTransactionId();
        UUID in = suggestion.inTransactionId();
        List<Row> rows = lockRows(householdId, viewerId, out, in);
        Row outRow = rowOf(rows, out);
        Row inRow = rowOf(rows, in);
        if (outRow == null || inRow == null) {
            throw notFound();
        }
        requireUnpaired(outRow, inRow);

        // A sync may have moved a date or amount, or made a row pending, since this was suggested.
        if (outRow.pending()
                || inRow.pending()
                || !TransferMatcher.isPair(outRow.candidate(), inRow.candidate())) {
            throw new ApiException(
                    ErrorCode.CONFLICT, "These transactions no longer match as a transfer.");
        }

        // The state column only knows open and dismissed, so the confirmed suggestion is retired as
        // dismissed: it stays on file (a second confirm is a conflict, not a 404) and is never
        // proposed again.
        suggestions.dismiss(householdId, suggestionId);
        pair(householdId, outRow, inRow);
    }

    /**
     * Pairs two rows the viewer picked as one transfer, however far apart their dates or whatever
     * their categories. Both must be rows the viewer sees, so a private side must be their own
     * (otherwise 404, as if it didn't exist); both settled and unpaired (409); neither a split nor
     * a split's line (400); and the outflow and inflow of one amount on two accounts (400).
     */
    @Transactional
    public void pairByHand(UUID householdId, UUID viewerId, UUID outId, UUID inId) {
        writeLock.lock(householdId);
        if (outId.equals(inId)) {
            throw ApiException.invalidField("inTransactionId", "Pick two different transactions.");
        }
        List<Row> rows = lockRows(householdId, viewerId, outId, inId);
        Row outRow = rowOf(rows, outId);
        Row inRow = rowOf(rows, inId);
        if (outRow == null || inRow == null) {
            throw new ApiException(ErrorCode.NOT_FOUND, "That transaction doesn't exist.");
        }
        requireUnpaired(outRow, inRow);
        if (outRow.pending() || inRow.pending()) {
            throw new ApiException(
                    ErrorCode.CONFLICT, "A pending transaction can't be part of a transfer.");
        }
        if (outRow.split() || inRow.split()) {
            throw ApiException.invalidField(
                    outRow.split() ? "outTransactionId" : "inTransactionId",
                    "A split transaction can't be part of a transfer.");
        }
        Candidate o = outRow.candidate();
        Candidate i = inRow.candidate();
        if (o.amount().signum() >= 0) {
            throw ApiException.invalidField(
                    "outTransactionId", "Pick the transaction where the money went out.");
        }
        if (o.amount().compareTo(i.amount().negate()) != 0) {
            throw ApiException.invalidField(
                    "inTransactionId", "The money in must match the money out exactly.");
        }
        if (o.accountId().equals(i.accountId())) {
            throw ApiException.invalidField(
                    "inTransactionId", "A transfer moves money between two accounts.");
        }
        pair(householdId, outRow, inRow);
    }

    @Transactional
    public void dismiss(UUID householdId, UUID viewerId, UUID suggestionId) {
        writeLock.lock(householdId);
        if (!suggestions.exists(householdId, viewerId, suggestionId)) {
            throw notFound();
        }
        suggestions.dismiss(householdId, suggestionId);
    }

    /** Locks both rows the viewer sees (in a fixed order, so two pairings can't deadlock). */
    private List<Row> lockRows(UUID householdId, UUID viewerId, UUID out, UUID in) {
        List<UUID> locked = List.of(out, in).stream().sorted().toList();
        return jdbcClient
                .sql(
                        SELECT_LOCKED
                                + " join accounts a on a.id = t.account_id"
                                + " where t.household_id = :householdId and t.id in (:ids) and "
                                + Visibility.VISIBLE_TO_VIEWER
                                + " order by t.id for update of t")
                .param("householdId", householdId)
                .param("viewerId", viewerId)
                .param("ids", locked)
                .query(
                        (rs, n) ->
                                new Row(
                                        candidate(rs, n),
                                        rs.getBoolean("paired"),
                                        rs.getBoolean("pending"),
                                        rs.getBoolean("split")))
                .list();
    }

    private static Row rowOf(List<Row> rows, UUID id) {
        return rows.stream().filter(r -> r.candidate().id().equals(id)).findFirst().orElse(null);
    }

    private static void requireUnpaired(Row out, Row in) {
        if (out.paired() || in.paired()) {
            throw new ApiException(
                    ErrorCode.CONFLICT, "One of these transactions is already part of a transfer.");
        }
    }

    /** Pairs two locked, checked rows, sets their categories, and redoes what depends on them. */
    private void pair(UUID householdId, Row outRow, Row inRow) {
        UUID out = outRow.candidate().id();
        UUID in = inRow.candidate().id();
        setPair(householdId, out, in);
        setPair(householdId, in, out);
        // Both rows end with source user, even one whose category stays (a loan bill, or one
        // already a transfer), so a later rule or provider update can't move a confirmed transfer
        // back into spending.
        if (TransferMatcher.LOAN_PAYMENT_KEYS.contains(outRow.candidate().categoryKey())) {
            setUserCategory(householdId, out, outRow.candidate().categoryKey());
            setUserCategory(householdId, in, "transfer.payment_received");
        } else {
            for (Row row : List.of(outRow, inRow)) {
                setUserCategory(
                        householdId,
                        row.candidate().id(),
                        row.candidate().kind() == CategoryKind.TRANSFER
                                ? row.candidate().categoryKey()
                                : "transfer.between_accounts");
            }
        }
        // The other open suggestions for either row can no longer be true.
        suggestions.deleteOpenInvolving(householdId, out);
        suggestions.deleteOpenInvolving(householdId, in);
        Set<YearMonth> months = new HashSet<>();
        months.add(YearMonth.from(outRow.candidate().date()));
        months.add(YearMonth.from(inRow.candidate().date()));
        monthlyTotals.recompute(householdId, months);
    }

    private void setPair(UUID householdId, UUID id, UUID partner) {
        jdbcClient
                .sql(
                        "update transactions set transfer_pair_id = :partner"
                                + " where id = :id and household_id = :householdId")
                .param("partner", partner)
                .param("id", id)
                .param("householdId", householdId)
                .update();
    }

    private void setUserCategory(UUID householdId, UUID id, String categoryKey) {
        jdbcClient
                .sql(
                        """
                        update transactions set category_id = :categoryId, category_source = :source
                        where id = :id and household_id = :householdId
                        """)
                .param("categoryId", categories.findByKey(categoryKey).orElseThrow().id())
                .param("source", CategorySource.USER.dbValue())
                .param("id", id)
                .param("householdId", householdId)
                .update();
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.NOT_FOUND, "That transfer suggestion doesn't exist.");
    }

    private static final String SELECT =
            """
            select t.id, t.account_id, t.date, t.amount, c.kind, c.key
            from transactions t
            join categories c on c.id = coalesce(t.category_id,
                (select id from categories where key = 'uncategorized'))
            """;

    private static final String SELECT_PAIRED =
            """
            select t.id, t.account_id, t.date, t.amount, c.kind, c.key,
                   t.transfer_pair_id is not null as paired, t.pending
            from transactions t
            join categories c on c.id = coalesce(t.category_id,
                (select id from categories where key = 'uncategorized'))
            """;

    // As SELECT_PAIRED, plus whether the row is a split's parent (it has lines) or one of its
    // lines.
    private static final String SELECT_LOCKED =
            """
            select t.id, t.account_id, t.date, t.amount, c.kind, c.key,
                   t.transfer_pair_id is not null as paired, t.pending,
                   (t.parent_transaction_id is not null
                    or exists (select 1 from transactions l where l.parent_transaction_id = t.id))
                     as split
            from transactions t
            join categories c on c.id = coalesce(t.category_id,
                (select id from categories where key = 'uncategorized'))
            """;

    private List<Candidate> load(String where, UUID householdId, Set<UUID> ids) {
        List<Candidate> result = new ArrayList<>();
        result.addAll(
                jdbcClient
                        .sql(SELECT + " where t.household_id = :householdId and " + where)
                        .param("householdId", householdId)
                        // One array parameter, however many rows a sync changed.
                        .param("ids", new SqlArrayValue("uuid", ids.toArray()))
                        .query(TransferService::candidate)
                        .list());
        return result;
    }

    private static Candidate candidate(java.sql.ResultSet rs, int rowNum)
            throws java.sql.SQLException {
        return new Candidate(
                rs.getObject("id", UUID.class),
                rs.getObject("account_id", UUID.class),
                rs.getObject("date", LocalDate.class),
                rs.getBigDecimal("amount"),
                CategoryKind.fromDb(rs.getString("kind")),
                rs.getString("key"));
    }
}
