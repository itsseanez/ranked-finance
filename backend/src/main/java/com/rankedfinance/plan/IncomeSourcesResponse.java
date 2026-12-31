package com.rankedfinance.plan;

import java.util.List;

/**
 * The household's income sources and what its recent deposits suggest adding. Money crosses as
 * decimal strings.
 *
 * @param steadyMonthly what the active sources bring in a month together
 */
public record IncomeSourcesResponse(
        String currency,
        String steadyMonthly,
        List<IncomeSourceView> sources,
        List<IncomeProposalView> proposals) {}
