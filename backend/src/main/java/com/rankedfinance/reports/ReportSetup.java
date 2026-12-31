package com.rankedfinance.reports;

import com.rankedfinance.cards.CardItem;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Everything a saved report remembers: section order, which are hidden, each section's view, and
 * optionally a period, filters, and the view ({@code scope}: {@code household} or {@code me}). A
 * record is an immutable data class, like a frozen JS object with a fixed shape. Stored as jsonb
 * (ADR 0029); {@code period}, {@code filters} and {@code scope} may be null. A saved report read
 * back always has a scope (one saved before Just me existed reads as {@code household}); the
 * person's layout never has one, since the browser remembers the view. {@code tab} is the Reports
 * tab a saved report opens on, one of {@link ReportSetups#TAB_KEYS}, or null (open on Cash flow); a
 * layout never has one, since the browser remembers the last tab. {@code cards} is the order and
 * hidden cards of each customizable tab (tab key to its cards, see {@link
 * com.rankedfinance.cards.CardLayoutPages}); a tab it leaves out, or null (every report saved
 * before cards could move), shows the viewer's own layout. A layout never has them: those are per
 * device, in {@code card_layouts}.
 */
public record ReportSetup(
        List<SectionSetup> sections,
        PeriodSetup period,
        FilterSetup filters,
        String scope,
        String tab,
        Map<String, List<CardItem>> cards) {

    /** A setup without cards. */
    public ReportSetup(
            List<SectionSetup> sections,
            PeriodSetup period,
            FilterSetup filters,
            String scope,
            String tab) {
        this(sections, period, filters, scope, tab, null);
    }

    /**
     * One report section: {@code view} is {@code chart}, {@code table}, {@code bars}, or {@code
     * donut}. {@code cardViews} holds the views of cards inside the section, card key to view:
     * {@code spending} has {@code merchants} ({@code bars}, {@code donut}, or {@code table}) and
     * {@code income} has {@code by} ({@code category} or {@code payer}). Null when none: the client
     * shows each card's first view.
     */
    public record SectionSetup(
            String key, boolean hidden, String view, Map<String, String> cardViews) {}

    /**
     * {@code kind} is {@code relative} (with {@code unit} month, quarter, or year) or {@code fixed}
     * (with {@code range} in the {@link ReportRange} format).
     */
    public record PeriodSetup(String kind, String unit, String range) {}

    /**
     * Narrowing filters: account ids, category keys, merchant keys, and tag ids. {@code untagged}
     * keeps transactions with no tag. Reports saved before tags have neither, which reads as none.
     */
    public record FilterSetup(
            List<UUID> accounts,
            List<String> categories,
            List<String> merchants,
            List<UUID> tags,
            Boolean untagged) {

        /** Filters without tags. */
        public FilterSetup(List<UUID> accounts, List<String> categories, List<String> merchants) {
            this(accounts, categories, merchants, List.of(), false);
        }
    }
}
