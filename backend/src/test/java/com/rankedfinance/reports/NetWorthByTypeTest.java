package com.rankedfinance.reports;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.networth.NetWorthRepository.TypeDay;
import com.rankedfinance.ranks.Rank;
import com.rankedfinance.ranks.RankRepository.Change;
import com.rankedfinance.ranks.RankRepository.HistoryEntry;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import org.junit.jupiter.api.Test;

class NetWorthByTypeTest {

    private static final LocalDate D1 = LocalDate.of(2026, 1, 31);
    private static final LocalDate D2 = LocalDate.of(2026, 2, 28);

    private static TypeDay day(LocalDate d, String g, String v) {
        return new TypeDay(d, g, new BigDecimal(v));
    }

    @Test
    void changePerTypeIncludingDebtPaidDown() {
        NetWorthByType.NetWorthView view =
                NetWorthByType.of(
                        List.of(
                                day(D1, "cash", "1000"),
                                day(D1, "liabilities", "-10000"),
                                day(D2, "cash", "1500"),
                                day(D2, "liabilities", "-8000")));

        assertThat(view.change().get("liabilities")).isEqualByComparingTo("2000");
        assertThat(view.change().get("cash")).isEqualByComparingTo("500");
        assertThat(view.change()).doesNotContainKey("property");
        assertThat(view.points()).hasSize(2);
        assertThat(view.points().get(1).total()).isEqualByComparingTo("-6500");
    }

    @Test
    void aGroupMissingOnADayCountsAsZero() {
        NetWorthByType.NetWorthView view =
                NetWorthByType.of(
                        List.of(
                                day(D1, "cash", "100"),
                                day(D2, "cash", "100"),
                                day(D2, "property", "500")));

        assertThat(view.points().get(0).byGroup().get("property")).isEqualByComparingTo("0");
        assertThat(view.change().get("property")).isEqualByComparingTo("500");
    }

    @Test
    void rankLineLeavesOutStartAndNamesHeldRank() {
        ReportRankLine.RankLineView line =
                ReportRankLine.of(
                        Optional.of(Rank.SILVER),
                        List.of(
                                new HistoryEntry(D1, Optional.of(Rank.IRON), Change.STARTED, false),
                                new HistoryEntry(
                                        D2, Optional.of(Rank.SILVER), Change.EARNED, false),
                                new HistoryEntry(
                                        D2.plusDays(1), Optional.empty(), Change.DROPPED, false)));

        assertThat(line.held()).isEqualTo("silver");
        assertThat(line.changes())
                .containsExactly(
                        new ReportRankLine.RankChange(D2, "silver", "earned"),
                        new ReportRankLine.RankChange(D2.plusDays(1), null, "dropped"));
        assertThat(ReportRankLine.of(Optional.empty(), List.of()).held()).isNull();
    }
}
