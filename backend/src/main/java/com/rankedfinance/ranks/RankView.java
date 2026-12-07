package com.rankedfinance.ranks;

import java.util.Map;

/**
 * One rank on the ladder. state is "reached", "in_progress", "next", or "locked". params are the
 * rank's definition numbers as strings, so the frontend writes the sentence; Gold and Legend also
 * carry "target", the computed amount, once it is known. lockedReason is a stable code for what the
 * user must do before the rank can be worked out, or null. {@code earnDays} and {@code dropDays}
 * are the buffer lengths from the rank data, so the page can state them. What costs a rank at once
 * is in params (Silver's highInterestDropDays), not in dropDays. earningDays is set only for a rank
 * above the held one that today's numbers meet along with every rank below it: the newest run of
 * stored days at or above it, today included, out of earnDays. Null for every other rank.
 */
public record RankView(
        String key,
        String name,
        String state,
        Map<String, String> params,
        ProgressView progress,
        String lockedReason,
        Integer earnDays,
        Integer dropDays,
        Integer earningDays) {}
