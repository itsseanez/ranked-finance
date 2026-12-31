package com.rankedfinance.cards;

import com.rankedfinance.cards.CardLayoutApi.CardLayoutEntry;
import java.util.List;
import java.util.UUID;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.stereotype.Repository;
import tools.jackson.core.type.TypeReference;
import tools.jackson.databind.json.JsonMapper;

/** Each person's stored card layouts, by {@code user_id}, one row per page and device. */
@Repository
public class CardLayoutRepository {

    // Java forgets a list's element type at runtime; a TypeReference keeps it for Jackson.
    private static final TypeReference<List<CardItem>> CARD_LIST = new TypeReference<>() {};

    private final JdbcClient jdbc;
    private final JsonMapper json = JsonMapper.builder().build();

    public CardLayoutRepository(JdbcClient jdbc) {
        this.jdbc = jdbc;
    }

    public List<CardLayoutEntry> findAll(UUID userId) {
        return jdbc.sql(
                        """
                        select page, device, cards from card_layouts
                        where user_id = :userId
                        order by page, device
                        """)
                .param("userId", userId)
                .query(
                        (rs, n) ->
                                new CardLayoutEntry(
                                        rs.getString("page"),
                                        rs.getString("device"),
                                        json.readValue(rs.getString("cards"), CARD_LIST)))
                .list();
    }

    /** Inserts the layout, or replaces the one this person has for the page and device. */
    public void save(UUID userId, String page, String device, List<CardItem> cards) {
        jdbc.sql(
                        """
                        insert into card_layouts (user_id, page, device, cards)
                        values (:userId, :page, :device, cast(:cards as jsonb))
                        on conflict (user_id, page, device)
                        do update set cards = excluded.cards, updated_at = now()
                        """)
                .param("userId", userId)
                .param("page", page)
                .param("device", device)
                .param("cards", json.writeValueAsString(cards))
                .update();
    }

    /** Does nothing when there is no layout to delete. */
    public void delete(UUID userId, String page, String device) {
        jdbc.sql(
                        """
                        delete from card_layouts
                        where user_id = :userId and page = :page and device = :device
                        """)
                .param("userId", userId)
                .param("page", page)
                .param("device", device)
                .update();
    }
}
