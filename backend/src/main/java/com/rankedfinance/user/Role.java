package com.rankedfinance.user;

import com.fasterxml.jackson.annotation.JsonValue;
import java.util.Locale;

/** A person's role in one household. Stored lowercase in {@code household_members.role}. */
public enum Role {
    ADMIN,
    MEMBER,
    GUEST;

    /** The value stored in the database, and sent in JSON ({@code @JsonValue}). */
    @JsonValue
    public String db() {
        return name().toLowerCase(Locale.ROOT);
    }

    /** Spring Security's authority for this role, such as {@code ROLE_ADMIN} (see auth.Roles). */
    public String authority() {
        return "ROLE_" + name();
    }

    public static Role fromDb(String value) {
        return valueOf(value.toUpperCase(Locale.ROOT));
    }
}
