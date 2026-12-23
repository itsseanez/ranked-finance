package com.rankedfinance.households;

import java.util.UUID;

/**
 * Leaving the current household.
 *
 * @param movePrivateTo another household of yours to move your private accounts here to; when
 *     absent they move to a new household of your own (made only when you have any)
 */
public record LeaveRequest(UUID movePrivateTo) {}
