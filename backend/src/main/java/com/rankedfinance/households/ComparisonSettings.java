package com.rankedfinance.households;

import java.util.UUID;

/**
 * What decides who a household is compared with (spec 5C-2, Everything automatic after joining).
 *
 * @param country {@code US} or {@code CA}; the comparison data covers the U.S. only for now
 * @param referenceUserId the person whose About you decides the group: the oldest admin or member
 *     with a birth year (ties go to the longest-standing); null when nobody has given one, so the
 *     household compares with all U.S. households
 * @param referenceName that person's display name, for "based on Alex"; null with no reference
 * @param couple true when the reference person lives with a partner, or two or more admins or
 *     members say they do
 */
public record ComparisonSettings(
        String country, UUID referenceUserId, String referenceName, boolean couple) {}
