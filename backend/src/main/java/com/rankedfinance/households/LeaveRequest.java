package com.rankedfinance.households;

import java.util.UUID;

/**
 * Leaving the current household.
 *
 * @param movePrivateTo another household of yours to move your private accounts here to; when
 *     absent they are deleted permanently
 */
public record LeaveRequest(UUID movePrivateTo) {}
