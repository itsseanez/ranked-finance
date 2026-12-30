package com.rankedfinance.peers;

import com.rankedfinance.categories.CategoryKind;
import com.rankedfinance.categories.MonthlyTotalsRepository.MonthTotal;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.YearMonth;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** The household's monthly spending per comparison group (spec, Spending). Pure. */
final class PeerSpending {

    private static final String RENT = "rent";

    /**
     * Comparison group key to the app category keys that feed it. {@code LinkedHashMap} keeps
     * insertion order (a plain {@code HashMap} would not), so rows come out in a stable order. A
     * spending category in no set, including ones added later, is "not compared".
     */
    static final Map<String, Set<String>> GROUPS = groups();

    private static Map<String, Set<String>> groups() {
        Map<String, Set<String>> g = new LinkedHashMap<>();
        g.put("groceries", Set.of("food.groceries"));
        g.put("eating_out", Set.of("food.restaurants", "food.coffee"));
        g.put("alcohol", Set.of("food.alcohol"));
        g.put(RENT, Set.of("housing.rent"));
        g.put(
                "utilities",
                Set.of(
                        "utilities.electric_gas",
                        "utilities.water",
                        "utilities.internet",
                        "utilities.phone",
                        "utilities.other"));
        g.put("gas", Set.of("transport.gas"));
        g.put("car_upkeep", Set.of("transport.car_maintenance", "transport.parking_tolls"));
        g.put(
                "getting_around",
                Set.of("transport.transit", "transport.rideshare", "travel.flights"));
        g.put("car_home_insurance", Set.of("insurance.auto", "insurance.home"));
        // Medical services only: the survey misses nonprescription drugs, so Pharmacy isn't
        // compared.
        g.put("health_care", Set.of("health.medical", "health.dental_vision"));
        g.put("clothing", Set.of("shopping.clothing"));
        g.put("home_electronics", Set.of("shopping.home", "shopping.electronics"));
        g.put(
                "entertainment",
                Set.of(
                        "entertainment.subscriptions",
                        "entertainment.events",
                        "entertainment.hobbies",
                        "health.fitness"));
        g.put("personal_care", Set.of("personal.care"));
        g.put("childcare_education", Set.of("family.childcare", "family.education"));
        g.put("pets", Set.of("family.pets"));
        g.put("giving", Set.of("giving.donations", "giving.gifts"));
        g.put("lodging", Set.of("travel.lodging"));
        return Collections.unmodifiableMap(g);
    }

    /**
     * @param monthlyByGroup group key to monthly average money out (never negative)
     * @param notComparedMonthly monthly average of spending with no peer figure
     * @param notComparedCategories category keys behind it, largest first
     * @param months the months averaged over
     */
    record Household(
            Map<String, BigDecimal> monthlyByGroup,
            BigDecimal notComparedMonthly,
            List<String> notComparedCategories,
            int months) {}

    /** Sums over the groups both sides have; the household's and the peers' figures. */
    record Totals(BigDecimal mine, BigDecimal average) {}

    private PeerSpending() {}

    /**
     * Each group's monthly average over the window (money out summed, divided by the months,
     * half-even to cents). A group that nets to a refund shows 0.00. A group outside {@code
     * peerItems} (the survey has no row for it) and every unmapped category go to "not compared";
     * so does rent when it was paid but the survey has no renter row. Rent is left out entirely
     * when the household paid none, so a homeowner is never set at $0 against a renter's average.
     */
    static Household household(
            Map<YearMonth, List<MonthTotal>> totals,
            List<YearMonth> window,
            Set<String> peerItems) {
        int months = window.size();
        if (months == 0) {
            return new Household(Map.of(), BigDecimal.ZERO.setScale(2), List.of(), 0);
        }
        // Money out per category over the window, as a positive number.
        Map<String, BigDecimal> spent = new HashMap<>();
        for (YearMonth m : window) {
            for (MonthTotal total : totals.getOrDefault(m, List.of())) {
                if (total.kind() == CategoryKind.SPENDING) {
                    spent.merge(total.categoryKey(), total.amount().negate(), BigDecimal::add);
                }
            }
        }
        Map<String, BigDecimal> byGroup = new LinkedHashMap<>();
        Map<String, BigDecimal> notCompared = new HashMap<>();
        Set<String> mapped = new HashSet<>();
        GROUPS.values().forEach(mapped::addAll);

        for (var group : GROUPS.entrySet()) {
            BigDecimal groupTotal = BigDecimal.ZERO;
            for (String key : group.getValue()) {
                groupTotal = groupTotal.add(spent.getOrDefault(key, BigDecimal.ZERO));
            }
            if (group.getKey().equals(RENT) && groupTotal.signum() <= 0) {
                continue;
            }
            if (peerItems.contains(group.getKey())) {
                byGroup.put(group.getKey(), average(groupTotal.max(BigDecimal.ZERO), months));
            } else {
                for (String key : group.getValue()) {
                    notCompared.put(key, spent.getOrDefault(key, BigDecimal.ZERO));
                }
            }
        }
        spent.forEach(
                (key, amount) -> {
                    if (!mapped.contains(key)) {
                        notCompared.put(key, amount);
                    }
                });

        List<String> categories =
                notCompared.entrySet().stream()
                        .filter(e -> e.getValue().signum() > 0)
                        .sorted(
                                Map.Entry.<String, BigDecimal>comparingByValue(
                                                Comparator.reverseOrder())
                                        .thenComparing(Map.Entry.comparingByKey()))
                        .map(Map.Entry::getKey)
                        .toList();
        BigDecimal notComparedTotal = BigDecimal.ZERO;
        for (String key : categories) {
            notComparedTotal = notComparedTotal.add(notCompared.get(key));
        }
        return new Household(
                Collections.unmodifiableMap(byGroup),
                average(notComparedTotal, months),
                new ArrayList<>(categories),
                months);
    }

    /** My and the peers' totals over the group keys present on both sides. */
    static Totals comparedTotal(Map<String, BigDecimal> mine, Map<String, BigDecimal> averages) {
        BigDecimal myTotal = BigDecimal.ZERO;
        BigDecimal peerTotal = BigDecimal.ZERO;
        for (var entry : mine.entrySet()) {
            BigDecimal peer = averages.get(entry.getKey());
            if (peer != null) {
                myTotal = myTotal.add(entry.getValue());
                peerTotal = peerTotal.add(peer);
            }
        }
        return new Totals(myTotal, peerTotal);
    }

    private static BigDecimal average(BigDecimal sum, int months) {
        return sum.divide(BigDecimal.valueOf(months), 2, RoundingMode.HALF_EVEN);
    }
}
