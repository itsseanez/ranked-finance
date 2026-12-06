package com.rankedfinance.accounts;

public enum AccountKind {
    CASH,
    INVESTMENT,
    RETIREMENT,
    HSA,
    CRYPTO,
    DEBT,
    PROPERTY,
    OTHER_ASSET;

    /** The Home card the kind belongs to: cash, investments, liabilities, or property. */
    public String group() {
        // A switch over an enum must cover every value, so a new kind can't be forgotten here.
        return switch (this) {
            case CASH -> "cash";
            case INVESTMENT, RETIREMENT, HSA, CRYPTO -> "investments";
            case DEBT -> "liabilities";
            case PROPERTY, OTHER_ASSET -> "property";
        };
    }
}
