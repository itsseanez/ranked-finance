package com.rankedfinance.ranks;

import com.rankedfinance.ranks.RankBuffer.Day;
import java.sql.Date;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.namedparam.MapSqlParameterSource;
import org.springframework.jdbc.core.namedparam.NamedParameterJdbcTemplate;
import org.springframework.jdbc.core.namedparam.SqlParameterSource;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.databind.json.JsonMapper;

/**
 * The stored rank rows: every rank's outcome per day, or a skipped day ({@code rank_days}), the
 * rank held now ({@code rank_state}), and each change ({@code rank_history}). Every method scopes
 * to the user. An empty rank means "below Iron" and is stored as null.
 */
@Repository
public class RankRepository {

    /** What a history row records. Stored lowercase. */
    public enum Change {
        STARTED,
        EARNED,
        DROPPED
    }

    /** The rank held, and the day it changed to that. */
    public record State(Optional<Rank> rank, LocalDate since) {}

    public record HistoryEntry(
            LocalDate date, Optional<Rank> rank, Change change, boolean comeback) {}

    private static final int BATCH_SIZE = 1_000;

    private final JdbcClient jdbcClient;
    private final NamedParameterJdbcTemplate batchJdbc;
    private final JsonMapper json = JsonMapper.builder().build();

    public RankRepository(JdbcClient jdbcClient, NamedParameterJdbcTemplate batchJdbc) {
        this.jdbcClient = jdbcClient;
        this.batchJdbc = batchJdbc;
    }

    /**
     * One row per user per evaluated day: a second write on the same day replaces its statuses. The
     * statuses are a JSON object from rank key to outcome, such as {@code {"iron": "met", "bronze":
     * "failed", ...}}. The days go to the database in batches, so a replay over years is a few
     * round trips, not one per day.
     */
    public void upsertDays(UUID userId, Map<LocalDate, Day> days) {
        List<SqlParameterSource> rows =
                days.entrySet().stream()
                        .map(
                                e ->
                                        (SqlParameterSource)
                                                new MapSqlParameterSource()
                                                        .addValue("userId", userId)
                                                        .addValue("date", e.getKey())
                                                        .addValue(
                                                                "statuses",
                                                                statusesJson(e.getValue())))
                        .toList();
        batch(
                """
                insert into rank_days (user_id, date, statuses, skipped)
                values (:userId, :date, cast(:statuses as jsonb), false)
                on conflict (user_id, date) do update
                  set statuses = excluded.statuses, skipped = false
                """,
                rows);
    }

    /**
     * Stores days the app missed. They hold no statuses, and a day already stored is left as it is
     * (the daily job only skips days after the newest stored one).
     */
    public void upsertSkipped(UUID userId, List<LocalDate> dates) {
        List<SqlParameterSource> rows =
                dates.stream()
                        .map(
                                date ->
                                        (SqlParameterSource)
                                                new MapSqlParameterSource()
                                                        .addValue("userId", userId)
                                                        .addValue("date", date))
                        .toList();
        batch(
                """
                insert into rank_days (user_id, date, statuses, skipped)
                values (:userId, :date, null, true)
                on conflict (user_id, date) do nothing
                """,
                rows);
    }

    private void batch(String sql, List<SqlParameterSource> rows) {
        for (int from = 0; from < rows.size(); from += BATCH_SIZE) {
            batchJdbc.batchUpdate(
                    sql,
                    rows.subList(from, Math.min(rows.size(), from + BATCH_SIZE))
                            .toArray(SqlParameterSource[]::new));
        }
    }

    /** The newest evaluated days, newest first. Skipped days are left out. */
    public List<Day> lastDays(UUID userId, int limit) {
        return jdbcClient
                .sql(
                        """
                        select statuses::text as statuses from rank_days
                        where user_id = :userId and not skipped
                        order by date desc
                        limit :limit
                        """)
                .param("userId", userId)
                .param("limit", limit)
                .query((rs, rowNum) -> day(rs.getString("statuses")))
                .list();
    }

    /** The newest stored day, skipped or not, so the next run knows which days are already in. */
    public Optional<LocalDate> latestDay(UUID userId) {
        return jdbcClient
                .sql("select max(date) from rank_days where user_id = :userId")
                .param("userId", userId)
                .query((rs, rowNum) -> Optional.ofNullable(rs.getDate(1)).map(Date::toLocalDate))
                .single();
    }

    /** Whether any stored day falls before {@code from} or after {@code to}. */
    public boolean hasDayOutside(UUID userId, LocalDate from, LocalDate to) {
        return jdbcClient
                .sql(
                        """
                        select exists (
                            select 1 from rank_days
                            where user_id = :userId and (date < :from or date > :to))
                        """)
                .param("userId", userId)
                .param("from", from)
                .param("to", to)
                .query(Boolean.class)
                .single();
    }

    /** Empty until the first evaluation. */
    public Optional<State> state(UUID userId) {
        return jdbcClient
                .sql("select rank, since from rank_state where user_id = :userId")
                .param("userId", userId)
                .query(
                        (rs, rowNum) ->
                                new State(
                                        rank(rs.getString("rank")),
                                        rs.getDate("since").toLocalDate()))
                .optional();
    }

    public void saveState(UUID userId, Optional<Rank> rank, LocalDate since) {
        jdbcClient
                .sql(
                        """
                        insert into rank_state (user_id, rank, since)
                        values (:userId, :rank, :since)
                        on conflict (user_id) do update
                          set rank = excluded.rank, since = excluded.since
                        """)
                .param("userId", userId)
                .param("rank", key(rank))
                .param("since", since)
                .update();
    }

    public void addHistory(
            UUID userId, LocalDate date, Optional<Rank> rank, Change change, boolean comeback) {
        jdbcClient
                .sql(
                        """
                        insert into rank_history (id, user_id, date, rank, kind, comeback)
                        values (:id, :userId, :date, :rank, :kind, :comeback)
                        """)
                .param("id", UUID.randomUUID())
                .param("userId", userId)
                .param("date", date)
                .param("rank", key(rank))
                .param("kind", change.name().toLowerCase(Locale.ROOT))
                .param("comeback", comeback)
                .update();
    }

    /**
     * Moves the first rank while it is still its first day: the state and the one "started" row
     * change in place, so the history never shows the steps of setting up.
     */
    public void moveStart(UUID userId, Optional<Rank> rank, LocalDate date) {
        saveState(userId, rank, date);
        jdbcClient
                .sql(
                        """
                        update rank_history set rank = :rank
                        where user_id = :userId and kind = 'started' and date = :date
                        """)
                .param("rank", key(rank))
                .param("userId", userId)
                .param("date", date)
                .update();
    }

    /**
     * Takes the first rank back on its first day (the day ended up qualifying for nothing), as if
     * it had never started. The next day that qualifies starts it again.
     */
    public void clearStart(UUID userId) {
        jdbcClient
                .sql("delete from rank_history where user_id = :userId and kind = 'started'")
                .param("userId", userId)
                .update();
        jdbcClient
                .sql("delete from rank_state where user_id = :userId")
                .param("userId", userId)
                .update();
    }

    /** The newest changes first; changes on one date in the reverse of the order written. */
    public List<HistoryEntry> history(UUID userId, int limit) {
        return jdbcClient
                .sql(
                        """
                        select date, rank, kind, comeback from rank_history
                        where user_id = :userId
                        order by date desc, seq desc
                        limit :limit
                        """)
                .param("userId", userId)
                .param("limit", limit)
                .query(
                        (rs, rowNum) ->
                                new HistoryEntry(
                                        rs.getDate("date").toLocalDate(),
                                        rank(rs.getString("rank")),
                                        Change.valueOf(
                                                rs.getString("kind").toUpperCase(Locale.ROOT)),
                                        rs.getBoolean("comeback")))
                .list();
    }

    /** Changes dated from through to (both included), oldest first, in the order written. */
    public List<HistoryEntry> historyBetween(UUID userId, LocalDate from, LocalDate to) {
        return jdbcClient
                .sql(
                        """
                        select date, rank, kind, comeback from rank_history
                        where user_id = :userId and date >= :from and date <= :to
                        order by date asc, seq asc
                        """)
                .param("userId", userId)
                .param("from", from)
                .param("to", to)
                .query(
                        (rs, rowNum) ->
                                new HistoryEntry(
                                        rs.getDate("date").toLocalDate(),
                                        rank(rs.getString("rank")),
                                        Change.valueOf(
                                                rs.getString("kind").toUpperCase(Locale.ROOT)),
                                        rs.getBoolean("comeback")))
                .list();
    }

    /**
     * Whether the user has ever started at or earned this rank or a higher one, which makes earning
     * it now a comeback. The ladder order is the table's {@code position}, not a constant.
     */
    public boolean heldBefore(UUID userId, Rank rank) {
        return jdbcClient
                .sql(
                        """
                        select exists (
                            select 1
                            from rank_history h
                            join rank_definitions d on d.key = h.rank
                            where h.user_id = :userId
                              and h.kind in ('started', 'earned')
                              and d.position >= (
                                  select position from rank_definitions where key = :rank))
                        """)
                .param("userId", userId)
                .param("rank", rank.key())
                .query(Boolean.class)
                .single();
    }

    private String statusesJson(Day day) {
        // A plain map of strings, written by Jackson, like JSON.stringify on a JS object.
        Map<String, String> statuses = new LinkedHashMap<>();
        day.outcomes().forEach((rank, outcome) -> statuses.put(rank.key(), outcome.key()));
        return json.writeValueAsString(statuses);
    }

    private Day day(String statuses) {
        Map<Rank, Outcome> outcomes = new EnumMap<>(Rank.class);
        json.readTree(statuses)
                .forEachEntry(
                        (key, value) -> outcomes.put(Rank.of(key), Outcome.of(value.asString())));
        return new Day(outcomes);
    }

    private static String key(Optional<Rank> rank) {
        return rank.map(Rank::key).orElse(null);
    }

    private static Optional<Rank> rank(String key) {
        return Optional.ofNullable(key).map(Rank::of);
    }
}
