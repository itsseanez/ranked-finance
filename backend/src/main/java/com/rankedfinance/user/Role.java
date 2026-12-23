package com.rankedfinance.user;

import java.util.Locale;

/** A person's role in one household. Stored lowercase in {@code household_members.role}. */
public enum Role {
    ADMIN,
    MEMBER,
    GUEST;

    /** The value stored in the database. */
    public String db() {
        return name().toLowerCase(Locale.ROOT);
    }

    public static Role fromDb(String value) {
        return valueOf(value.toUpperCase(Locale.ROOT));
    }
}
