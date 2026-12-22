package com.rankedfinance.reports;

import java.util.List;
import java.util.UUID;

/**
 * Everything a saved report remembers: section order, which are hidden, each section's view, and
 * optionally a period and filters. A record is an immutable data class, like a frozen JS object
 * with a fixed shape. Stored as jsonb; {@code period} and {@code filters} may be null.
 */
public record ReportSetup(List<SectionSetup> sections, PeriodSetup period, FilterSetup filters) {

    /**
     * One report section: {@code view} is {@code chart}, {@code table}, {@code bars}, or {@code
     * donut}.
     */
    public record SectionSetup(String key, boolean hidden, String view) {}

    /**
     * {@code kind} is {@code relative} (with {@code unit} month, quarter, or year) or {@code fixed}
     * (with {@code range} in the {@link ReportRange} format).
     */
    public record PeriodSetup(String kind, String unit, String range) {}

    /** Narrowing filters: account ids, category keys, and merchant keys. */
    public record FilterSetup(
            List<UUID> accounts, List<String> categories, List<String> merchants) {}
}
