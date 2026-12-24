package com.rankedfinance.peers;

import com.rankedfinance.categories.MonthlyTotalsRepository;
import com.rankedfinance.households.ComparisonSettings;
import com.rankedfinance.households.HouseholdComparison;
import com.rankedfinance.networth.NetWorthResponse;
import com.rankedfinance.networth.NetWorthService;
import com.rankedfinance.peers.PeerRepository.Cuts;
import com.rankedfinance.peers.PeerRepository.Edition;
import com.rankedfinance.peers.PeersResponse.GroupView;
import com.rankedfinance.peers.PeersResponse.NoticeView;
import com.rankedfinance.peers.PeersResponse.PercentileCardView;
import com.rankedfinance.peers.PeersResponse.RankShareView;
import com.rankedfinance.peers.PeersResponse.RankSharesView;
import com.rankedfinance.peers.PeersResponse.SourceView;
import com.rankedfinance.ranks.Rank;
import com.rankedfinance.ranks.RankFactsRepository;
import com.rankedfinance.user.AboutYou;
import com.rankedfinance.user.AboutYouService;
import com.rankedfinance.user.HouseholdRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Builds {@code GET /api/v1/peers}: the household's comparison group, its SCF rank shares, and its
 * SIPP net worth and CPS income cards. It reads the household's numbers through the other features'
 * public APIs (net worth, monthly totals, the rank facts' oldest transaction), all of them the
 * household's shared accounts only, so everyone in the household gets the same answer. It never
 * changes a rank.
 */
@Service
class PeerService {

    /** How long the data update line shows after an edition is loaded. */
    static final Duration NOTICE_DAYS = Duration.ofDays(30);

    /** The surveys' cut points are U.S. dollars; nothing else is compared, never converted 1:1. */
    private static final String DOLLARS = "USD";

    // The order the sources line names them in.
    private static final List<String> SOURCE_ORDER = List.of("SCF", "SIPP", "CPS");

    private final PeerRepository peers;
    private final HouseholdComparison comparison;
    private final AboutYouService aboutYou;
    private final HouseholdRepository households;
    private final NetWorthService netWorth;
    private final MonthlyTotalsRepository monthlyTotals;
    private final RankFactsRepository rankFacts;
    private final Clock clock;

    PeerService(
            PeerRepository peers,
            HouseholdComparison comparison,
            AboutYouService aboutYou,
            HouseholdRepository households,
            NetWorthService netWorth,
            MonthlyTotalsRepository monthlyTotals,
            RankFactsRepository rankFacts,
            Clock clock) {
        this.peers = peers;
        this.comparison = comparison;
        this.aboutYou = aboutYou;
        this.households = households;
        this.netWorth = netWorth;
        this.monthlyTotals = monthlyTotals;
        this.rankFacts = rankFacts;
        this.clock = clock;
    }

    /**
     * The household's comparison. {@code viewerId} only lets the net worth read run as someone; its
     * total counts shared accounts whoever asks.
     */
    PeersResponse peers(UUID householdId, UUID viewerId) {
        ComparisonSettings settings = comparison.of(householdId);
        if (!"US".equals(settings.country())) {
            return new PeersResponse(true, false, null, null, null, null, null, List.of(), null);
        }
        List<Edition> editions = peers.editions();
        // "Today" and the age come from the household's date, not the server's.
        LocalDate today = LocalDate.now(clock.withZone(households.timeZone(householdId)));
        AboutYou ref =
                settings.referenceUserId() == null
                        ? AboutYou.EMPTY
                        : aboutYou.forUser(settings.referenceUserId());
        PeerGroup requested = PeerGroups.requested(ref, settings.couple(), today.getYear());

        PercentileCardView netWorthCard = null;
        PercentileCardView incomeCard = null;
        if (DOLLARS.equals(households.homeCurrency(householdId))) {
            netWorthCard =
                    householdNetWorth(householdId, viewerId)
                            .flatMap(value -> card(requested, PeerGroups.NET_WORTH, value, null))
                            .orElse(null);
            incomeCard =
                    householdIncome(householdId, today)
                            .flatMap(
                                    income ->
                                            card(
                                                    requested,
                                                    PeerGroups.INCOME,
                                                    income.amount(),
                                                    income.months()))
                            .orElse(null);
        }
        return new PeersResponse(
                false,
                settings.referenceUserId() == null,
                settings.referenceName(),
                view(requested, false),
                rankShares(requested),
                netWorthCard,
                incomeCard,
                sources(editions),
                notice(editions));
    }

    /** Today's household net worth (shared accounts); empty when no account counts. */
    private Optional<BigDecimal> householdNetWorth(UUID householdId, UUID viewerId) {
        NetWorthResponse response = netWorth.netWorth(householdId, viewerId);
        BigDecimal total = new BigDecimal(response.total());
        boolean anyCounted =
                response.groups().stream()
                        .flatMap(g -> g.accounts().stream())
                        .anyMatch(a -> a.inNetWorth());
        // A hidden account isn't listed but still counts, so a non-zero total is data too.
        return anyCounted || total.signum() != 0 ? Optional.of(total) : Optional.empty();
    }

    /** The last 12 complete months of income deposits; empty with no history or under 3 months. */
    private Optional<PeerIncome.AnnualIncome> householdIncome(UUID householdId, LocalDate today) {
        Optional<LocalDate> earliest = rankFacts.earliestTransaction(householdId);
        if (earliest.isEmpty()) {
            return Optional.empty();
        }
        YearMonth lastComplete = YearMonth.from(today).minusMonths(1);
        return PeerIncome.annual(
                monthlyTotals.forMonths(
                        householdId,
                        lastComplete.minusMonths(PeerIncome.WINDOW_MONTHS - 1L),
                        lastComplete),
                YearMonth.from(earliest.get()),
                lastComplete);
    }

    /** The shares from the first group in the chain that has them. */
    private RankSharesView rankShares(PeerGroup requested) {
        for (PeerGroup g : PeerGroups.chain(requested, PeerGroups.RANK_SHARE)) {
            Map<Rank, BigDecimal> shares = peers.shares(g);
            if (!shares.isEmpty()) {
                List<RankShareView> views =
                        shares.entrySet().stream()
                                .map(
                                        e ->
                                                new RankShareView(
                                                        e.getKey().key(),
                                                        e.getValue().toPlainString()))
                                .toList();
                return new RankSharesView(view(g, !g.equals(requested)), views);
            }
        }
        return null;
    }

    /** A card from the first group in the metric's chain that has cut points. */
    private Optional<PercentileCardView> card(
            PeerGroup requested, String metric, BigDecimal value, Integer monthsUsed) {
        for (PeerGroup g : PeerGroups.chain(requested, metric)) {
            Optional<Cuts> found = peers.cuts(metric, g);
            if (found.isPresent()) {
                Cuts cuts = found.get();
                return Optional.of(
                        new PercentileCardView(
                                view(g, !g.equals(requested)),
                                PeerPercentiles.standing(cuts.p1to99(), value),
                                cuts.median().setScale(2).toPlainString(),
                                DOLLARS,
                                cuts.source(),
                                cuts.surveyYear(),
                                monthsUsed));
            }
        }
        return Optional.empty();
    }

    private static GroupView view(PeerGroup g, boolean fellBack) {
        return new GroupView(g.ageBand(), g.householdType(), g.unit(), fellBack);
    }

    private static List<SourceView> sources(List<Edition> editions) {
        return editions.stream()
                .sorted(Comparator.comparingInt(e -> sourceOrder(e.source())))
                .map(e -> new SourceView(e.source(), e.surveyYear(), e.dollarMonth()))
                .toList();
    }

    private static int sourceOrder(String source) {
        int i = SOURCE_ORDER.indexOf(source);
        return i < 0 ? SOURCE_ORDER.size() : i;
    }

    /** The newest edition loaded in the last 30 days (exactly 30 included), else null. */
    private NoticeView notice(List<Edition> editions) {
        Instant since = clock.instant().minus(NOTICE_DAYS);
        return editions.stream()
                .filter(e -> !e.loadedAt().isBefore(since))
                .max(Comparator.comparing(Edition::loadedAt))
                .map(e -> new NoticeView(e.source(), e.surveyYear(), e.loadedAt()))
                .orElse(null);
    }
}
