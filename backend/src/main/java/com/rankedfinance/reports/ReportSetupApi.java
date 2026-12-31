package com.rankedfinance.reports;

import java.time.Instant;
import java.util.UUID;

/** Request and response shapes for the layout and saved report endpoints. */
public final class ReportSetupApi {

    private ReportSetupApi() {}

    /**
     * A setup after reconciling, plus how many account and tag filters no longer applied and were
     * dropped.
     */
    public record SetupView(ReportSetup setup, int droppedFilters) {}

    public record LayoutRequest(ReportSetup setup) {}

    public record SaveRequest(String name, ReportSetup setup) {}

    /** Both fields are optional; at least one is required. */
    public record UpdateRequest(String name, ReportSetup setup) {}

    public record SavedSummary(UUID id, String name, Instant updatedAt) {}

    public record SavedDetail(UUID id, String name, ReportSetup setup, int droppedFilters) {}
}
