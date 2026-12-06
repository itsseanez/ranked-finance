package com.rankedfinance.accounts;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;

/** Test builder for Account. Defaults: a manual, open, visible cash account named "Checking". */
public final class AccountBuilder {
    private AccountSource source = AccountSource.MANUAL;
    private String name = "Checking";
    private String institutionName = null;
    private String mask = null;
    private AccountKind kind = AccountKind.CASH;
    private String currency = "USD";
    private UpdateReminder reminder = UpdateReminder.MONTHLY;
    private boolean hidden = false;
    private LocalDate closedOn = null;
    private BigDecimal balance = new BigDecimal("100.00");
    private LocalDate balanceAsOf = LocalDate.of(2026, 11, 1);
    private int snapshotCount = 1;
    private BigDecimal apr = null;
    private UUID connectionId = null;
    private boolean kindConfirmed = true;
    private UUID possibleDuplicateOf = null;

    public static AccountBuilder account() {
        return new AccountBuilder();
    }

    public AccountBuilder source(AccountSource v) {
        source = v;
        return this;
    }

    public AccountBuilder name(String v) {
        name = v;
        return this;
    }

    public AccountBuilder institution(String v) {
        institutionName = v;
        return this;
    }

    public AccountBuilder mask(String v) {
        mask = v;
        return this;
    }

    public AccountBuilder kind(AccountKind v) {
        kind = v;
        return this;
    }

    public AccountBuilder reminder(UpdateReminder v) {
        reminder = v;
        return this;
    }

    public AccountBuilder hidden() {
        hidden = true;
        return this;
    }

    public AccountBuilder closedOn(LocalDate v) {
        closedOn = v;
        return this;
    }

    public AccountBuilder balanceAsOf(LocalDate v) {
        balanceAsOf = v;
        return this;
    }

    /** A provider account on a made-up connection. */
    public AccountBuilder linked() {
        source = AccountSource.PROVIDER;
        connectionId = UUID.randomUUID();
        return this;
    }

    public AccountBuilder apr(String v) {
        apr = v == null ? null : new BigDecimal(v);
        return this;
    }

    public AccountBuilder kindUnconfirmed() {
        kindConfirmed = false;
        return this;
    }

    public AccountBuilder possibleDuplicateOf(UUID v) {
        possibleDuplicateOf = v;
        return this;
    }

    public AccountBuilder currency(String v) {
        currency = v;
        return this;
    }

    public AccountBuilder noSnapshot() {
        balance = null;
        balanceAsOf = null;
        snapshotCount = 0;
        return this;
    }

    public Account build() {
        return new Account(
                UUID.randomUUID(),
                source,
                name,
                institutionName,
                mask,
                kind,
                currency,
                apr,
                null,
                reminder,
                hidden,
                closedOn,
                balance,
                balanceAsOf,
                snapshotCount,
                connectionId,
                connectionId == null ? null : "active",
                connectionId == null ? null : "acc-" + UUID.randomUUID(),
                kindConfirmed,
                false,
                false,
                possibleDuplicateOf,
                possibleDuplicateOf == null ? null : "Duplicate");
    }
}
