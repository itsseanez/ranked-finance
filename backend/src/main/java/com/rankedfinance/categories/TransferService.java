package com.rankedfinance.categories;

import com.rankedfinance.categories.TransferMatcher.Candidate;
import com.rankedfinance.common.HouseholdWriteLock;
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
 * Suggests transfers between the user's own accounts and applies the owner's decision. Nothing is
 * paired until the owner confirms.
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
    private record Row(Candidate candidate, boolean paired, boolean pending) {}

    /** Looks for matches for the changed rows among the unpaired settled rows near them. */
    public void suggest(UUID userId, Set<UUID> changedIds) {
        if (changedIds.isEmpty()) {
            return;
        }
        // What was proposed before may no longer be true (an amount or date moved), so redo the
        // open ones for these rows; dismissed ones stay.
        suggestions.deleteOpenInvolving(userId, changedIds);
        List<Candidate> changed =
                load(
                        "t.id = any(:ids) and t.pending = false and t.transfer_pair_id is null",
                        userId,
                        changedIds);
        if (changed.isEmpty()) {
            return;
        }
        LocalDate from =
                changed.stream().map(Candidate::date).min(LocalDate::compareTo).orElseThrow();
        LocalDate to =
                changed.stream().map(Candidate::date).max(LocalDate::compareTo).orElseThrow();
        // Ranges on the raw date column so Postgres can use the (user_id, date) index.
        List<Candidate> nearby =
                jdbcClient
                        .sql(
                                SELECT
                                        + """
                                        where t.user_id = :userId
                                          and t.date >= :from and t.date <= :to
                                          and t.pending = false and t.transfer_pair_id is null
                                        """)
                        .param("userId", userId)
                        .param("from", Date.valueOf(from.minusDays(TransferMatcher.MAX_DAYS_APART)))
                        .param("to", Date.valueOf(to.plusDays(TransferMatcher.MAX_DAYS_APART)))
                        .query(TransferService::candidate)
                        .list();
        suggestions.saveOpen(userId, TransferMatcher.match(changed, nearby));
    }

    /**
     * {@link #suggest} binds the ids as one array, so any number fits; a large set (a backfill, the
     * demo seed) still goes in chunks, in date order, so each call's nearby window, held in memory,
     * stays a few months rather than years. A pair split across two chunks is found again by the
     * second chunk.
     */
    static final int SUGGEST_CHUNK = 5_000;

    /** {@link #suggest} for a large set of ids: in date-ordered chunks of 5,000. */
    public void suggestInChunks(UUID userId, Collection<UUID> changedIds) {
        suggestInChunks(userId, changedIds, SUGGEST_CHUNK);
    }

    void suggestInChunks(UUID userId, Collection<UUID> changedIds, int chunkSize) {
        if (changedIds.isEmpty()) {
            return;
        }
        // Rows deleted meanwhile drop out here; they have no suggestions left to redo.
        List<UUID> ordered =
                jdbcClient
                        .sql(
                                """
                                select id from transactions
                                where user_id = :userId and id = any(:ids)
                                order by date, id
                                """)
                        .param("userId", userId)
                        .param("ids", new SqlArrayValue("uuid", changedIds.toArray()))
                        .query(UUID.class)
                        .list();
        for (int from = 0; from < ordered.size(); from += chunkSize) {
            suggest(
                    userId,
                    new HashSet<>(
                            ordered.subList(from, Math.min(ordered.size(), from + chunkSize))));
        }
    }

    /**
     * Pairs the two rows and takes them out of spending (a loan payment stays spending; only its
     * receiving side becomes a transfer). One transaction: either everything below happens or
     * nothing does. Joins the caller's transaction when there is one.
     */
    @Transactional
    public void confirm(UUID userId, UUID suggestionId) {
        // First, so a sync writing the same user's rows runs before or after, never interleaved.
        writeLock.lockForUser(userId);
        TransferSuggestion suggestion = suggestions.findOpen(userId, suggestionId).orElse(null);
        if (suggestion == null) {
            throw suggestions.exists(userId, suggestionId)
                    ? new ApiException(ErrorCode.CONFLICT, "This suggestion was already handled.")
                    : notFound();
        }
        UUID out = suggestion.outTransactionId();
        UUID in = suggestion.inTransactionId();
        // Lock both rows (in a fixed order, so two confirms can't deadlock) before checking them.
        List<UUID> locked = List.of(out, in).stream().sorted().toList();
        List<Row> rows =
                jdbcClient
                        .sql(
                                SELECT_PAIRED
                                        + """
                                        where t.user_id = :userId and t.id in (:ids)
                                        order by t.id
                                        for update of t
                                        """)
                        .param("userId", userId)
                        .param("ids", locked)
                        .query(
                                (rs, n) ->
                                        new Row(
                                                candidate(rs, n),
                                                rs.getBoolean("paired"),
                                                rs.getBoolean("pending")))
                        .list();
        Row outRow =
                rows.stream().filter(r -> r.candidate().id().equals(out)).findFirst().orElse(null);
        Row inRow =
                rows.stream().filter(r -> r.candidate().id().equals(in)).findFirst().orElse(null);
        if (outRow == null || inRow == null) {
            throw notFound();
        }
        if (outRow.paired() || inRow.paired()) {
            throw new ApiException(
                    ErrorCode.CONFLICT, "One of these transactions is already part of a transfer.");
        }

        // A sync may have moved a date or amount, or made a row pending, since this was suggested.
        if (outRow.pending()
                || inRow.pending()
                || !TransferMatcher.isPair(outRow.candidate(), inRow.candidate())) {
            throw new ApiException(
                    ErrorCode.CONFLICT, "These transactions no longer match as a transfer.");
        }

        pair(userId, out, in);
        pair(userId, in, out);
        // Both rows end with source user, even one whose category stays (a loan bill, or one
        // already a transfer), so a later rule or provider update can't move a confirmed transfer
        // back into spending.
        if (TransferMatcher.LOAN_PAYMENT_KEYS.contains(outRow.candidate().categoryKey())) {
            setUserCategory(userId, out, outRow.candidate().categoryKey());
            setUserCategory(userId, in, "transfer.payment_received");
        } else {
            for (Row row : rows) {
                setUserCategory(
                        userId,
                        row.candidate().id(),
                        row.candidate().kind() == CategoryKind.TRANSFER
                                ? row.candidate().categoryKey()
                                : "transfer.between_accounts");
            }
        }
        // The state column only knows open and dismissed, so the confirmed suggestion is retired as
        // dismissed: it stays on file (a second confirm is a conflict, not a 404) and is never
        // proposed again. The other open suggestions for either row can no longer be true.
        suggestions.dismiss(userId, suggestionId);
        suggestions.deleteOpenInvolving(userId, out);
        suggestions.deleteOpenInvolving(userId, in);
        Set<YearMonth> months = new HashSet<>();
        for (Row row : rows) {
            months.add(YearMonth.from(row.candidate().date()));
        }
        monthlyTotals.recompute(userId, months);
    }

    @Transactional
    public void dismiss(UUID userId, UUID suggestionId) {
        writeLock.lockForUser(userId);
        if (!suggestions.dismiss(userId, suggestionId)
                && !suggestions.exists(userId, suggestionId)) {
            throw notFound();
        }
    }

    private void pair(UUID userId, UUID id, UUID partner) {
        jdbcClient
                .sql(
                        "update transactions set transfer_pair_id = :partner"
                                + " where id = :id and user_id = :userId")
                .param("partner", partner)
                .param("id", id)
                .param("userId", userId)
                .update();
    }

    private void setUserCategory(UUID userId, UUID id, String categoryKey) {
        jdbcClient
                .sql(
                        """
                        update transactions set category_id = :categoryId, category_source = :source
                        where id = :id and user_id = :userId
                        """)
                .param("categoryId", categories.findByKey(categoryKey).orElseThrow().id())
                .param("source", CategorySource.USER.dbValue())
                .param("id", id)
                .param("userId", userId)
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

    private List<Candidate> load(String where, UUID userId, Set<UUID> ids) {
        List<Candidate> result = new ArrayList<>();
        result.addAll(
                jdbcClient
                        .sql(SELECT + " where t.user_id = :userId and " + where)
                        .param("userId", userId)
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
