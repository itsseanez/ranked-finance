package com.rankedfinance.user;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/**
 * Profile photos ({@code user_photos}, ADR 0031). A photo is the person's, not a household's, so
 * the table has no row-level security; {@link #findVisible} applies the visibility rule itself.
 */
@Repository
class PhotoRepository {

    /** A stored photo: its media type, its bytes, and when it last changed (the ETag). */
    record Photo(String contentType, byte[] bytes, OffsetDateTime updatedAt) {}

    private final JdbcClient jdbcClient;

    PhotoRepository(JdbcClient jdbcClient) {
        this.jdbcClient = jdbcClient;
    }

    /** Adds or replaces the person's photo. */
    void save(UUID userId, String contentType, byte[] bytes) {
        jdbcClient
                .sql(
                        """
                        insert into user_photos (user_id, content_type, bytes, updated_at)
                        values (:user, :contentType, :bytes, clock_timestamp())
                        on conflict (user_id) do update
                        set content_type = excluded.content_type,
                            bytes = excluded.bytes,
                            updated_at = excluded.updated_at
                        """)
                .param("user", userId)
                .param("contentType", contentType)
                .param("bytes", bytes)
                .update();
    }

    /** Removes the person's photo, if they have one. */
    void delete(UUID userId) {
        jdbcClient
                .sql("delete from user_photos where user_id = :user")
                .param("user", userId)
                .update();
    }

    /** When the person's photo last changed; empty when they have none. */
    Optional<OffsetDateTime> updatedAt(UUID userId) {
        return jdbcClient
                .sql("select updated_at from user_photos where user_id = :user")
                .param("user", userId)
                .query(OffsetDateTime.class)
                .optional();
    }

    /**
     * The person's photo when the viewer may see it: it's their own, or the two share at least one
     * household (whichever one either is working in). Empty otherwise, and when there's no photo,
     * so the caller can't tell a stranger from someone without one. {@code household_members} has
     * no row-level security, so the join sees every household of both people.
     */
    Optional<Photo> findVisible(UUID viewerId, UUID personId) {
        return jdbcClient
                .sql(
                        """
                        select p.content_type, p.bytes, p.updated_at
                        from user_photos p
                        where p.user_id = :person
                          and (p.user_id = :viewer
                               or exists (
                                   select 1
                                   from household_members v
                                   join household_members t on t.household_id = v.household_id
                                   where v.user_id = :viewer and t.user_id = :person))
                        """)
                .param("person", personId)
                .param("viewer", viewerId)
                .query(
                        (rs, rowNum) ->
                                new Photo(
                                        rs.getString("content_type"),
                                        rs.getBytes("bytes"),
                                        rs.getObject("updated_at", OffsetDateTime.class)))
                .optional();
    }
}
