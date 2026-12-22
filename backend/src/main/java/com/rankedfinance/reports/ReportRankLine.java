package com.rankedfinance.reports;

import com.rankedfinance.ranks.Rank;
import com.rankedfinance.ranks.RankRepository.Change;
import com.rankedfinance.ranks.RankRepository.HistoryEntry;
import java.time.LocalDate;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/** The rank held and the rank changes inside a report range. */
public final class ReportRankLine {

    private ReportRankLine() {}

    /** {@code rank} is the rank's key, or null when every rank was lost. */
    public record RankChange(LocalDate date, String rank, String kind) {}

    public record RankLineView(String held, List<RankChange> changes) {}

    public static RankLineView of(Optional<Rank> held, List<HistoryEntry> inRange) {
        List<RankChange> changes =
                inRange.stream()
                        .filter(e -> e.change() != Change.STARTED)
                        .map(
                                e ->
                                        new RankChange(
                                                e.date(),
                                                e.rank().map(Rank::key).orElse(null),
                                                e.change().name().toLowerCase(Locale.ROOT)))
                        .toList();
        return new RankLineView(held.map(Rank::key).orElse(null), changes);
    }
}
