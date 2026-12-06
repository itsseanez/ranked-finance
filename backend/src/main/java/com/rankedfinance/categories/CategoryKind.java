package com.rankedfinance.categories;

public enum CategoryKind {
    SPENDING,
    INCOME,
    TRANSFER;

    /** The value stored in the database. */
    public String dbValue() {
        return name().toLowerCase(java.util.Locale.ROOT);
    }

    public static CategoryKind fromDb(String value) {
        return valueOf(value.toUpperCase(java.util.Locale.ROOT));
    }
}
