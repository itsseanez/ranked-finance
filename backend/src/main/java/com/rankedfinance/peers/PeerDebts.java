package com.rankedfinance.peers;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.DebtType;
import com.rankedfinance.accounts.NetWorthCounting;
import com.rankedfinance.ranks.CardDebt;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** The household's debts today, one total per SCF row (spec, Debt vs peers). Pure. */
final class PeerDebts {

    static final String CARD = "card";
    static final String AUTO = "auto";
    static final String STUDENT = "student";
    static final String MORTGAGE = "mortgage";
    static final String OTHER = "other";

    /** The rows, in display order. */
    static final List<String> ROWS = List.of(CARD, AUTO, STUDENT, MORTGAGE, OTHER);

    private PeerDebts() {}

    /**
     * Each row's balance today, every row present (0.00 when none). Only accounts {@link
     * NetWorthCounting#counted} accepts are read, and only balances the ranks count as debt: a card
     * paid in full is a bill (SCF's CCBAL is what's left after the last payment). A mortgage linked
     * from a property that isn't the primary residence is investment-property debt and goes to
     * "other", as in the Platinum rule; a home equity line is filed as a mortgage and stays there.
     */
    static Map<String, BigDecimal> household(List<Account> shared, String home, LocalDate today) {
        Set<UUID> rentalLoans = new HashSet<>();
        for (Account a : shared) {
            if (a.kind() == AccountKind.PROPERTY
                    && !a.primaryResidence()
                    && a.linkedLoanId() != null) {
                rentalLoans.add(a.linkedLoanId());
            }
        }
        Map<String, BigDecimal> rows = new LinkedHashMap<>();
        for (String row : ROWS) {
            rows.put(row, BigDecimal.ZERO.setScale(2));
        }
        for (Account a : shared) {
            if (a.kind() != AccountKind.DEBT
                    || a.balance() == null
                    || !NetWorthCounting.counted(a, home, today)) {
                continue;
            }
            DebtType type = a.debtType() == null ? DebtType.OTHER : a.debtType();
            boolean isDebt =
                    CardDebt.isDebt(
                            type,
                            a.balance(),
                            a.paysInFull(),
                            a.lastStatementBalance(),
                            a.lastPaymentAmount(),
                            a.lastStatementInterest());
            if (!isDebt) {
                continue;
            }
            // A switch expression picks one value per case, like an object lookup in JavaScript.
            String row =
                    switch (type) {
                        case CARD -> CARD;
                        case AUTO -> AUTO;
                        case STUDENT -> STUDENT;
                        case MORTGAGE -> rentalLoans.contains(a.id()) ? OTHER : MORTGAGE;
                        case OTHER -> OTHER;
                    };
            rows.merge(row, a.balance(), BigDecimal::add);
        }
        return Collections.unmodifiableMap(rows);
    }
}
