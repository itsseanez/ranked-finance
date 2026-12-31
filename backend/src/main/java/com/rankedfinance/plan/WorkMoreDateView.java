package com.rankedfinance.plan;

import java.time.LocalDate;

/**
 * One date in "work more, rank up sooner".
 *
 * @param projection {@code projected}, {@code no_pace}, or {@code unknown}
 * @param projectedOn set only for {@code projected}
 * @param daysSooner how much earlier than the baseline, 0 or more; null for the baseline itself and
 *     when either date is missing
 * @param monthsSooner the same in calendar months
 */
public record WorkMoreDateView(
        String projection, LocalDate projectedOn, Integer daysSooner, Integer monthsSooner) {}
