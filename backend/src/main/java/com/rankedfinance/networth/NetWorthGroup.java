package com.rankedfinance.networth;

import java.util.List;

/**
 * One type of account on Accounts. total is the group's signed contribution (negative for credit
 * cards and loans).
 */
public record NetWorthGroup(
        String key, String total, int accountCount, List<NetWorthAccount> accounts) {}
