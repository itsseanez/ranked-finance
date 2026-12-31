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
 * to the household: it has one rank, whoever in it is asking. An empty rank means "below Iron" and
 * is stored as null.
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
     * One row per household per evaluated day: a second write on the same day replaces its
     * statuses. The statuses are a JSON object from rank key to outcome, such as {@code {"iron":
     * "met", "bronze": "failed", ...}}. The days go to the database in batches, so a replay over
     * years is a few round trips, not one per day.
     */
    public void upsertDays(UUID householdId, Map<LocalDate, Day> days) {
        List<SqlParameterSource> rows =
                days.entrySet().stream()
                        .map(
                                e ->
                                        (SqlParameterSource)
                                                new MapSqlParameterSource()
                                                        .addValue("householdId", householdId)
                                                        .addValue("date", e.getKey())
                                                        .addValue(
                                                                "statuses",
                                                                statusesJson(e.getValue())))
                        .toList();
        batch(
                """
                insert into rank_days (household_id, date, statuses, skipped)
                values (:householdId, :date, cast(:statuses as jsonb), false)
                on conflict (household_id, date) do update
                  set statuses = excluded.statuses, skipped = false
                """,
                rows);
    }

    /**
     * Stores days the app missed. They hold no statuses, and a day already stored is left as it is
     * (the daily job only skips days after the newest stored one).
     */
    public void upsertSkipped(UUID householdId, List<LocalDate> dates) {
        List<SqlParameterSource> rows =
                dates.stream()
                        .map(
                                date ->
                                        (SqlParameterSource)
                                                new MapSqlParameterSource()
                                                        .addValue("householdId", householdId)
                                                        .addValue("date", date))
                        .toList();
        batch(
                """
                insert into rank_days (household_id, date, statuses, skipped)
                values (:householdId, :date, null, true)
                on conflict (household_id, date) do nothing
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
    public List<Day> lastDays(UUID householdId, int limit) {
        return jdbcClient
                .sql(
                        """
                        select statuses::text as statuses from rank_days
                        where household_id = :householdId and not skipped
                        order by date desc
                        limit :limit
                        """)
                .param("householdId", householdId)
                .param("limit", limit)
                .query((rs, rowNum) -> day(rs.getString("statuses")))
                .list();
    }

    /**
     * The dates of the newest evaluated days, newest first: the same filter and order as {@link
     * #lastDays}, so index {@code i} here is the date of day {@code i} there.
     */
    public List<LocalDate> lastDates(UUID householdId, int limit) {
        return jdbcClient
                .sql(
                        """
                        select date from rank_days
                        where household_id = :householdId and not skipped
                        order by date desc
                        limit :limit
                        """)
                .param("householdId", householdId)
                .param("limit", limit)
                .query((rs, rowNum) -> rs.getDate("date").toLocalDate())
                .list();
    }

    /**
     * For each rank, the first day the household held it: the earliest "started" or "earned" row at
     * that rank or above, since holding a rank means holding every rank below it. A rank never held
     * is missing from the map. The ladder order is the table's {@code position}.
     */
    public Map<Rank, LocalDate> firstHeld(UUID householdId) {
        Map<Rank, LocalDate> firstHeld = new EnumMap<>(Rank.class);
        jdbcClient
                .sql(
                        """
                        select r.key, min(h.date) as first_held
                        from rank_definitions r
                        join rank_definitions reached on reached.position >= r.position
                        join rank_history h on h.rank = reached.key
                        where h.household_id = :householdId
                          and h.kind in ('started', 'earned')
                        group by r.key
                        """)
                .param("householdId", householdId)
                .query(
                        (rs, rowNum) ->
                                Map.entry(
                                        Rank.of(rs.getString("key")),
                                        rs.getDate("first_held").toLocalDate()))
                .list()
                .forEach(entry -> firstHeld.put(entry.getKey(), entry.getValue()));
        return firstHeld;
    }

    /** The newest stored day, skipped or not, so the next run knows which days are already in. */
    public Optional<LocalDate> latestDay(UUID householdId) {
        return jdbcClient
                .sql("select max(date) from rank_days where household_id = :householdId")
                .param("householdId", householdId)
                .query((rs, rowNum) -> Optional.ofNullable(rs.getDate(1)).map(Date::toLocalDate))
                .single();
    }

    /** Whether any stored day falls before {@code from} or after {@code to}. */
    public boolean hasDayOutside(UUID householdId, LocalDate from, LocalDate to) {
        return jdbcClient
                .sql(
                        """
                        select exists (
                            select 1 from rank_days
                            where household_id = :householdId and (date < :from or date > :to))
                        """)
                .param("householdId", householdId)
                .param("from", from)
                .param("to", to)
                .query(Boolean.class)
                .single();
    }

    /** Empty until the first evaluation. */
    public Optional<State> state(UUID householdId) {
        return jdbcClient
                .sql("select rank, since from rank_state where household_id = :householdId")
                .param("householdId", householdId)
                .query(
                        (rs, rowNum) ->
                                new State(
                                        rank(rs.getString("rank")),
                                        rs.getDate("since").toLocalDate()))
                .optional();
    }

    public void saveState(UUID householdId, Optional<Rank> rank, LocalDate since) {
        jdbcClient
                .sql(
                        """
                        insert into rank_state (household_id, rank, since)
                        values (:householdId, :rank, :since)
                        on conflict (household_id) do update
                          set rank = excluded.rank, since = excluded.since
                        """)
                .param("householdId", householdId)
                .param("rank", key(rank))
                .param("since", since)
                .update();
    }

    public void addHistory(
            UUID householdId,
            LocalDate date,
            Optional<Rank> rank,
            Change change,
            boolean comeback) {
        jdbcClient
                .sql(
                        """
                        insert into rank_history (id, household_id, date, rank, kind, comeback)
                        values (:id, :householdId, :date, :rank, :kind, :comeback)
                        """)
                .param("id", UUID.randomUUID())
                .param("householdId", householdId)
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
    public void moveStart(UUID householdId, Optional<Rank> rank, LocalDate date) {
        saveState(householdId, rank, date);
        jdbcClient
                .sql(
                        """
                        update rank_history set rank = :rank
                        where household_id = :householdId and kind = 'started' and date = :date
                        """)
                .param("rank", key(rank))
                .param("householdId", householdId)
                .param("date", date)
                .update();
    }

    /**
     * Takes the first rank back on its first day (the day ended up qualifying for nothing), as if
     * it had never started. The next day that qualifies starts it again.
     */
    public void clearStart(UUID householdId) {
        jdbcClient
                .sql(
                        "delete from rank_history where household_id = :householdId and kind = 'started'")
                .param("householdId", householdId)
                .update();
        jdbcClient
                .sql("delete from rank_state where household_id = :householdId")
                .param("householdId", householdId)
                .update();
    }

    /**
     * Takes back every rank change dated {@code from} or later: those history rows go, and the held
     * rank is the one the last remaining row left, or none when no row is left.
     */
    public void rewindTo(UUID householdId, LocalDate from) {
        jdbcClient
                .sql("delete from rank_history where household_id = :householdId and date >= :from")
                .param("householdId", householdId)
                .param("from", from)
                .update();
        restoreState(householdId);
    }

    /**
     * Takes back the ranks earned on {@code date}, the newest changes there are: rows after the
     * last one that isn't an "earned" row of that date. Does nothing when there are none.
     */
    public void takeBackEarnedOn(UUID householdId, LocalDate date) {
        int taken =
                jdbcClient
                        .sql(
                                """
                                delete from rank_history
                                where household_id = :householdId
                                  and date = :date and kind = 'earned'
                                  and not exists (
                                      select 1 from rank_history later
                                      where later.household_id = :householdId
                                        and later.date = :date
                                        and later.kind <> 'earned'
                                        and later.seq > rank_history.seq)
                                """)
                        .param("householdId", householdId)
                        .param("date", date)
                        .update();
        if (taken > 0) {
            restoreState(householdId);
        }
    }

    /** Sets the held rank to what the newest history row left, or to none when there is no row. */
    private void restoreState(UUID householdId) {
        Optional<HistoryEntry> last = history(householdId, 1).stream().findFirst();
        if (last.isPresent()) {
            saveState(householdId, last.get().rank(), last.get().date());
        } else {
            jdbcClient
                    .sql("delete from rank_state where household_id = :householdId")
                    .param("householdId", householdId)
                    .update();
        }
    }

    /** The evaluated (not skipped) days from {@code from} on, oldest first. */
    public List<LocalDate> evaluatedDatesFrom(UUID householdId, LocalDate from) {
        return jdbcClient
                .sql(
                        """
                        select date from rank_days
                        where household_id = :householdId and date >= :from and not skipped
                        order by date
                        """)
                .param("householdId", householdId)
                .param("from", from)
                .query((rs, rowNum) -> rs.getDate("date").toLocalDate())
                .list();
    }

    /** The newest changes first; changes on one date in the reverse of the order written. */
    public List<HistoryEntry> history(UUID householdId, int limit) {
        return jdbcClient
                .sql(
                        """
                        select date, rank, kind, comeback from rank_history
                        where household_id = :householdId
                        order by date desc, seq desc
                        limit :limit
                        """)
                .param("householdId", householdId)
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

    /**
     * The rank held at the end of {@code date}: what the last change on or before it left. Empty
     * when there was no rank yet, or when that change dropped the household below Iron.
     */
    public Optional<Rank> rankOn(UUID householdId, LocalDate date) {
        // The mapper wraps the column because a query can't return a null row (rank is null below
        // Iron), so "no row" and "no rank" both come out as an empty Optional.
        return jdbcClient
                .sql(
                        """
                        select rank from rank_history
                        where household_id = :householdId and date <= :date
                        order by date desc, seq desc
                        limit 1
                        """)
                .param("householdId", householdId)
                .param("date", date)
                .query((rs, rowNum) -> rank(rs.getString("rank")))
                .optional()
                .flatMap(held -> held);
    }

    /** Changes dated from through to (both included), oldest first, in the order written. */
    public List<HistoryEntry> historyBetween(UUID householdId, LocalDate from, LocalDate to) {
        return jdbcClient
                .sql(
                        """
                        select date, rank, kind, comeback from rank_history
                        where household_id = :householdId and date >= :from and date <= :to
                        order by date asc, seq asc
                        """)
                .param("householdId", householdId)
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
     * Whether the household has ever started at or earned this rank or a higher one, which makes
     * earning it now a comeback. The ladder order is the table's {@code position}, not a constant.
     */
    public boolean heldBefore(UUID householdId, Rank rank) {
        return jdbcClient
                .sql(
                        """
                        select exists (
                            select 1
                            from rank_history h
                            join rank_definitions d on d.key = h.rank
                            where h.household_id = :householdId
                              and h.kind in ('started', 'earned')
                              and d.position >= (
                                  select position from rank_definitions where key = :rank))
                        """)
                .param("householdId", householdId)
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
