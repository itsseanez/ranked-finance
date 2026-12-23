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
import java.util.List;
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

/** Covers the history range query against real Postgres. */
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
}
