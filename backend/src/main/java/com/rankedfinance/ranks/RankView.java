package com.rankedfinance.ranks;

import java.util.Map;

/**
 * One rank on the ladder. state is "reached", "in_progress", "next", or "locked". params are the
 * rank's definition numbers as strings, so the frontend writes the sentence; Gold and Legend also
 * carry "target", the computed amount, once it is known. lockedReason is a stable code for what the
 * user must do before the rank can be worked out, or null. {@code earnDays} and {@code dropDays}
 * are the buffer lengths from the rank data (0 drops right away), so the page can state them.
 */
public record RankView(
        String key,
        String name,
        String state,
        Map<String, String> params,
        ProgressView progress,
        String lockedReason,
        Integer earnDays,
        Integer dropDays) {}
