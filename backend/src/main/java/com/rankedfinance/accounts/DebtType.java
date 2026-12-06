package com.rankedfinance.accounts;

/** What a debt account is, which decides how the rank rules treat it. Stored lowercase. */
public enum DebtType {
    CARD,
    MORTGAGE,
    AUTO,
    STUDENT,
    OTHER;

    /**
     * The one mapping from a provider's normalized type and subtype strings (for example "credit" /
     * "credit card", or "loan" / "mortgage") to a debt type. Uses no provider class, so it works
     * for any provider that fills raw_type and raw_subtype. Anything unrecognized is OTHER.
     */
    public static DebtType fromProvider(String rawType, String rawSubtype) {
        if ("credit".equals(rawType)) {
            return CARD;
        }
        if (rawSubtype == null) {
            return OTHER;
        }
        return switch (rawSubtype) {
            case "mortgage", "home equity" -> MORTGAGE;
            case "auto" -> AUTO;
            case "student" -> STUDENT;
            default -> OTHER;
        };
    }
}
