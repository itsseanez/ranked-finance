package com.rankedfinance.user;

import java.util.UUID;

/**
 * Who is asking, as a controller parameter: the signed-in person, the household they are working
 * in, and their role there. Filled in by CurrentUserArgumentResolver from what
 * CurrentHouseholdFilter read from the database for this request.
 *
 * <p>{@code householdId} and {@code role} are null only when the person has no household; such a
 * person reaches only the few endpoints that let them create or join one.
 */
public record CurrentUser(UUID id, UUID householdId, Role role) {}
