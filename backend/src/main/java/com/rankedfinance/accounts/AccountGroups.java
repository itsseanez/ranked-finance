package com.rankedfinance.accounts;

import java.util.List;

/**
 * The type section an account belongs to on Accounts and in net worth: cash, investments, credit
 * cards, loans, or property. Debt splits by its debt type; a debt with no type is a loan.
 */
public final class AccountGroups {

    /** Every group key, in the order Accounts lists them. */
    public static final List<String> KEYS =
            List.of("cash", "investments", "credit_cards", "loans", "property");

    private AccountGroups() {}

    public static String of(AccountKind kind, DebtType debtType) {
        // A switch over an enum must cover every value, so a new kind can't be forgotten here.
        return switch (kind) {
            case CASH -> "cash";
            case INVESTMENT, RETIREMENT, HSA, CRYPTO -> "investments";
            case DEBT -> debtType == DebtType.CARD ? "credit_cards" : "loans";
            case PROPERTY, OTHER_ASSET -> "property";
        };
    }
}
