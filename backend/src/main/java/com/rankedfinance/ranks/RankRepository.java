package com.rankedfinance.ranks;

import java.sql.Date;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * The stored rank rows: one qualifying rank per day ({@code rank_days}), the rank held now ({@code
 * rank_state}), and each change ({@code rank_history}). Every method scopes to the user. An empty
 * rank means "below Iron" and is stored as null.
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

    private final JdbcClient jdbcClient;

    public RankRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /** One row per user per day: a second write on the same day replaces the rank. */
    public void upsertDay(UUID userId, LocalDate date, Optional<Rank> qualifying) {
        jdbcClient
                .sql(
                        """
                        insert into rank_days (user_id, date, qualifying_rank)
                        values (:userId, :date, :rank)
                        on conflict (user_id, date) do update
                          set qualifying_rank = excluded.qualifying_rank
                        """)
                .param("userId", userId)
                .param("date", date)
                .param("rank", key(qualifying))
                .update();
    }

    /** The newest stored days' qualifying ranks, newest first. */
    public List<Optional<Rank>> lastDays(UUID userId, int limit) {
        return jdbcClient
                .sql(
                        """
                        select qualifying_rank from rank_days
                        where user_id = :userId
                        order by date desc
                        limit :limit
                        """)
                .param("userId", userId)
                .param("limit", limit)
                .query((rs, rowNum) -> rank(rs.getString("qualifying_rank")))
                .list();
    }

    public Optional<LocalDate> latestDay(UUID userId) {
        return jdbcClient
                .sql("select max(date) from rank_days where user_id = :userId")
                .param("userId", userId)
                .query((rs, rowNum) -> Optional.ofNullable(rs.getDate(1)).map(Date::toLocalDate))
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

    private static String key(Optional<Rank> rank) {
        return rank.map(Rank::key).orElse(null);
    }

    private static Optional<Rank> rank(String key) {
        return Optional.ofNullable(key).map(Rank::of);
    }
}
