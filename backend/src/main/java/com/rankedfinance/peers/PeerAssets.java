package com.rankedfinance.peers;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.NetWorthCounting;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.EnumSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** The household's savings and assets today, one amount per SCF row (spec, Savings & assets). */
final class PeerAssets {

    static final String CASH = "cash";
    static final String RETIREMENT = "retirement";
    static final String INVESTMENTS = "investments";
    static final String HOME_EQUITY = "home_equity";

    /**
     * @param amounts cash, retirement, and investments (0.00 when none), plus home_equity only when
     *     a primary residence is flagged; home equity may be negative (an underwater home)
     * @param ownsHome true when a residence is flagged, false when the household said it owns no
     *     home, null when unknown
     * @param notComparedKinds lowercase account kinds with a counted balance that fit no row (hsa,
     *     crypto, property for a non-residence, other_asset), in kind order
     */
    record Household(
            Map<String, BigDecimal> amounts, Boolean ownsHome, List<String> notComparedKinds) {}

    private PeerAssets() {}

    /**
     * Today's amounts from the accounts {@link NetWorthCounting#counted} accepts. Home equity is
     * the residence's value minus its linked loan's balance when that loan is counted, matching
     * SCF's houses minus mortgages and home equity loans.
     */
    static Household household(
            List<Account> shared, String home, LocalDate today, boolean ownsNoHome) {
        Map<UUID, Account> counted = new LinkedHashMap<>();
        for (Account a : shared) {
            if (a.balance() != null && NetWorthCounting.counted(a, home, today)) {
                counted.put(a.id(), a);
            }
        }
        Map<String, BigDecimal> amounts = new LinkedHashMap<>();
        amounts.put(CASH, BigDecimal.ZERO.setScale(2));
        amounts.put(RETIREMENT, BigDecimal.ZERO.setScale(2));
        amounts.put(INVESTMENTS, BigDecimal.ZERO.setScale(2));
        // An EnumSet iterates in the enum's declared order, so the names come out stable.
        Set<AccountKind> notCompared = EnumSet.noneOf(AccountKind.class);
        boolean residence = false;
        BigDecimal equity = BigDecimal.ZERO.setScale(2);

        for (Account a : counted.values()) {
            switch (a.kind()) {
                case CASH -> amounts.merge(CASH, a.balance(), BigDecimal::add);
                case RETIREMENT -> amounts.merge(RETIREMENT, a.balance(), BigDecimal::add);
                case INVESTMENT -> amounts.merge(INVESTMENTS, a.balance(), BigDecimal::add);
                case PROPERTY -> {
                    if (a.primaryResidence()) {
                        residence = true;
                        equity = equity.add(a.balance());
                        Account loan =
                                a.linkedLoanId() == null ? null : counted.get(a.linkedLoanId());
                        if (loan != null) {
                            equity = equity.subtract(loan.balance());
                        }
                    } else if (a.balance().signum() != 0) {
                        notCompared.add(a.kind());
                    }
                }
                case HSA, CRYPTO, OTHER_ASSET -> {
                    if (a.balance().signum() != 0) {
                        notCompared.add(a.kind());
                    }
                }
                case DEBT -> {}
            }
        }
        if (residence) {
            amounts.put(HOME_EQUITY, equity);
        }
        Boolean ownsHome = residence ? Boolean.TRUE : ownsNoHome ? Boolean.FALSE : null;
        List<String> names =
                notCompared.stream().map(k -> k.name().toLowerCase(Locale.ROOT)).toList();
        return new Household(Collections.unmodifiableMap(amounts), ownsHome, names);
    }
}
