package com.rankedfinance.sync;

import com.rankedfinance.accounts.LinkedAccountUpdate;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;

/** What one sync does to a connection's accounts, as worked out by {@link LinkedAccountPlanner}. */
public record AccountPlan(
        List<Insert> inserts,
        List<Update> updates,
        List<Close> closes,
        List<UUID> reopens,
        List<Skipped> skipped) {

    /** A new account; {@code possibleDuplicateOf} is the manual account it may repeat, or null. */
    public record Insert(ProviderAccount account, UUID possibleDuplicateOf) {}

    /** An account already on the connection. The name is never part of an update. */
    public record Update(UUID accountId, LinkedAccountUpdate change, BigDecimal balance) {}

    public record Close(UUID accountId, LocalDate closedOn) {}

    /** A new account left out because it isn't in the home currency. */
    public record Skipped(String name, String currency) {}
}
