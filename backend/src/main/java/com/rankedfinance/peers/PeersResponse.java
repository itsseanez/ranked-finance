package com.rankedfinance.peers;

import io.swagger.v3.oas.annotations.media.Schema;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;

/**
 * How the household compares (spec, The Ranks page): the same for everyone in it. It names groups
 * and the reference person, never that person's birth year, sex, or living situation. Money and
 * shares are decimal strings (ADR 0017).
 *
 * @param usOnly true for a Canadian household: the comparison data covers the U.S. only, so
 *     everything else is null or empty
 * @param aboutYouMissing true when no admin or member has given a birth year, so the household is
 *     compared with all U.S. households; kept for v1 clients, the app no longer reads it
 * @param referenceName the display name of the person whose About you decides the group (the oldest
 *     admin or member with a birth year), for "Couples, 35–44 · based on Alex"; null when there is
 *     none
 * @param requested the group the reference person's About you implies ({@code fellBack} is always
 *     false here); each section names the group it actually used
 * @param rankShares the share of the group that has reached each rank (SCF), Bronze up
 * @param netWorth the net worth card (SIPP); null with no counted account, or when the home
 *     currency isn't U.S. dollars (the cut points are dollars, never converted 1:1)
 * @param income the income after tax card (CPS); null under 3 complete months of history, or when
 *     the home currency isn't U.S. dollars
 * @param sources every survey edition loaded: SCF, SIPP, then CPS
 * @param notice the newest edition loaded in the last 30 days, for the data update line; else null
 * @param spending the household's monthly spending per comparison group against the group's CE
 *     averages (last 12 complete months, shared accounts); null in Canada, without a U.S. dollar
 *     home currency, under 3 complete months, or with no CE figures
 * @param debts today's debts by type against the group (SCF); in Canada or without a U.S. dollar
 *     home currency it still carries the household's own amounts, with every peer field null
 * @param assets today's savings and assets by row against the group (SCF); the same Canada and
 *     currency rule as {@code debts}
 * @param saved whether the household spent less than it brought in over the last 12 complete
 *     months, with the share of the group that did (SCF); null when {@code spending} would be, or
 *     with no SCF figure
 */
public record PeersResponse(
        boolean usOnly,
        boolean aboutYouMissing,
        String referenceName,
        GroupView requested,
        RankSharesView rankShares,
        PercentileCardView netWorth,
        PercentileCardView income,
        List<SourceView> sources,
        NoticeView notice,
        SpendingView spending,
        DebtsView debts,
        AssetsView assets,
        SavedView saved) {

    /**
     * A comparison group.
     *
     * @param fellBack true when this group was used because the requested one has too few survey
     *     households for this figure
     */
    public record GroupView(String ageBand, String householdType, String unit, boolean fellBack) {}

    /**
     * The rank shares and the group they come from.
     *
     * @param group the first group in the fallback chain that has any rank shares, before the
     *     survey-size floor; a share from another group names it
     * @param shares one share per rank some group in the chain supports, lowest rank first
     * @param depth the share holding the rank with at least each step saved, for the ranks that
     *     have a depth curve (Gold, Diamond, Master, Grandmaster, Legend); null when none has a
     *     supported step
     * @param savings among households at each rank or lower, the share with at least each step
     *     saved; null when none has a supported step
     */
    public record RankSharesView(
            GroupView group,
            List<RankShareView> shares,
            List<RankDepthView> depth,
            List<SavingsDepthView> savings) {}

    /**
     * One rank's share, such as {@code "0.21867"}: the fraction of the group meeting every rank up
     * to and including it.
     *
     * @param group the group the share comes from when it isn't the view's group, because that one
     *     has too few survey households for this rank (with {@code fellBack} set against the
     *     requested group); null when it is the view's group
     * @param households the unweighted survey households behind the share; null when unknown
     */
    public record RankShareView(String rank, String share, GroupView group, Integer households) {}

    /**
     * One rank's depth curve: how the share meeting the rank shrinks as the savings it needs grow.
     *
     * @param group the group the lowest step comes from; a step from another group names it
     * @param steps the supported steps, lowest first, each from the first group in the fallback
     *     chain with enough survey households at that step
     */
    public record RankDepthView(String rank, GroupView group, List<DepthStepView> steps) {}

    /**
     * How many of the households at a rank or lower have saved a given amount, for a household
     * about to fall to that rank (six years saved, but an emergency fund short of Gold). Each
     * step's share is of those households, not of the whole group.
     *
     * @param rank the highest rank the counted households hold, {@code iron} to {@code grandmaster}
     * @param unit what a step counts: {@code months} (Gold's measure, cash) or {@code years} (the
     *     one Diamond to Legend use) of the household's own expenses
     * @param group the group the lowest step comes from; a step from another group names it
     * @param steps the supported steps, lowest first, chosen like {@link RankDepthView}'s
     */
    public record SavingsDepthView(
            String rank, String unit, GroupView group, List<DepthStepView> steps) {}

    /**
     * One step of a depth curve.
     *
     * @param value whole months of the household's own expenses saved (Gold), or whole years
     *     (Diamond, Master, Grandmaster, Legend); a savings curve names its unit
     * @param share the fraction of the group that holds the rank and has saved at least {@code
     *     value}, such as {@code "0.08400"}
     * @param group the group the step comes from when it isn't the rank's group (with {@code
     *     fellBack} set against the requested group); null when it is the rank's group
     */
    public record DepthStepView(int value, String share, GroupView group) {}

    /**
     * A "where you stand" card.
     *
     * @param percentile 0 to 99: the highest percentile whose cut point is at or below the
     *     household's value; 0 when below the first
     * @param median the group's median (the p50 cut point), for the track's marker
     * @param low the group's p10 cut point
     * @param high the group's p90 cut point
     * @param mine the household's value the percentile was computed from
     * @param currency the household's home currency, always {@code USD} when a card is shown
     * @param monthsUsed the complete months the income was read from (3 to 12); null for net worth
     * @param cuts the group's p1 to p99 cut points in order (index 0 is p1), in the same unit as
     *     {@code median}, for drawing the group's distribution
     */
    public record PercentileCardView(
            GroupView group,
            int percentile,
            String median,
            String low,
            String high,
            String mine,
            String currency,
            String source,
            int surveyYear,
            Integer monthsUsed,
            List<String> cuts) {}

    /**
     * One survey edition.
     *
     * @param dollarMonth the month its dollars are adjusted to; null only for a source with no
     *     dollar figures (all shares or ratios)
     */
    public record SourceView(String source, int surveyYear, LocalDate dollarMonth) {}

    /** A survey edition that changed recently: "Comparison data updated to the 2026 SIPP." */
    public record NoticeView(String source, int surveyYear, Instant loadedAt) {}

    /**
     * Spending vs the group's averages ("average households like yours").
     *
     * @param monthsUsed the complete months averaged over (3 to 12)
     * @param rows one per compared group, the household's largest first
     * @param comparedMine the household's monthly total over the compared groups
     * @param comparedAverage the group's monthly total over the same groups
     * @param notComparedMine the household's monthly spending with no peer figure
     * @param notComparedCategories the category keys behind it, largest first
     * @param source always {@code CE}
     */
    // @Schema names the type in the OpenAPI spec: the reports package also has a SpendingView, and
    // without a distinct name the generated TypeScript gave this field the report's shape.
    @Schema(name = "PeerSpendingView")
    public record SpendingView(
            GroupView group,
            int monthsUsed,
            List<SpendingRowView> rows,
            String comparedMine,
            String comparedAverage,
            String notComparedMine,
            List<String> notComparedCategories,
            String source,
            int surveyYear) {}

    /**
     * One comparison group's monthly spending.
     *
     * @param item the comparison group key, such as {@code groceries}
     * @param mine the household's monthly average, never negative
     * @param average the group's monthly average
     */
    public record SpendingRowView(String item, String mine, String average) {}

    /**
     * Debts vs the group.
     *
     * @param group null when no peer figures apply (Canada, another home currency, or no rows)
     * @param rows card, auto, student, mortgage, and other, in that order
     * @param total the household's total debt today
     * @param totalStanding the total against the group's cut points over all households; null when
     *     there are none
     * @param ratios debt-to-income and debt payments to income; null until someone enters their
     *     income before tax (or when no peer figures apply)
     */
    public record DebtsView(
            GroupView group,
            List<DebtRowView> rows,
            String total,
            PeerStandingView totalStanding,
            RatiosView ratios) {}

    /**
     * One debt type.
     *
     * @param mine the household's balance today (a card paid in full counts as 0.00)
     * @param holderShare the share of the group with this debt; null without peer figures
     * @param holderMedian the typical balance among those who have it; null when the group has too
     *     few holders, or without peer figures
     */
    public record DebtRowView(String item, String mine, String holderShare, String holderMedian) {}

    /**
     * Where a value stands against the group's cut points.
     *
     * @param kind {@code none} (zero, "like X% of …"), {@code less}, or {@code more}
     * @param percent 1 to 99
     * @param median the group's p50 cut point: dollars, or a percent for the ratios
     * @param low the group's p10 cut point, in the same unit as {@code median}
     * @param high the group's p90 cut point, in the same unit as {@code median}
     * @param cuts the group's p1 to p99 cut points in order (index 0 is p1), in the same unit as
     *     {@code median}, for drawing the group's distribution
     */
    public record PeerStandingView(
            String kind, int percent, String median, String low, String high, List<String> cuts) {}

    /**
     * Ratios against the household's income before tax, in percent.
     *
     * @param debtToIncome null when the group has no cut points
     * @param paymentToIncomePercent null under 3 complete months
     * @param paymentToIncome null under 3 complete months or without cut points
     * @param over40 whether payments are over 40% of income; null under 3 complete months
     * @param over40Share the share of the group whose payments are; null under 3 complete months or
     *     without the figure
     * @param over40Position where 40% of income falls among the group's payment ratios: the
     *     percentile (0 to 99) whose cut point is at or below 40%; null with no payments standing
     * @param includedNames whose income is included ("Based on Alex's income")
     * @param missingNames admins and members who haven't entered theirs
     */
    public record RatiosView(
            String debtToIncomePercent,
            PeerStandingView debtToIncome,
            String paymentToIncomePercent,
            PeerStandingView paymentToIncome,
            Boolean over40,
            String over40Share,
            Integer over40Position,
            List<String> includedNames,
            List<String> missingNames) {}

    /**
     * Savings and assets vs the group.
     *
     * @param group null when no peer figures apply
     * @param rows cash, retirement, investments, then home equity for a household with a primary
     *     residence
     * @param ownsHome true with a primary residence, false when the household said it owns no home,
     *     null when unknown
     * @param homeOwnershipShare the share of the group who own their home; null without peer
     *     figures
     * @param notComparedKinds account kinds with a balance that fit no row, such as {@code crypto}
     */
    public record AssetsView(
            GroupView group,
            List<AssetRowView> rows,
            Boolean ownsHome,
            String homeOwnershipShare,
            List<String> notComparedKinds) {}

    /**
     * One asset row.
     *
     * @param mine the household's amount today; home equity may be negative
     * @param standing against the group's cut points over all households (owners only for home
     *     equity); null without peer figures
     * @param ownersOnly true for home equity, whose cut points are among owners
     */
    public record AssetRowView(
            String item, String mine, PeerStandingView standing, boolean ownersOnly) {}

    /**
     * "You spent less than you brought in. So did 58% of …"
     *
     * @param share the share of the group whose spending was less than its income
     * @param monthsUsed the complete months read (3 to 12)
     */
    public record SavedView(GroupView group, boolean spentLess, String share, int monthsUsed) {}
}
