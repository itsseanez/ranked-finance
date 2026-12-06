package com.rankedfinance.demo;

import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.ValuationSource;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.NavigableMap;

/** What {@link DemoPersona} generates: the accounts with their daily balances, and the rows. */
public record DemoData(List<Account> accounts, List<Transaction> transactions) {

    public DemoData {
        accounts = List.copyOf(accounts);
        transactions = List.copyOf(transactions);
    }

    /**
     * One account. {@code openingBalance} is the balance before its first row; cash and debt
     * balances are running sums from there (debts are positive amounts owed, so money in lowers
     * them). {@code balances} has one entry per day the account was open within the history. {@code
     * valuationSource} and {@code linkedLoanKey} are set only for a typed-in home: the key is the
     * loan account it is the equity of.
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
            String linkedLoanKey) {}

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
