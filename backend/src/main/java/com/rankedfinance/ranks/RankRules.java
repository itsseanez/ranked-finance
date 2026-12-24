package com.rankedfinance.ranks;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.Map;
import java.util.OptionalInt;
import java.util.Set;

/**
 * An immutable, typed view of the {@code rank_definitions} table. Nothing here is a constant in
 * code: every threshold, share, multiple, and day count was read from the table.
 */
public final class RankRules {

    /** One table row: the per-rank numbers plus its rank-specific parameters. */
    record Definition(
            String name,
            int graceDays,
            int clearDays,
            Measure measure,
            Integer windowDays,
            Map<String, String> params) {}

    private final Map<Rank, Definition> definitions;
    private final BigDecimal emergencyFund;
    private final BigDecimal maxApr;
    private final int spendingMonths;
    private final int averageMonths;
    private final int minMonths;
    private final BigDecimal coverBelowApr;
    private final BigDecimal annualGrowth;
    private final BigDecimal preTaxDiscount;
    private final OptionalInt sharedWindowDays;

    /** The ranks that count invested assets against a multiple of yearly spending. */
    static final Set<Rank> SCALED_TO_SPENDING =
            Collections.unmodifiableSet(
                    EnumSet.of(Rank.DIAMOND, Rank.MASTER, Rank.GRANDMASTER, Rank.LEGEND));

    /**
     * Fails loudly, with a fixed message, when a rank or a parameter is missing, a rank's timing
     * policy is unusable (such as no grace days), or the ranks scaled to spending average over
     * different windows.
     */
    RankRules(Map<Rank, Definition> rows) {
        for (Rank rank : Rank.values()) {
            if (!rows.containsKey(rank)) {
                throw incomplete();
            }
            checkPolicy(rank, rows.get(rank));
        }
        this.definitions = new EnumMap<>(rows);
        this.emergencyFund = decimal(Rank.BRONZE, "emergencyFund");
        this.maxApr = decimal(Rank.SILVER, "maxApr");
        this.spendingMonths = integer(Rank.GOLD, "spendingMonths");
        this.averageMonths = integer(Rank.GOLD, "averageMonths");
        this.minMonths = integer(Rank.GOLD, "minMonths");
        this.coverBelowApr = decimal(Rank.PLATINUM, "coverBelowApr");
        this.annualGrowth = decimal(Rank.LEGEND, "growth");
        // Projected dates name this rate ("assumes 7% a year"), so no growth or a loss is refused.
        // signum() is a BigDecimal's sign as -1, 0, or 1, like Math.sign in JS.
        if (annualGrowth.signum() <= 0) {
            throw incomplete();
        }
        this.preTaxDiscount = decimal(Rank.LEGEND, "preTaxDiscount");
        // A share of the balance: nothing off is 0, and all of it off (1) would count nothing.
        if (preTaxDiscount.signum() < 0 || preTaxDiscount.compareTo(BigDecimal.ONE) >= 0) {
            throw incomplete();
        }
        Integer sharedWindow = null;
        int previousMultiple = 0;
        for (Rank rank : SCALED_TO_SPENDING) {
            // At least one year of spending, and each rank asks for more than the one below it.
            int multiple = spendingMultiple(rank);
            if (multiple < 1 || multiple <= previousMultiple) {
                throw incomplete();
            }
            previousMultiple = multiple;
            if (measure(rank) == Measure.ROLLING_AVERAGE) {
                // One window for all of them, so their averages read the same days.
                int window = windowDays(rank);
                if (sharedWindow != null && sharedWindow != window) {
                    throw incomplete();
                }
                sharedWindow = window;
            }
        }
        this.sharedWindowDays =
                sharedWindow == null ? OptionalInt.empty() : OptionalInt.of(sharedWindow);
    }

    /** The measures each rank's rule can read; every rank not listed reads only CURRENT. */
    private static void checkPolicy(Rank rank, Definition row) {
        Measure measure = row.measure();
        Set<Measure> supported =
                switch (rank) {
                    case DIAMOND, MASTER, GRANDMASTER, LEGEND ->
                            EnumSet.of(Measure.CURRENT, Measure.ROLLING_AVERAGE);
                    case GOLD -> EnumSet.of(Measure.AVERAGE_OF_MONTHS);
                    default -> EnumSet.of(Measure.CURRENT);
                };
        boolean windowed = measure == Measure.ROLLING_AVERAGE;
        if (row.graceDays() < 1
                || row.clearDays() < 1
                || measure == null
                || !supported.contains(measure)
                || (row.windowDays() != null && row.windowDays() < 1)
                || (windowed && row.windowDays() == null)) {
            throw incomplete();
        }
    }

    public BigDecimal emergencyFund() {
        return emergencyFund;
    }

    public BigDecimal maxApr() {
        return maxApr;
    }

    /** Gold's multiplier: the emergency fund must cover this many months of spending. */
    public int spendingMonths() {
        return spendingMonths;
    }

    /** The most complete months the "monthly spending" average reads. */
    public int averageMonths() {
        return averageMonths;
    }

    /** The fewest complete months that make an average; with fewer, spending is unknown. */
    public int minMonths() {
        return minMonths;
    }

    public BigDecimal coverBelowApr() {
        return coverBelowApr;
    }

    /**
     * The yearly growth, after inflation, projected dates assume for invested balances, such as
     * 0.07. Always above 0. Never used to decide a rank.
     */
    public BigDecimal annualGrowth() {
        return annualGrowth;
    }

    /**
     * The share taken off pre-tax retirement balances in Diamond to Legend's total, for the income
     * tax owed when it is withdrawn, such as 0.15. At least 0 and below 1.
     */
    public BigDecimal preTaxDiscount() {
        return preTaxDiscount;
    }

    /**
     * How many years of spending (without debt payments) a rank from Diamond to Legend asks the
     * user to have invested. Throws for any other rank.
     */
    public int spendingMultiple(Rank rank) {
        if (!SCALED_TO_SPENDING.contains(rank)) {
            throw new IllegalArgumentException(rank + " is not scaled to spending.");
        }
        return integer(rank, "spendingMultiple");
    }

    /**
     * The averaging window the ranks from Diamond to Legend share; empty when none of them averages
     * (each reads only today).
     */
    public OptionalInt sharedWindowDays() {
        return sharedWindowDays;
    }

    /**
     * How many days a held rank's rule may go unmet (failed or unverified) before the rank is lost.
     * The days need not be in a row: a met run shorter than {@link #clearDays} only pauses the
     * count. Always at least 1.
     */
    public int graceDays(Rank rank) {
        return definitions.get(rank).graceDays();
    }

    /**
     * How many days in a row a rank's rule must be met to clear its countdown; a shorter met run
     * only pauses it. Always at least 1.
     */
    public int clearDays(Rank rank) {
        return definitions.get(rank).clearDays();
    }

    public Measure measure(Rank rank) {
        return definitions.get(rank).measure();
    }

    /** The rank's own window in days; throws when the rank has none. */
    public int windowDays(Rank rank) {
        Integer days = definitions.get(rank).windowDays();
        if (days == null) {
            throw incomplete();
        }
        return days;
    }

    /**
     * The largest grace of any rank. A met day only pauses a countdown, so deciding a rank can need
     * more days than this: see {@link #lookbackDays}.
     */
    public int longestGrace() {
        int longest = 0;
        for (Rank rank : Rank.values()) {
            longest = Math.max(longest, graceDays(rank));
        }
        return longest;
    }

    /**
     * How many of the newest evaluated days can still bear on a rank: a countdown of the longest
     * grace can be paused by a run of clear days just short of clearing, over and over.
     */
    public int lookbackDays() {
        int longestClear = 0;
        for (Rank rank : Rank.values()) {
            longestClear = Math.max(longestClear, clearDays(rank));
        }
        return longestGrace() * longestClear;
    }

    public String name(Rank rank) {
        return definitions.get(rank).name();
    }

    /** A rank's own numbers as stored, such as {@code emergencyFund -> 1000.00}. Read-only. */
    public Map<String, String> params(Rank rank) {
        return Collections.unmodifiableMap(definitions.get(rank).params());
    }

    private BigDecimal decimal(Rank rank, String param) {
        try {
            return new BigDecimal(definitions.get(rank).params().get(param));
        } catch (RuntimeException e) {
            // NullPointerException (absent) or NumberFormatException (garbled).
            throw incomplete();
        }
    }

    private int integer(Rank rank, String param) {
        try {
            return Integer.parseInt(definitions.get(rank).params().get(param));
        } catch (RuntimeException e) {
            throw incomplete();
        }
    }

    private static IllegalStateException incomplete() {
        return new IllegalStateException("The rank definitions are incomplete.");
    }
}
