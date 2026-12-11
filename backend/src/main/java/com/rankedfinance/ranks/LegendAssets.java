package com.rankedfinance.ranks;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.DebtType;
import java.math.BigDecimal;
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
 * left out. Until a residence is flagged, every property is treated as one, so no property counts.
 * See "Rank steps from Diamond to Legend" in docs/design.md.
 *
 * <p>Pure. Whether a residence is flagged is decided once from all the user's accounts, in any
 * state ({@link #residenceFlagged}), and passed in: a residence that is sold, in another currency,
 * waiting on a "same as" question, or without a row yet that day still counts as flagged, so the
 * rentals keep counting. The other methods take only the accounts {@code NetWorthCounting} keeps
 * for the day, and their balances that day (debts positive, as stored). An account missing from
 * {@code balances} adds nothing; a rental whose loan is missing counts at its full value. The
 * flagged residence itself never counts.
 */
final class LegendAssets {

    private LegendAssets() {}

    /** Whether any of the user's accounts, in any state, is a property flagged as the residence. */
    static boolean residenceFlagged(List<Account> allAccounts) {
        return allAccounts.stream()
                .anyMatch(a -> a.kind() == AccountKind.PROPERTY && a.primaryResidence());
    }

    /** Legend's total for one day: counted accounts only, balances raw (debts positive). */
    static BigDecimal total(
            boolean residenceFlagged, List<Account> counted, Map<UUID, BigDecimal> balances) {
        BigDecimal total = BigDecimal.ZERO.setScale(2);
        for (Account account : counted) {
            BigDecimal balance = balances.get(account.id());
            if (balance == null) {
                continue;
            }
            if (isLiquid(account.kind())) {
                total = total.add(balance);
            } else if (residenceFlagged && isNotResidence(account)) {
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

    /** Ids whose balance feeds the total: counted kinds, rentals, and rentals' linked loans. */
    static Set<UUID> counting(boolean residenceFlagged, List<Account> counted) {
        Set<UUID> ids = new HashSet<>();
        for (Account account : counted) {
            if (isLiquid(account.kind())) {
                ids.add(account.id());
            } else if (residenceFlagged && isNotResidence(account)) {
                ids.add(account.id());
                linkedLoan(account, counted).ifPresent(loan -> ids.add(loan.id()));
            }
        }
        return ids;
    }

    /**
     * The {@code link_rental_loan} condition: with a residence flagged, a rental has no linked loan
     * while an open mortgage is linked to no property, so the rental may be counting at its full
     * value. Open means counted that day, the same rule {@code NetWorthCounting} applies.
     */
    static boolean rentalLoanUnlinked(boolean residenceFlagged, List<Account> counted) {
        boolean bareRental =
                counted.stream().anyMatch(a -> isNotResidence(a) && a.linkedLoanId() == null);
        if (!residenceFlagged || !bareRental) {
            return false;
        }
        Set<UUID> linkedLoans = new HashSet<>();
        for (Account account : counted) {
            if (account.kind() == AccountKind.PROPERTY && account.linkedLoanId() != null) {
                linkedLoans.add(account.linkedLoanId());
            }
        }
        return counted.stream()
                .anyMatch(
                        a ->
                                a.kind() == AccountKind.DEBT
                                        && a.debtType() == DebtType.MORTGAGE
                                        && !linkedLoans.contains(a.id()));
    }

    /** The kinds whose balance always counts toward Legend. */
    static boolean isLiquid(AccountKind kind) {
        return switch (kind) {
            case CASH, INVESTMENT, RETIREMENT, HSA, CRYPTO -> true;
            case DEBT, PROPERTY, OTHER_ASSET -> false;
        };
    }

    /** A property other than the residence: a rental once a residence is flagged. */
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
