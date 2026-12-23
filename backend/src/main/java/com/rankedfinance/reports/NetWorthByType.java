package com.rankedfinance.reports;

import com.rankedfinance.networth.NetWorthRepository.TypeDay;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Net worth per panel group (AccountGroups) over time, and how each group changed from first day to
 * last.
 */
public final class NetWorthByType {

    private NetWorthByType() {}

    public record Point(LocalDate date, Map<String, BigDecimal> byGroup, BigDecimal total) {}

    /**
     * {@code change} is last minus first per group; for credit cards and loans, positive means debt
     * fell.
     */
    public record NetWorthView(List<Point> points, Map<String, BigDecimal> change) {}

    public static NetWorthView of(List<TypeDay> rows) {
        Map<LocalDate, Map<String, BigDecimal>> byDay = new TreeMap<>();
        Map<String, BigDecimal> seen = new TreeMap<>();
        for (TypeDay row : rows) {
            byDay.computeIfAbsent(row.date(), d -> new TreeMap<>())
                    .merge(row.group(), row.value(), BigDecimal::add);
            seen.put(row.group(), BigDecimal.ZERO);
        }
        List<Point> points = new java.util.ArrayList<>();
        byDay.forEach(
                (date, groups) -> {
                    Map<String, BigDecimal> filled = new TreeMap<>();
                    BigDecimal total = BigDecimal.ZERO;
                    for (String group : seen.keySet()) {
                        BigDecimal v = groups.getOrDefault(group, BigDecimal.ZERO);
                        filled.put(group, v);
                        total = total.add(v);
                    }
                    points.add(new Point(date, filled, total));
                });
        Map<String, BigDecimal> change = new TreeMap<>();
        if (!points.isEmpty()) {
            Point first = points.get(0);
            Point last = points.get(points.size() - 1);
            for (String group : seen.keySet()) {
                change.put(group, last.byGroup().get(group).subtract(first.byGroup().get(group)));
            }
        }
        return new NetWorthView(points, change);
    }
}
