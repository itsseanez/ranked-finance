package com.rankedfinance.ranks;

import java.util.List;

/**
 * The estimate views on the Ranks page: which one projected dates use now, and each view's yearly
 * growth after inflation as a decimal string (such as "0.07"), conservative first.
 */
public record EstimatesView(String chosen, List<Option> options) {

    public EstimatesView {
        options = List.copyOf(options);
    }

    /** One view and the growth rate it assumes. */
    public record Option(String view, String annualGrowth) {}
}
