package com.rankedfinance.sync;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountSource;
import com.rankedfinance.accounts.DuplicateAccountMatcher;
import com.rankedfinance.accounts.LinkedAccountUpdate;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Works out what a sync does to a connection's accounts from what the provider returned. Pure: no
 * database, and the date comes in.
 */
public final class LinkedAccountPlanner {

    private LinkedAccountPlanner() {}

    public static AccountPlan plan(
            List<Account> onConnection,
            List<ProviderAccount> incoming,
            List<Account> openManual,
            String institutionName,
            String homeCurrency,
            LocalDate today) {
        Map<String, Account> known =
                onConnection.stream()
                        .collect(Collectors.toMap(Account::providerAccountId, Function.identity()));
        List<AccountPlan.Insert> inserts = new ArrayList<>();
        List<AccountPlan.Update> updates = new ArrayList<>();
        List<AccountPlan.Close> closes = new ArrayList<>();
        List<UUID> reopens = new ArrayList<>();
        List<AccountPlan.Skipped> skipped = new ArrayList<>();
        Set<String> returned = new HashSet<>();

        for (ProviderAccount account : incoming) {
            returned.add(account.providerAccountId());
            Account existing = known.get(account.providerAccountId());
            if (existing == null) {
                if (homeCurrency.equalsIgnoreCase(account.currency())) {
                    inserts.add(
                            new AccountPlan.Insert(
                                    account,
                                    possibleDuplicateOf(account, institutionName, openManual)));
                } else {
                    skipped.add(new AccountPlan.Skipped(account.name(), account.currency()));
                }
                continue;
            }
            updates.add(
                    new AccountPlan.Update(
                            existing.id(), update(existing, account), account.currentBalance()));
            if (existing.closedByProvider()) {
                reopens.add(existing.id());
            }
        }

        for (Account existing : onConnection) {
            if (existing.closedOn() == null && !returned.contains(existing.providerAccountId())) {
                closes.add(new AccountPlan.Close(existing.id(), today));
            }
        }
        return new AccountPlan(inserts, updates, closes, reopens, skipped);
    }

    // Null fields leave the column as it is: Plaid's APR and card figures only replace what's
    // there when Plaid sends them, and the kind only when the owner hasn't chosen one.
    private static LinkedAccountUpdate update(Account existing, ProviderAccount incoming) {
        boolean kindFromProvider = !existing.kindSetByOwner();
        return new LinkedAccountUpdate(
                incoming.mask(),
                incoming.rawType(),
                incoming.rawSubtype(),
                kindFromProvider ? incoming.kind() : null,
                kindFromProvider ? incoming.kindConfirmed() : null,
                incoming.apr(),
                incoming.minimumPayment(),
                incoming.lastStatementBalance(),
                incoming.lastPaymentAmount(),
                incoming.lastStatementInterest());
    }

    private static UUID possibleDuplicateOf(
            ProviderAccount incoming, String institutionName, List<Account> openManual) {
        Account candidate =
                new Account(
                        null,
                        AccountSource.PROVIDER,
                        incoming.name(),
                        institutionName,
                        incoming.mask(),
                        incoming.kind(),
                        incoming.currency(),
                        incoming.apr(),
                        incoming.minimumPayment(),
                        null,
                        false,
                        null,
                        incoming.currentBalance(),
                        null,
                        0,
                        null,
                        null,
                        incoming.providerAccountId(),
                        incoming.kindConfirmed(),
                        false,
                        false,
                        null,
                        null);
        List<Account> manual =
                openManual.stream()
                        .filter(a -> a.source() == AccountSource.MANUAL && a.closedOn() == null)
                        .toList();
        List<Account> matches = DuplicateAccountMatcher.matches(candidate, manual);
        return matches.isEmpty() ? null : matches.getFirst().id();
    }
}
