package com.rankedfinance.cards;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.cards.CardLayoutApi.CardLayoutEntry;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Covers the card layout SQL against real Postgres. */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({TestcontainersConfiguration.class, CardLayoutRepository.class})
class CardLayoutRepositoryTest {

    private static final List<CardItem> DEBT_FIRST =
            List.of(new CardItem("debt", false), new CardItem("assets", true));
    private static final List<CardItem> ASSETS_ONLY = List.of(new CardItem("assets", false));

    @Autowired CardLayoutRepository repo;
    @Autowired JdbcClient jdbc;

    UUID me;
    UUID other;

    @BeforeEach
    void setUp() {
        TestDatabase.deleteAllRows(jdbc);
        me = TestOwner.create(jdbc);
        other = TestOwner.createPerson(jdbc, "other@example.com", "Other");
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    @Test
    void savesReplacesAndReadsInOrder() {
        assertThat(repo.findAll(me)).isEmpty();

        repo.save(me, "reports.net_worth", "web", ASSETS_ONLY);
        repo.save(me, "home", "web", List.of(new CardItem("compare", true)));
        repo.save(me, "reports.net_worth", "web", DEBT_FIRST);

        assertThat(repo.findAll(me))
                .containsExactly(
                        new CardLayoutEntry("home", "web", List.of(new CardItem("compare", true))),
                        new CardLayoutEntry("reports.net_worth", "web", DEBT_FIRST));
    }

    @Test
    void webAndPhoneAreSeparate() {
        repo.save(me, "reports.net_worth", "web", DEBT_FIRST);
        repo.save(me, "reports.net_worth", "phone", ASSETS_ONLY);

        repo.delete(me, "reports.net_worth", "web");

        assertThat(repo.findAll(me))
                .containsExactly(new CardLayoutEntry("reports.net_worth", "phone", ASSETS_ONLY));
    }

    @Test
    void anotherPersonsLayoutIsNeverReadChangedOrDeleted() {
        repo.save(other, "reports.net_worth", "web", DEBT_FIRST);
        assertThat(repo.findAll(me)).isEmpty();

        repo.save(me, "reports.net_worth", "web", ASSETS_ONLY);
        repo.delete(me, "reports.net_worth", "web");
        // Deleting one that isn't there is fine.
        repo.delete(me, "reports.net_worth", "web");

        assertThat(repo.findAll(me)).isEmpty();
        assertThat(repo.findAll(other))
                .containsExactly(new CardLayoutEntry("reports.net_worth", "web", DEBT_FIRST));
    }
}
