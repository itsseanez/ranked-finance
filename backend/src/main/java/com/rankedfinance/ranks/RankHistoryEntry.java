package com.rankedfinance.ranks;

import java.time.LocalDate;

/**
 * One rank change. kind is "started", "earned", or "dropped"; rank is null when every rank was
 * lost. comeback marks earning back a rank held before.
 */
public record RankHistoryEntry(LocalDate date, String rank, String kind, boolean comeback) {}
