package com.rankedfinance.demo;

import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.DebtType;
import com.rankedfinance.accounts.ValuationSource;
import com.rankedfinance.ranks.Rank;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.NavigableMap;

/** What {@link DemoPersona} generates: the accounts with their daily balances, and the rows. */
public record DemoData(List<Account> accounts, List<Transaction> transactions, List<Goal> goals) {

    public DemoData {
        accounts = List.copyOf(accounts);
        transactions = List.copyOf(transactions);
        goals = List.copyOf(goals);
    }

    /** A personal goal in the gap after {@code afterRank}, linked to no account. */
    public record Goal(
            String name, BigDecimal targetAmount, LocalDate targetDate, Rank afterRank) {}

    /**
     * One account. {@code openingBalance} is the balance before its first row; cash and debt
     * balances are running sums from there (debts are positive amounts owed, so money in lowers
     * them). {@code balances} has one entry per day the account was open within the history. {@code
     * valuationSource} and {@code linkedLoanKey} are set only for a typed-in home: the key is the
     * loan account it is the equity of.
     *
     * <p>The last four are the facts the rank rules read: every debt has a {@code debtType}; {@code
     * paysInFull} is for a card whose statement is paid off each month; {@code emergencyFund} marks
     * the cash account that is the emergency fund; {@code monthlyContribution} is money put into an
     * investment account that never shows up as a transaction (it comes out of the paycheck).
     */
    public record Account(
            String key,
            String name,
            String institution,
            String mask,
            AccountKind kind,
            BigDecimal apr,
            boolean hidden,
            LocalDate closedOn,
            BigDecimal openingBalance,
            NavigableMap<LocalDate, BigDecimal> balances,
            ValuationSource valuationSource,
            String linkedLoanKey,
            DebtType debtType,
            boolean paysInFull,
            boolean emergencyFund,
            BigDecimal monthlyContribution) {}

    /**
     * One posted row. Money out is negative, as in {@code transactions}. {@code flow} is what the
     * generator meant the row to be, so tests can check the pipeline's totals against it; it is
     * never stored.
     */
    public record Transaction(
            String accountKey,
            String sourceId,
            LocalDate date,
            BigDecimal amount,
            String description,
            String merchant,
            Flow flow) {}

    /** What a row is meant to count as: spending (refunds included), income, or neither. */
    public enum Flow {
        SPENDING,
        INCOME,
        TRANSFER
    }
}
