package com.rankedfinance.plan;

import java.time.LocalDate;

/**
 * Gold's target once the household's life events are in its spending ("Gold today: $9k · after
 * moving: $12.6k"). An estimate: the rank still asks for the step's own target.
 *
 * @param eventName the earliest event's name
 * @param eventCount how many events the target counts, at least 1
 */
public record AfterEventTargetView(
        String target, String eventName, LocalDate eventDate, int eventCount) {}
