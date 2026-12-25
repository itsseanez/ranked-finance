package com.rankedfinance.peers;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NetWorthCounting;
import com.rankedfinance.categories.MonthlyTotalsRepository;
import com.rankedfinance.categories.MonthlyTotalsRepository.MonthTotal;
import com.rankedfinance.households.ComparisonSettings;
import com.rankedfinance.households.GrossIncome;
import com.rankedfinance.households.HouseholdComparison;
import com.rankedfinance.networth.NetWorthResponse;
import com.rankedfinance.networth.NetWorthService;
import com.rankedfinance.peers.PeerRepository.Cuts;
import com.rankedfinance.peers.PeerRepository.Edition;
import com.rankedfinance.peers.PeersResponse.AssetRowView;
import com.rankedfinance.peers.PeersResponse.AssetsView;
import com.rankedfinance.peers.PeersResponse.DebtRowView;
import com.rankedfinance.peers.PeersResponse.DebtsView;
import com.rankedfinance.peers.PeersResponse.DepthStepView;
import com.rankedfinance.peers.PeersResponse.GroupView;
import com.rankedfinance.peers.PeersResponse.NoticeView;
import com.rankedfinance.peers.PeersResponse.PeerStandingView;
import com.rankedfinance.peers.PeersResponse.PercentileCardView;
import com.rankedfinance.peers.PeersResponse.RankDepthView;
import com.rankedfinance.peers.PeersResponse.RankShareView;
import com.rankedfinance.peers.PeersResponse.RankSharesView;
import com.rankedfinance.peers.PeersResponse.RatiosView;
import com.rankedfinance.peers.PeersResponse.SavedView;
import com.rankedfinance.peers.PeersResponse.SavingsDepthView;
import com.rankedfinance.peers.PeersResponse.SourceView;
import com.rankedfinance.peers.PeersResponse.SpendingRowView;
import com.rankedfinance.peers.PeersResponse.SpendingView;
import com.rankedfinance.ranks.Rank;
import com.rankedfinance.ranks.RankFactsRepository;
import com.rankedfinance.user.AboutYou;
import com.rankedfinance.user.AboutYouService;
import com.rankedfinance.user.HouseholdRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.stereotype.Service;

/**
 * Builds {@code GET /api/v1/peers}: the household's comparison group, its SCF rank shares, its SIPP
 * net worth and CPS income cards, and (5C-2) its CE spending and SCF debt, asset, and saved
 * comparisons. It reads the household's numbers through the other features' public APIs (net worth,
 * monthly totals, the rank facts' oldest transaction), all of them the household's shared accounts
 * only, so everyone in the household gets the same answer. It never changes a rank.
 */
@Service
class PeerService {

    /** How long the data update line shows after an edition is loaded. */
    static final Duration NOTICE_DAYS = Duration.ofDays(30);

    /** The surveys' cut points are U.S. dollars; nothing else is compared, never converted 1:1. */
    private static final String DOLLARS = "USD";

    // The order the sources line names them in.
    private static final String CE = "CE";
    private static final List<String> SOURCE_ORDER = List.of("SCF", "SIPP", "CPS", CE);

    /** The item key {@link PeerRepository#itemShares} gives a whole-household share. */
    private static final String WHOLE_GROUP = "";

    /** The payment ratio lenders treat as stretched, in percent. */
    private static final BigDecimal OVER_40 = new BigDecimal("40");

    private final PeerRepository peers;
    private final HouseholdComparison comparison;
    private final AboutYouService aboutYou;
    private final HouseholdRepository households;
    private final NetWorthService netWorth;
    private final MonthlyTotalsRepository monthlyTotals;
    private final RankFactsRepository rankFacts;
    private final AccountRepository accounts;
    private final Clock clock;

    PeerService(
            PeerRepository peers,
            HouseholdComparison comparison,
            AboutYouService aboutYou,
            HouseholdRepository households,
            NetWorthService netWorth,
            MonthlyTotalsRepository monthlyTotals,
            RankFactsRepository rankFacts,
            AccountRepository accounts,
            Clock clock) {
        this.peers = peers;
        this.comparison = comparison;
        this.aboutYou = aboutYou;
        this.households = households;
        this.netWorth = netWorth;
        this.monthlyTotals = monthlyTotals;
        this.rankFacts = rankFacts;
        this.accounts = accounts;
        this.clock = clock;
    }

    /**
     * The household's comparison. {@code viewerId} only lets the net worth read run as someone; its
     * total counts shared accounts whoever asks. Every household input is read once: the shared
     * accounts, the oldest transaction, one monthly-totals read for the comparison window, the
     * home-ownership answer, and the income before tax.
     */
    PeersResponse peers(UUID householdId, UUID viewerId) {
        ComparisonSettings settings = comparison.of(householdId);
        // "Today" and the age come from the household's date, not the server's.
        LocalDate today = LocalDate.now(clock.withZone(households.timeZone(householdId)));
        String home = households.homeCurrency(householdId);
        List<Account> shared = accounts.findShared(householdId);
        Map<String, BigDecimal> debts = PeerDebts.household(shared, home, today);
        PeerAssets.Household assets =
                PeerAssets.household(shared, home, today, households.ownsNoHome(householdId));
        // With no counted shared account the zeros are absence of data, not "no debt" or "none
        // yet", so nothing about the household stands against the group (as with net worth).
        boolean anyCounted =
                shared.stream()
                        .anyMatch(
                                a ->
                                        a.balance() != null
                                                && NetWorthCounting.counted(a, home, today));

        if (!"US".equals(settings.country())) {
            return new PeersResponse(
                    true,
                    false,
                    null,
                    null,
                    null,
                    null,
                    null,
                    List.of(),
                    null,
                    null,
                    debtsView(null, debts, null, null, false),
                    assetsView(null, assets, false),
                    null);
        }
        List<Edition> editions = peers.editions();
        AboutYou ref =
                settings.referenceUserId() == null
                        ? AboutYou.EMPTY
                        : aboutYou.forUser(settings.referenceUserId());
        PeerGroup requested = PeerGroups.requested(ref, settings.couple(), today.getYear());

        PercentileCardView netWorthCard = null;
        PercentileCardView incomeCard = null;
        SpendingView spending = null;
        SavedView saved = null;
        DebtsView debtsView;
        AssetsView assetsView;
        if (DOLLARS.equals(home)) {
            // The comparison window: the last 12 complete months (3 to 11 are annualized, under 3
            // is empty), read once for income, spending, saved, and debt payments.
            YearMonth lastComplete = YearMonth.from(today).minusMonths(1);
            Optional<YearMonth> firstDataMonth =
                    rankFacts.earliestTransaction(householdId).map(YearMonth::from);
            List<YearMonth> window =
                    firstDataMonth
                            .map(first -> PeerMonths.window(first, lastComplete))
                            .orElse(List.of());
            Map<YearMonth, List<MonthTotal>> totals =
                    window.isEmpty()
                            ? Map.of()
                            : monthlyTotals.forMonths(
                                    householdId, window.getFirst(), window.getLast());

            netWorthCard =
                    householdNetWorth(householdId, viewerId)
                            .flatMap(value -> card(requested, PeerGroups.NET_WORTH, value, null))
                            .orElse(null);
            incomeCard =
                    firstDataMonth
                            .flatMap(first -> PeerIncome.annual(totals, first, lastComplete))
                            .flatMap(
                                    income ->
                                            card(
                                                    requested,
                                                    PeerGroups.INCOME,
                                                    income.amount(),
                                                    income.months()))
                            .orElse(null);
            if (!window.isEmpty()) {
                spending = spending(requested, totals, window, editions);
                saved = saved(requested, totals, window);
            }
            // The debt group needs total-debt cut points as well as holder shares: without a total
            // a zero couldn't read "none", and the section would describe only the group.
            Found debtGroup =
                    first(
                            requested,
                            PeerGroups.DEBT_HOLDER_SHARE,
                            g ->
                                    peers.cuts(PeerGroups.DEBT_TOTAL, g).isPresent()
                                            ? peers.itemShares(PeerGroups.DEBT_HOLDER_SHARE, g)
                                            : Map.of());
            BigDecimal annualPayments = PeerRatios.annualPayments(totals, window);
            debtsView =
                    debtsView(
                            requested,
                            debts,
                            debtGroup,
                            anyCounted
                                    ? ratios(
                                            debtGroup == null ? null : debtGroup.group(),
                                            debts,
                                            annualPayments,
                                            comparison.grossIncome(householdId))
                                    : null,
                            anyCounted);
            assetsView = assetsView(requested, assets, anyCounted);
        } else {
            debtsView = debtsView(null, debts, null, null, false);
            assetsView = assetsView(null, assets, false);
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
                notice(editions),
                spending,
                debtsView,
                assetsView,
                saved);
    }

    /**
     * The spending section from one group: the first in the chain with any CE average. A group
     * without a figure for one comparison group (rent, among renters only, may be missing) puts
     * that spending in "not compared" rather than borrowing another group's figure.
     */
    private SpendingView spending(
            PeerGroup requested,
            Map<YearMonth, List<MonthTotal>> totals,
            List<YearMonth> window,
            List<Edition> editions) {
        Optional<Edition> ce = editions.stream().filter(e -> e.source().equals(CE)).findFirst();
        if (ce.isEmpty()) {
            // Every number names its survey; without the CE edition there is nothing to name.
            return null;
        }
        Found found =
                first(
                        requested,
                        PeerGroups.SPENDING_MEAN,
                        g -> peers.itemValues(PeerGroups.SPENDING_MEAN, g));
        if (found == null) {
            return null;
        }
        PeerGroup group = found.group();
        Map<String, BigDecimal> averages = found.rows();
        PeerSpending.Household mine = PeerSpending.household(totals, window, averages.keySet());
        List<String> order = List.copyOf(PeerSpending.GROUPS.keySet());
        List<SpendingRowView> rows =
                mine.monthlyByGroup().entrySet().stream()
                        .sorted(
                                Comparator.<Map.Entry<String, BigDecimal>, BigDecimal>comparing(
                                                Map.Entry::getValue, Comparator.reverseOrder())
                                        .thenComparing(e -> order.indexOf(e.getKey())))
                        .map(
                                e ->
                                        new SpendingRowView(
                                                e.getKey(),
                                                money(e.getValue()),
                                                money(averages.get(e.getKey()))))
                        .toList();
        PeerSpending.Totals compared = PeerSpending.comparedTotal(mine.monthlyByGroup(), averages);
        return new SpendingView(
                view(group, !group.equals(requested)),
                mine.months(),
                rows,
                money(compared.mine()),
                money(compared.average()),
                money(mine.notComparedMonthly()),
                mine.notComparedCategories(),
                CE,
                ce.get().surveyYear());
    }

    /**
     * Spent less than brought in, against the first group in the chain with the SCF share; null
     * when there is no share or no clear answer.
     */
    private SavedView saved(
            PeerGroup requested, Map<YearMonth, List<MonthTotal>> totals, List<YearMonth> window) {
        Found found =
                first(
                        requested,
                        PeerGroups.SAVED_SHARE,
                        g -> peers.itemShares(PeerGroups.SAVED_SHARE, g));
        BigDecimal share = found == null ? null : found.rows().get(WHOLE_GROUP);
        // No clear yes or no (an exact tie, or no income and no spending): no row at all.
        Optional<Boolean> spentLess = PeerSaved.spentLess(totals, window);
        if (share == null || spentLess.isEmpty()) {
            return null;
        }
        return new SavedView(
                view(found.group(), !found.group().equals(requested)),
                spentLess.get(),
                share.toPlainString(),
                window.size());
    }

    /**
     * The debt rows. With no {@code found} group (Canada, another home currency, or no SCF rows)
     * only the household's own amounts are filled. Every peer figure comes from that one group (the
     * first with holder shares and total-debt cut points), whose holder shares {@code found}
     * already carries. Without {@code standable} (no counted shared account) the total has no
     * standing; the group's shares and medians still show.
     */
    private DebtsView debtsView(
            PeerGroup requested,
            Map<String, BigDecimal> mine,
            Found found,
            RatiosView ratios,
            boolean standable) {
        PeerGroup group = found == null ? null : found.group();
        BigDecimal total = BigDecimal.ZERO.setScale(2);
        for (BigDecimal amount : mine.values()) {
            total = total.add(amount);
        }
        Map<String, BigDecimal> holderShares = found == null ? Map.of() : found.rows();
        Map<String, BigDecimal> holderMedians =
                group == null ? Map.of() : peers.itemValues(PeerGroups.DEBT_HOLDER_MEDIAN, group);
        List<DebtRowView> rows = new ArrayList<>();
        for (var row : mine.entrySet()) {
            BigDecimal share = holderShares.get(row.getKey());
            BigDecimal median = holderMedians.get(row.getKey());
            rows.add(
                    new DebtRowView(
                            row.getKey(),
                            money(row.getValue()),
                            share == null ? null : share.toPlainString(),
                            median == null ? null : money(median)));
        }
        BigDecimal householdTotal = total;
        PeerStandingView totalStanding =
                group == null || !standable
                        ? null
                        : peers.cuts(PeerGroups.DEBT_TOTAL, group)
                                .map(c -> lowerIsBetter(c, householdTotal))
                                .orElse(null);
        return new DebtsView(
                group == null ? null : view(group, !group.equals(requested)),
                List.copyOf(rows),
                money(total),
                totalStanding,
                ratios);
    }

    /** The ratio rows; null until someone has entered an income before tax above zero. */
    private RatiosView ratios(
            PeerGroup group,
            Map<String, BigDecimal> debts,
            BigDecimal annualPayments,
            GrossIncome income) {
        BigDecimal totalDebt = BigDecimal.ZERO;
        for (BigDecimal amount : debts.values()) {
            totalDebt = totalDebt.add(amount);
        }
        Optional<PeerRatios.Ratios> found =
                PeerRatios.of(totalDebt, annualPayments, income.total());
        if (found.isEmpty()) {
            return null;
        }
        PeerRatios.Ratios r = found.get();
        PeerStandingView dti =
                group == null
                        ? null
                        : peers.cuts(PeerGroups.DEBT_TO_INCOME, group)
                                .map(c -> lowerIsBetter(c, r.debtToIncomePercent()))
                                .orElse(null);
        PeerStandingView pti = null;
        String over40Share = null;
        Integer over40Position = null;
        if (r.paymentToIncomePercent() != null && group != null) {
            Optional<Cuts> ptiCuts = peers.cuts(PeerGroups.PAYMENT_TO_INCOME, group);
            pti = ptiCuts.map(c -> lowerIsBetter(c, r.paymentToIncomePercent())).orElse(null);
            over40Position =
                    ptiCuts.map(c -> PeerPercentiles.standing(c.p1to99(), OVER_40)).orElse(null);
            BigDecimal share =
                    peers.itemShares(PeerGroups.PAYMENT_OVER_40_SHARE, group).get(WHOLE_GROUP);
            over40Share = share == null ? null : share.toPlainString();
        }
        return new RatiosView(
                r.debtToIncomePercent().toPlainString(),
                dti,
                r.paymentToIncomePercent() == null
                        ? null
                        : r.paymentToIncomePercent().toPlainString(),
                pti,
                r.over40(),
                over40Share,
                over40Position,
                income.includedNames(),
                income.missingNames());
    }

    /**
     * The asset rows. {@code requested} null means no peer figures (Canada or another home
     * currency); otherwise the group is the first in the chain with asset cut points. Cash,
     * retirement, and investments are cut over the same households, so cash stands for "any asset
     * row". Without {@code standable} (no counted shared account) no row has a standing; the
     * home-ownership share still shows.
     */
    private AssetsView assetsView(
            PeerGroup requested, PeerAssets.Household mine, boolean standable) {
        PeerGroup group = null;
        Map<String, Cuts> cuts = new HashMap<>();
        if (requested != null) {
            for (PeerGroup g : PeerGroups.chain(requested, PeerGroups.ASSET)) {
                Optional<Cuts> cash = peers.cuts(PeerGroups.ASSET, PeerAssets.CASH, g);
                if (cash.isPresent()) {
                    group = g;
                    cuts.put(PeerAssets.CASH, cash.get());
                    break;
                }
            }
        }
        List<AssetRowView> rows = new ArrayList<>();
        for (var row : mine.amounts().entrySet()) {
            String item = row.getKey();
            PeerStandingView standing = null;
            if (group != null && standable) {
                PeerGroup g = group;
                Cuts c =
                        cuts.computeIfAbsent(
                                item, key -> peers.cuts(PeerGroups.ASSET, key, g).orElse(null));
                standing = c == null ? null : higherIsBetter(c, row.getValue());
            }
            rows.add(
                    new AssetRowView(
                            item,
                            money(row.getValue()),
                            standing,
                            item.equals(PeerAssets.HOME_EQUITY)));
        }
        BigDecimal ownership =
                group == null
                        ? null
                        : peers.itemShares(PeerGroups.HOME_OWNERSHIP, group).get(WHOLE_GROUP);
        return new AssetsView(
                group == null ? null : view(group, !group.equals(requested)),
                List.copyOf(rows),
                mine.ownsHome(),
                ownership == null ? null : ownership.toPlainString(),
                mine.notComparedKinds());
    }

    /** A section's group and the rows its lead lookup found there. */
    private record Found(PeerGroup group, Map<String, BigDecimal> rows) {}

    /**
     * The first group in the metric's chain whose lookup has rows, with those rows; null when no
     * group has any. {@code Function} is a one-method interface, so a lambda like {@code g ->
     * peers.itemValues(...)} can be passed, as a callback would be in JavaScript.
     */
    private static Found first(
            PeerGroup requested,
            String metric,
            Function<PeerGroup, Map<String, BigDecimal>> lookup) {
        for (PeerGroup g : PeerGroups.chain(requested, metric)) {
            Map<String, BigDecimal> rows = lookup.apply(g);
            if (!rows.isEmpty()) {
                return new Found(g, rows);
            }
        }
        return null;
    }

    private static PeerStandingView lowerIsBetter(Cuts cuts, BigDecimal value) {
        PeerStanding s = PeerStanding.lowerIsBetter(cuts.p1to99(), value);
        return new PeerStandingView(
                s.kind(),
                s.percent(),
                money(cuts.median()),
                money(cuts.low()),
                money(cuts.high()),
                cutStrings(cuts));
    }

    private static PeerStandingView higherIsBetter(Cuts cuts, BigDecimal value) {
        PeerStanding s = PeerStanding.higherIsBetter(cuts.p1to99(), value);
        return new PeerStandingView(
                s.kind(),
                s.percent(),
                money(cuts.median()),
                money(cuts.low()),
                money(cuts.high()),
                cutStrings(cuts));
    }

    /** The p1 to p99 cut points as decimal strings with cents, p1 first. */
    private static List<String> cutStrings(Cuts cuts) {
        return cuts.p1to99().stream().map(PeerService::money).toList();
    }

    /** Money (or a percent) as a decimal string with cents, such as {@code "1840.00"}. */
    private static String money(BigDecimal amount) {
        return amount.setScale(2, RoundingMode.HALF_EVEN).toPlainString();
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

    /**
     * Ranks that have a depth curve. They are the ranks the shares pipeline writes depth rows for.
     */
    private static final List<Rank> DEPTH_RANKS =
            List.of(Rank.GOLD, Rank.DIAMOND, Rank.MASTER, Rank.GRANDMASTER, Rank.LEGEND);

    /**
     * Each rank's share from the first group in the chain with at least {@link
     * PeerFloor#MIN_HOUSEHOLDS} survey households behind it, and each depth rank's steps, each from
     * the first group with that many at the step. The view's group is the first group with any
     * shares at all.
     */
    private RankSharesView rankShares(PeerGroup requested) {
        List<PeerGroup> chain = PeerGroups.chain(requested, PeerGroups.RANK_SHARE);
        // Each group's shares are read at most once.
        Map<PeerGroup, Map<Rank, PeerRepository.RankShare>> sharesByGroup = new HashMap<>();
        Function<PeerGroup, Map<Rank, PeerRepository.RankShare>> sharesOf =
                g -> sharesByGroup.computeIfAbsent(g, peers::shares);

        Optional<PeerGroup> first =
                chain.stream().filter(g -> !sharesOf.apply(g).isEmpty()).findFirst();
        GroupView viewGroup = first.map(g -> view(g, !g.equals(requested))).orElse(null);

        List<RankShareView> shareViews = new ArrayList<>();
        for (Rank rank : Rank.values()) {
            PeerFloor.firstSupported(
                            chain,
                            g ->
                                    Optional.ofNullable(sharesOf.apply(g).get(rank))
                                            .filter(s -> PeerFloor.supported(s.households())))
                    .ifPresent(
                            picked ->
                                    shareViews.add(
                                            new RankShareView(
                                                    rank.key(),
                                                    picked.value().share().toPlainString(),
                                                    first.get().equals(picked.group())
                                                            ? null
                                                            : view(
                                                                    picked.group(),
                                                                    !picked.group()
                                                                            .equals(requested)),
                                                    picked.value().households())));
        }

        List<RankDepthView> depthViews = new ArrayList<>();
        for (Rank rank : DEPTH_RANKS) {
            List<PeerFloor.Picked<PeerRepository.DepthStep>> steps =
                    PeerFloor.supportedSteps(chain, g -> peers.depth(g, rank));
            if (steps.isEmpty()) {
                continue;
            }
            PeerGroup lowest = steps.getFirst().group();
            depthViews.add(
                    new RankDepthView(
                            rank.key(),
                            view(lowest, !lowest.equals(requested)),
                            steps.stream().map(s -> depthStep(s, lowest, requested)).toList()));
        }

        List<SavingsDepthView> savingsViews = savings(chain, requested);

        if (shareViews.isEmpty() && depthViews.isEmpty()) {
            return null;
        }
        if (viewGroup == null) {
            viewGroup = depthViews.get(0).group();
        }
        return new RankSharesView(
                viewGroup,
                shareViews,
                depthViews.isEmpty() ? null : depthViews,
                savingsViews.isEmpty() ? null : savingsViews);
    }

    /** Every savings curve some group in the chain supports, each step chosen like a rank's. */
    private List<SavingsDepthView> savings(List<PeerGroup> chain, PeerGroup requested) {
        // Each group's curves come in one query.
        Map<PeerGroup, Map<PeerRepository.SavingsCurve, List<PeerRepository.DepthStep>>> byGroup =
                new LinkedHashMap<>();
        chain.forEach(g -> byGroup.put(g, peers.savings(g)));
        Set<PeerRepository.SavingsCurve> curves = new LinkedHashSet<>();
        byGroup.values().forEach(found -> curves.addAll(found.keySet()));

        List<SavingsDepthView> views = new ArrayList<>();
        for (PeerRepository.SavingsCurve curve : curves) {
            List<PeerFloor.Picked<PeerRepository.DepthStep>> steps =
                    PeerFloor.supportedSteps(
                            chain, g -> byGroup.get(g).getOrDefault(curve, List.of()));
            if (steps.isEmpty()) {
                continue;
            }
            PeerGroup lowest = steps.getFirst().group();
            views.add(
                    new SavingsDepthView(
                            curve.rank().key(),
                            curve.unit(),
                            view(lowest, !lowest.equals(requested)),
                            steps.stream().map(s -> depthStep(s, lowest, requested)).toList()));
        }
        return views;
    }

    /** A depth step, naming its group only when it isn't the rank's (its lowest step's). */
    private static DepthStepView depthStep(
            PeerFloor.Picked<PeerRepository.DepthStep> picked,
            PeerGroup rankGroup,
            PeerGroup requested) {
        PeerGroup g = picked.group();
        return new DepthStepView(
                picked.value().value(),
                picked.value().share().toPlainString(),
                g.equals(rankGroup) ? null : view(g, !g.equals(requested)));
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
                                money(cuts.low()),
                                money(cuts.high()),
                                money(value),
                                DOLLARS,
                                cuts.source(),
                                cuts.surveyYear(),
                                monthsUsed,
                                cutStrings(cuts)));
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
