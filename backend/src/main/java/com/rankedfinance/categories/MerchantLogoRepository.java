package com.rankedfinance.categories;

import java.sql.Timestamp;
import java.time.Instant;
import java.util.Collection;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;

/** Reads and writes each merchant's stored logo. Every query is scoped to one user. */
@Repository
public class MerchantLogoRepository {

    private final JdbcClient jdbc;

    public MerchantLogoRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    /** A merchant's last try (a failed try counts) and whether an image is stored for it. */
    public record Attempt(Instant attemptedAt, boolean hasImage) {}

    /** The last try of each of these merchants that has a row, by merchant key. */
    public Map<String, Attempt> attempts(UUID userId, Collection<String> merchantKeys) {
        Map<String, Attempt> result = new HashMap<>();
        if (merchantKeys.isEmpty()) {
            return result;
        }
        // "= any(:keys)" is Postgres's way of binding a whole list as one parameter.
        jdbc.sql(
                        """
                        select merchant_key, attempted_at, image is not null as has_image
                        from merchant_logos
                        where user_id = :userId and merchant_key = any(:keys)
                        """)
                .param("userId", userId)
                .param("keys", merchantKeys.toArray(new String[0]))
                .query(
                        rs -> {
                            result.put(
                                    rs.getString("merchant_key"),
                                    new Attempt(
                                            rs.getTimestamp("attempted_at").toInstant(),
                                            rs.getBoolean("has_image")));
                        });
        return result;
    }

    /** Inserts or updates the merchant's row. A failed try passes a null image and color. */
    public void save(
            UUID userId,
            String merchantKey,
            byte[] imageOrNull,
            String tileColorOrNull,
            Instant attemptedAt) {
        jdbc.sql(
                        """
                        insert into merchant_logos
                            (id, user_id, merchant_key, image, tile_color, attempted_at)
                        values (:id, :userId, :key, :image, :color, :at)
                        on conflict (user_id, merchant_key) do update
                        set image = coalesce(excluded.image, merchant_logos.image),
                            tile_color = coalesce(excluded.tile_color, merchant_logos.tile_color),
                            attempted_at = excluded.attempted_at
                        """)
                .param("id", UUID.randomUUID())
                .param("userId", userId)
                .param("key", merchantKey)
                .param("image", imageOrNull)
                .param("color", tileColorOrNull)
                .param("at", Timestamp.from(attemptedAt))
                .update();
    }

    /** The image bytes, or empty when the row isn't this user's or holds no image. */
    public Optional<byte[]> image(UUID userId, UUID id) {
        return jdbc.sql("select image from merchant_logos where user_id = :userId and id = :id")
                .param("userId", userId)
                .param("id", id)
                .query((rs, n) -> rs.getBytes("image"))
                .optional();
    }
}
