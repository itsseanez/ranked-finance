package com.rankedfinance.plan;

import java.util.Locale;

/** How an income source pays, which decides whether its amount is steady and can be worked up. */
public enum IncomeType {
    SALARY,
    HOURLY,
    TIPS,
    COMMISSION,
    PER_DIEM,
    GIG,
    OTHER;

    /** The lower-case wire value, such as {@code per_diem}. */
    public String key() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** The type for an exact wire value; throws on anything else, null included. */
    public static IncomeType of(String key) {
        for (IncomeType type : values()) {
            if (type.key().equals(key)) {
                return type;
            }
        }
        throw new IllegalArgumentException("Unknown income type");
    }

    /** True when the amount changes from one payday to the next. */
    public boolean isVariable() {
        return this != SALARY;
    }

    /** True when picking up more hours, shifts, or jobs pays more. */
    public boolean supportsExtraWork() {
        return switch (this) {
            case HOURLY, TIPS, GIG, PER_DIEM -> true;
            case SALARY, COMMISSION, OTHER -> false;
        };
    }
}
