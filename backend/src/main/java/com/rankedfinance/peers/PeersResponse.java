package com.rankedfinance.peers;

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
        NoticeView notice) {

    /**
     * A comparison group.
     *
     * @param fellBack true when this group was used because the requested one has too few survey
     *     households for this figure
     */
    public record GroupView(String ageBand, String householdType, String unit, boolean fellBack) {}

    /** The rank shares and the group they come from. */
    public record RankSharesView(GroupView group, List<RankShareView> shares) {}

    /**
     * One rank's share, such as {@code "0.21867"}: the fraction of the group meeting every rank up
     * to and including it.
     */
    public record RankShareView(String rank, String share) {}

    /**
     * A "where you stand" card.
     *
     * @param percentile 0 to 99: the highest percentile whose cut point is at or below the
     *     household's value; 0 when below the first
     * @param median the group's median (the p50 cut point), for the track's marker
     * @param currency the household's home currency, always {@code USD} when a card is shown
     * @param monthsUsed the complete months the income was read from (3 to 12); null for net worth
     */
    public record PercentileCardView(
            GroupView group,
            int percentile,
            String median,
            String currency,
            String source,
            int surveyYear,
            Integer monthsUsed) {}

    /**
     * One survey edition.
     *
     * @param dollarMonth the month its dollars are adjusted to; null only for a source with no
     *     dollar figures (all shares or ratios)
     */
    public record SourceView(String source, int surveyYear, LocalDate dollarMonth) {}

    /** A survey edition that changed recently: "Comparison data updated to the 2026 SIPP." */
    public record NoticeView(String source, int surveyYear, Instant loadedAt) {}
}
