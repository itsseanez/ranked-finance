package com.rankedfinance.ranks;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.ranks.RankRepository.Change;
import com.rankedfinance.ranks.RankRepository.HistoryEntry;
import com.rankedfinance.user.UserRepository;
import java.time.LocalDate;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;

/** Covers the history and day queries against real Postgres. */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Import({TestcontainersConfiguration.class, RankRepository.class, UserRepository.class})
class RankRepositoryTest {

    @Autowired RankRepository ranks;
    @Autowired JdbcClient jdbc;

    UUID household;

    @BeforeEach
    void setUp() {
        TestDatabase.deleteAllRows(jdbc);
        household = TestOwner.householdOf(jdbc, TestOwner.create(jdbc));
        TestHousehold.enter(household);
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    @Test
    void historyBetweenIsBoundedAndOrdered() {
        LocalDate d = LocalDate.of(2026, 3, 1);
        ranks.addHistory(household, d, Optional.of(Rank.IRON), Change.STARTED, false);
        ranks.addHistory(
                household, d.plusMonths(2), Optional.of(Rank.BRONZE), Change.EARNED, false);
        ranks.addHistory(
                household, d.plusMonths(2), Optional.of(Rank.SILVER), Change.EARNED, false);
        ranks.addHistory(
                household, d.plusMonths(4), Optional.of(Rank.BRONZE), Change.DROPPED, false);
        ranks.addHistory(household, d.plusMonths(6), Optional.of(Rank.SILVER), Change.EARNED, true);

        List<HistoryEntry> inRange =
                ranks.historyBetween(household, d.plusMonths(2), d.plusMonths(4));

        assertThat(inRange)
                .extracting(HistoryEntry::rank, HistoryEntry::change)
                .containsExactly(
                        org.assertj.core.groups.Tuple.tuple(
                                Optional.of(Rank.BRONZE), Change.EARNED),
                        org.assertj.core.groups.Tuple.tuple(
                                Optional.of(Rank.SILVER), Change.EARNED),
                        org.assertj.core.groups.Tuple.tuple(
                                Optional.of(Rank.BRONZE), Change.DROPPED));
        assertThat(ranks.historyBetween(UUID.randomUUID(), d, d.plusYears(1))).isEmpty();
    }

    @Test
    void rankOnIsWhatTheLastChangeUpToThatDayLeft() {
        LocalDate d = LocalDate.of(2026, 3, 1);
        ranks.addHistory(household, d, Optional.of(Rank.IRON), Change.STARTED, false);
        // Two changes on one day: the later-written one is the rank the day ended with.
        ranks.addHistory(household, d.plusDays(9), Optional.of(Rank.BRONZE), Change.EARNED, false);
        ranks.addHistory(household, d.plusDays(9), Optional.of(Rank.SILVER), Change.EARNED, false);
        ranks.addHistory(household, d.plusDays(20), Optional.empty(), Change.DROPPED, false);
        ranks.addHistory(household, d.plusDays(30), Optional.of(Rank.IRON), Change.EARNED, true);

        assertThat(ranks.rankOn(household, d.minusDays(1))).isEmpty(); // no row yet
        assertThat(ranks.rankOn(household, d)).contains(Rank.IRON);
        assertThat(ranks.rankOn(household, d.plusDays(8))).contains(Rank.IRON);
        assertThat(ranks.rankOn(household, d.plusDays(9))).contains(Rank.SILVER);
        assertThat(ranks.rankOn(household, d.plusDays(25))).isEmpty(); // dropped below Iron
        assertThat(ranks.rankOn(household, d.plusYears(1))).contains(Rank.IRON);
        assertThat(ranks.rankOn(UUID.randomUUID(), d.plusYears(1))).isEmpty();
    }

    // firstHeld feeds the pause rule: days before a rank was first held never count against it.
    @Test
    void firstHeldUsesHighestRankEverReached() {
        LocalDate d1 = LocalDate.of(2026, 3, 1);
        ranks.addHistory(household, d1, Optional.of(Rank.BRONZE), Change.STARTED, false);
        ranks.addHistory(household, d1.plusDays(4), Optional.of(Rank.GOLD), Change.EARNED, false);
        ranks.addHistory(
                household, d1.plusDays(8), Optional.of(Rank.SILVER), Change.DROPPED, false);
        ranks.addHistory(household, d1.plusDays(11), Optional.of(Rank.GOLD), Change.EARNED, true);

        assertThat(ranks.firstHeld(household))
                .containsExactlyInAnyOrderEntriesOf(
                        Map.of(
                                Rank.IRON,
                                d1,
                                Rank.BRONZE,
                                d1,
                                Rank.SILVER,
                                d1.plusDays(4),
                                Rank.GOLD,
                                d1.plusDays(4)));
        assertThat(ranks.firstHeld(UUID.randomUUID())).isEmpty();
    }

    @Test
    void lastDatesMatchesLastDays() {
        LocalDate d = LocalDate.of(2026, 3, 1);
        Map<LocalDate, RankBuffer.Day> evaluated = new LinkedHashMap<>();
        evaluated.put(d, TestDays.metUpTo(Rank.IRON));
        evaluated.put(d.plusDays(1), TestDays.metUpTo(Rank.BRONZE));
        evaluated.put(d.plusDays(4), TestDays.metUpTo(Rank.SILVER));
        evaluated.put(d.plusDays(5), TestDays.metUpTo(Rank.GOLD));
        ranks.upsertDays(household, evaluated);
        ranks.upsertSkipped(household, List.of(d.plusDays(2), d.plusDays(3)));

        List<LocalDate> dates = ranks.lastDates(household, 3);
        List<RankBuffer.Day> days = ranks.lastDays(household, 3);

        assertThat(dates).containsExactly(d.plusDays(5), d.plusDays(4), d.plusDays(1));
        assertThat(days).hasSameSizeAs(dates);
        for (int i = 0; i < dates.size(); i++) {
            assertThat(days.get(i)).as("index %d", i).isEqualTo(evaluated.get(dates.get(i)));
        }
        assertThat(ranks.lastDates(household, 10)).hasSize(4);
        assertThat(ranks.lastDates(UUID.randomUUID(), 10)).isEmpty();
    }
}
