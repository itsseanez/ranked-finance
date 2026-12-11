package com.rankedfinance.ranks;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.DebtType;
import com.rankedfinance.accounts.TaxTreatment;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * What Legend counts on one day: cash, investment, retirement, HSA, and crypto balances, plus the
 * equity in each property other than the primary residence (its value minus its linked loan's
 * balance that day, which may be negative). The residence, other assets, and every other debt are
 * left out. Until the residence is answered (a property flagged as the residence, or "I don't own
 * my home"), every property is treated as one, so no property counts. See "Which property is your
 * residence" in docs/design.md. Pre-tax retirement balances count at a discount.
 *
 * <p>Pure. Whether the residence is answered is decided once from the user's answer and all the
 * user's accounts, in any state ({@link #residenceAnswered}), and passed in: a residence that is
 * sold, in another currency, waiting on a "same as" question, or without a row yet that day still
 * counts as the answer, so the rentals keep counting. The other methods take only the accounts
 * {@code NetWorthCounting} keeps for the day, and their balances that day (debts positive, as
 * stored). An account missing from {@code balances} adds nothing; a rental whose loan is missing
 * counts at its full value. The flagged residence itself never counts.
 */
final class LegendAssets {

    private LegendAssets() {}

    /**
     * Whether the user has said where they live: "I don't own my home", or any of their accounts,
     * in any state, is a property flagged as the residence.
     */
    static boolean residenceAnswered(boolean ownsNoHome, List<Account> allAccounts) {
        return ownsNoHome
                || allAccounts.stream()
                        .anyMatch(a -> a.kind() == AccountKind.PROPERTY && a.primaryResidence());
    }

    /**
     * Legend's total for one day: counted accounts only, balances raw (debts positive), with
     * pre-tax retirement balances cut by {@code preTaxDiscount} (see {@link #counts}).
     */
    static BigDecimal total(
            boolean residenceAnswered,
            List<Account> counted,
            Map<UUID, BigDecimal> balances,
            BigDecimal preTaxDiscount) {
        BigDecimal total = BigDecimal.ZERO.setScale(2);
        for (Account account : counted) {
            BigDecimal balance = balances.get(account.id());
            if (balance == null) {
                continue;
            }
            if (isLiquid(account.kind())) {
                total = total.add(counts(account, balance, preTaxDiscount));
            } else if (residenceAnswered && isNotResidence(account)) {
                total = total.add(balance);
                BigDecimal loan =
                        linkedLoan(account, counted).map(l -> balances.get(l.id())).orElse(null);
                if (loan != null) {
                    total = total.subtract(loan);
                }
            }
        }
        return total;
    }

    /**
     * What the balance counts for toward Diamond through Legend: a pre-tax retirement balance
     * counts at {@code 1 - preTaxDiscount} (the income tax owed when it comes out), rounded to the
     * cent; every other balance counts in full. Net worth and the other ranks never call this.
     */
    static BigDecimal counts(Account account, BigDecimal balance, BigDecimal preTaxDiscount) {
        if (!TaxTreatment.PRE_TAX.equals(account.effectiveTaxTreatment())) {
            return balance;
        }
        return balance.multiply(BigDecimal.ONE.subtract(preTaxDiscount))
                .setScale(2, RoundingMode.HALF_UP);
    }

    /** Ids whose balance feeds the total: counted kinds, rentals, and rentals' linked loans. */
    static Set<UUID> counting(boolean residenceAnswered, List<Account> counted) {
        Set<UUID> ids = new HashSet<>();
        for (Account account : counted) {
            if (isLiquid(account.kind())) {
                ids.add(account.id());
            } else if (residenceAnswered && isNotResidence(account)) {
                ids.add(account.id());
                linkedLoan(account, counted).ifPresent(loan -> ids.add(loan.id()));
            }
        }
        return ids;
    }

    /**
     * The {@code choose_primary_residence} condition: the residence is unanswered, so every
     * property is left out. Returns the first counted property, for the hint to link to.
     */
    static Optional<UUID> unchosenProperty(boolean residenceAnswered, List<Account> counted) {
        if (residenceAnswered) {
            return Optional.empty();
        }
        return counted.stream()
                .filter(a -> a.kind() == AccountKind.PROPERTY)
                .map(Account::id)
                .findFirst();
    }

    /**
     * The {@code link_rental_loan} condition: with the residence answered, a rental has no linked
     * loan while an open mortgage is linked to no property, so the rental may be counting at its
     * full value. Open means counted that day, the same rule {@code NetWorthCounting} applies.
     * Returns the first counted rental with no linked loan, for the hint to link to.
     */
    static Optional<UUID> unlinkedRental(boolean residenceAnswered, List<Account> counted) {
        if (!residenceAnswered) {
            return Optional.empty();
        }
        Optional<UUID> bareRental =
                counted.stream()
                        .filter(a -> isNotResidence(a) && a.linkedLoanId() == null)
                        .map(Account::id)
                        .findFirst();
        if (bareRental.isEmpty()) {
            return Optional.empty();
        }
        Set<UUID> linkedLoans = new HashSet<>();
        for (Account account : counted) {
            if (account.kind() == AccountKind.PROPERTY && account.linkedLoanId() != null) {
                linkedLoans.add(account.linkedLoanId());
            }
        }
        boolean unlinkedMortgage =
                counted.stream()
                        .anyMatch(
                                a ->
                                        a.kind() == AccountKind.DEBT
                                                && a.debtType() == DebtType.MORTGAGE
                                                && !linkedLoans.contains(a.id()));
        return unlinkedMortgage ? bareRental : Optional.empty();
    }

    /** The kinds whose balance always counts toward Legend. */
    static boolean isLiquid(AccountKind kind) {
        return switch (kind) {
            case CASH, INVESTMENT, RETIREMENT, HSA, CRYPTO -> true;
            case DEBT, PROPERTY, OTHER_ASSET -> false;
        };
    }

    /** A property other than the residence: a rental once the residence is answered. */
    private static boolean isNotResidence(Account account) {
        return account.kind() == AccountKind.PROPERTY && !account.primaryResidence();
    }

    /** The property's linked loan, when it is a debt counted that day. */
    private static Optional<Account> linkedLoan(Account property, List<Account> counted) {
        if (property.linkedLoanId() == null) {
            return Optional.empty();
        }
        return counted.stream()
                .filter(a -> a.kind() == AccountKind.DEBT)
                .filter(a -> Objects.equals(a.id(), property.linkedLoanId()))
                .findFirst();
    }
}
