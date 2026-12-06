package com.rankedfinance.networth;

import java.util.List;

/** Live net worth. changeThisWeek is null when no account has a row seven days ago. */
public record NetWorthResponse(
        String total, String changeThisWeek, String currency, List<NetWorthGroup> groups) {}
