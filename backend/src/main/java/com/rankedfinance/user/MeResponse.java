package com.rankedfinance.user;

import java.util.List;
import java.util.UUID;

/**
 * Who is signed in. The frontend uses it to show the user's name, to detect an expired session, to
 * send the browser's time zone when it differs from {@code timeZone}, and to fill the household
 * switcher.
 *
 * @param timeZone the current household's time zone; null until its first admin's browser sets it,
 *     or when the person has no household
 * @param household the household this session works in; null when the person has none
 * @param role the person's role there; null when they have no household
 * @param households every household the person belongs to, oldest membership first
 * @param hasPhoto whether they have a profile photo ({@code GET /api/v1/people/{id}/photo})
 * @param photoVersion the photo's version, to add as {@code ?v=} so a change shows at once; null
 *     when there's no photo
 */
public record MeResponse(
        UUID id,
        String displayName,
        String email,
        String timeZone,
        HouseholdSummary household,
        Role role,
        List<HouseholdMembership> households,
        boolean hasPhoto,
        String photoVersion) {

    /** The current household. */
    public record HouseholdSummary(UUID id, String name) {}

    /** One household the person belongs to, with their role in it. */
    public record HouseholdMembership(UUID id, String name, Role role) {}
}
