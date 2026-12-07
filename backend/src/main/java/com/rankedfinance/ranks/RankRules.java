package com.rankedfinance.ranks;

import java.math.BigDecimal;
import java.util.Collections;
import java.util.EnumMap;
import java.util.Map;

/**
 * An immutable, typed view of the {@code rank_definitions} table. Nothing here is a constant in
 * code: every threshold, share, multiple, and day count was read from the table.
 */
public final class RankRules {

    /** One table row: the per-rank numbers plus its rank-specific parameters. */
    record Definition(String name, int earnDays, int dropDays, Map<String, String> params) {}

    private final Map<Rank, Definition> definitions;
    private final BigDecimal emergencyFund;
    private final BigDecimal maxApr;
    private final int highInterestDropDays;
    private final int spendingMonths;
    private final int medianMonths;
    private final int minMonths;
    private final BigDecimal coverBelowApr;
    private final BigDecimal investedShare;
    private final int windowDays;
    private final int spendingMultiple;

    /**
     * Fails loudly, with a fixed message, when a rank or a parameter is missing, or a rank has no
     * earn days.
     */
    RankRules(Map<Rank, Definition> rows) {
        for (Rank rank : Rank.values()) {
            // Zero earn days would hand out a rank on no evidence. Zero drop days is legal: that
            // rank is lost on its first day below.
            if (!rows.containsKey(rank) || rows.get(rank).earnDays() < 1) {
                throw incomplete();
            }
        }
        this.definitions = new EnumMap<>(rows);
        this.emergencyFund = decimal(Rank.BRONZE, "emergencyFund");
        this.maxApr = decimal(Rank.SILVER, "maxApr");
        this.highInterestDropDays = integer(Rank.SILVER, "highInterestDropDays");
        this.spendingMonths = integer(Rank.GOLD, "spendingMonths");
        this.medianMonths = integer(Rank.GOLD, "medianMonths");
        this.minMonths = integer(Rank.GOLD, "minMonths");
        this.coverBelowApr = decimal(Rank.PLATINUM, "coverBelowApr");
        this.investedShare = decimal(Rank.PLATINUM, "investedShare");
        this.windowDays = integer(Rank.PLATINUM, "windowDays");
        this.spendingMultiple = integer(Rank.LEGEND, "spendingMultiple");
        netWorth(Rank.DIAMOND);
        netWorth(Rank.MASTER);
        netWorth(Rank.GRANDMASTER);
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

    /** The most complete months the "monthly spending" median reads. */
    public int medianMonths() {
        return medianMonths;
    }

    /** The fewest complete months that make a median; with fewer, spending is unknown. */
    public int minMonths() {
        return minMonths;
    }

    public BigDecimal coverBelowApr() {
        return coverBelowApr;
    }

    public BigDecimal investedShare() {
        return investedShare;
    }

    public int windowDays() {
        return windowDays;
    }

    public int spendingMultiple() {
        return spendingMultiple;
    }

    /** The net worth a Diamond, Master, or Grandmaster rank asks for. */
    public BigDecimal netWorth(Rank rank) {
        return decimal(rank, "netWorth");
    }

    public int earnDays(Rank rank) {
        return definitions.get(rank).earnDays();
    }

    public int dropDays(Rank rank) {
        return definitions.get(rank).dropDays();
    }

    /**
     * How many days in a row below it a held rank survives when a day is marked for it (see {@link
     * RankResult#fastDropRank}). Silver's is its own number, the days known high-interest debt
     * takes to cost it (0 as shipped: at once); a rank with no such rule uses its drop days.
     */
    public int fastDropDays(Rank rank) {
        return rank == Rank.SILVER ? highInterestDropDays : dropDays(rank);
    }

    /**
     * The most days the buffer ever reads: the largest earn, drop, or fast-drop count of any rank.
     * Reading this many of the newest stored days is enough to decide every rank.
     */
    public int longestBuffer() {
        int longest = 0;
        for (Rank rank : Rank.values()) {
            longest = Math.max(longest, Math.max(earnDays(rank), dropDays(rank)));
            longest = Math.max(longest, fastDropDays(rank));
        }
        return longest;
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
