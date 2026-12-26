package com.rankedfinance.ranks;

import java.time.LocalDate;
import java.util.Map;
import java.util.UUID;

/**
 * One rank on the ladder. state is "reached", "in_progress", "next", or "locked". params are the
 * rank's definition numbers as strings, so the frontend writes the sentence; Gold and Legend also
 * carry "target", the computed amount, once it is known. lockedReason is a stable code for what the
 * user must do before the rank can be worked out, or null. hint is a stable code for something the
 * user can do to make the number more accurate, or null; hintAccountId is the account it asks the
 * user to act on, or null. graceDays is how many days in a row the rank's rule may go unmet before
 * a held rank is lost, from the rank data, so the page can state it. projection is "reached",
 * "projected", "no_pace", or "unknown"; projectedOn is the estimated date, set only when it is
 * "projected". unlocksWith is the key of the lower rank this one comes with, for a rank whose own
 * rule is already met but which you'll hold only once that rank is earned (or, while a held rank is
 * at risk, met again); null otherwise. unlocked is whether the household has ever held the rank,
 * even if it was lost since: its color can then be picked as the app's theme.
 */
public record RankView(
        String key,
        String name,
        String state,
        Map<String, String> params,
        ProgressView progress,
        String lockedReason,
        String hint,
        UUID hintAccountId,
        int graceDays,
        String projection,
        LocalDate projectedOn,
        String unlocksWith,
        boolean unlocked) {}
