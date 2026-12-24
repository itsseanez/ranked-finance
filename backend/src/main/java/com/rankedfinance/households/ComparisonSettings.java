package com.rankedfinance.households;

import java.util.UUID;

/**
 * What decides who a household is compared with (spec, Who the household is compared with).
 *
 * @param country {@code US} or {@code CA}; the comparison data covers the U.S. only for now
 * @param referenceUserId the person whose About you decides the group, the fallback applied (the
 *     stored reference person, else the longest-standing admin); null only for a household with no
 *     admin
 */
public record ComparisonSettings(String country, UUID referenceUserId) {}
