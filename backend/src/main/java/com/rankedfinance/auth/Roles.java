package com.rankedfinance.auth;

/**
 * Spring Security role names, in one place so a typo can't quietly turn into a 403. Spring stores a
 * role as the authority "ROLE_" + name: {@code hasRole(ADMIN)} checks for "ROLE_ADMIN".
 *
 * <p>ADMIN, MEMBER and GUEST are the person's role in the current household. They aren't kept in
 * the session: CurrentHouseholdFilter reads them from {@code household_members} on every request.
 */
public final class Roles {

    /** An admin of the current household: everything, including people and household settings. */
    public static final String ADMIN = "ADMIN";

    /** A member of the current household: everything but people and household settings. */
    public static final String MEMBER = "MEMBER";

    /** A guest of the current household: read-only (SecurityConfig lists the exceptions). */
    public static final String GUEST = "GUEST";

    /** A setup session: registering the first passkey only (ADR 0013). */
    public static final String SETUP = "SETUP";

    /** An invite session: registering a new person's passkey only (InviteSession). */
    public static final String INVITE = "INVITE";

    private Roles() {}

    public static String authority(String role) {
        return "ROLE_" + role;
    }
}
