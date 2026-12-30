package com.rankedfinance.households;

import com.rankedfinance.user.AboutYou;
import com.rankedfinance.user.Role;
import java.util.UUID;

/**
 * One person in the household: the name the household sees (no email) and their role.
 *
 * @param you whether this is the person asking
 * @param hasPhoto whether they have a profile photo ({@code GET /api/v1/people/{id}/photo})
 * @param photoVersion the photo's version, to add as {@code ?v=} so a change shows at once; null
 *     when there's no photo
 * @param about their About you, which everyone in the household can see; null when they haven't
 *     filled in any of it, and on your own row (yours is in Profile)
 */
public record PersonResponse(
        UUID id,
        String displayName,
        Role role,
        boolean you,
        boolean hasPhoto,
        String photoVersion,
        AboutYou about) {}
