package com.rankedfinance.accounts;

import jakarta.validation.constraints.NotNull;
import java.util.UUID;

/** The household to move the account to; the owner must belong to it. */
public record MoveRequest(@NotNull UUID householdId) {}
