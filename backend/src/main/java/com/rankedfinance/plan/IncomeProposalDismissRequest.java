package com.rankedfinance.plan;

/** Stop proposing one deposit pattern. {@code matchKey} is the proposal's. */
public record IncomeProposalDismissRequest(String matchKey) {}
