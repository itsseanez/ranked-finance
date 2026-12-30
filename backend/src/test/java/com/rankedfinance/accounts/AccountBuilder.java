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
    private DebtType debtType = null;
    private boolean paysInFull = false;
    private boolean emergencyFund = false;
    private boolean primaryResidence = false;
    private UUID linkedLoanId = null;
    private BigDecimal monthlyContribution = null;
    private BigDecimal lastStatementBalance = null;
    private BigDecimal lastPaymentAmount = null;
    private BigDecimal lastStatementInterest = null;
    private String taxTreatment = null;
    private UUID ownerUserId = UUID.randomUUID();
    private String visibility = "shared";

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

    public AccountBuilder balance(String v) {
        balance = new BigDecimal(v);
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

    /** Kept out of household totals; seen only by its owner. */
    public AccountBuilder privateAccount() {
        visibility = "private";
        return this;
    }

    public AccountBuilder noSnapshot() {
        balance = null;
        balanceAsOf = null;
        snapshotCount = 0;
        return this;
    }

    /** A debt of the given type; a debt must have one. */
    public AccountBuilder debt(DebtType v) {
        kind = AccountKind.DEBT;
        debtType = v;
        return this;
    }

    public AccountBuilder paysInFull() {
        paysInFull = true;
        return this;
    }

    public AccountBuilder emergencyFund() {
        emergencyFund = true;
        return this;
    }

    public AccountBuilder primaryResidence(boolean v) {
        primaryResidence = v;
        return this;
    }

    /** The loan linked to this property. */
    public AccountBuilder linkedLoan(UUID v) {
        linkedLoanId = v;
        return this;
    }

    /** The stored tax treatment, "pre_tax" or "roth"; unset means the kind's default. */
    public AccountBuilder taxTreatment(String v) {
        taxTreatment = v;
        return this;
    }

    public AccountBuilder monthlyContribution(String v) {
        monthlyContribution = new BigDecimal(v);
        return this;
    }

    /** The last statement's balance, the payment made against it, and the interest it charged. */
    public AccountBuilder statement(String balance, String payment, String interest) {
        lastStatementBalance = new BigDecimal(balance);
        lastPaymentAmount = new BigDecimal(payment);
        lastStatementInterest = new BigDecimal(interest);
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
                possibleDuplicateOf == null ? null : "Duplicate",
                null,
                null,
                null,
                null,
                null,
                linkedLoanId,
                kind == AccountKind.DEBT && debtType == null ? DebtType.OTHER : debtType,
                paysInFull,
                emergencyFund,
                primaryResidence,
                monthlyContribution,
                lastStatementBalance,
                lastPaymentAmount,
                lastStatementInterest,
                taxTreatment,
                ownerUserId,
                "Owner",
                visibility,
                ownerUserId,
                "Owner");
    }
}
