package com.rankedfinance.categories;

import java.util.List;

/**
 * One page of transfer cards, newest outflow first; {@code next} is the cursor for the following
 * page, or null at the end.
 */
public record TransferGroupPage(List<TransferGroupResponse> items, String next) {}
