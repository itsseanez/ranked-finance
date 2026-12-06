package com.rankedfinance.networth;

import java.util.List;

/** One Home card. total is the group's signed contribution (negative for liabilities). */
public record NetWorthGroup(
        String key, String total, int accountCount, List<NetWorthAccount> accounts) {}
