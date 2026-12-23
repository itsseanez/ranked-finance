package com.rankedfinance.user;

import com.rankedfinance.common.ViewScope;
import com.rankedfinance.errors.ApiException;
import java.util.UUID;

/**
 * Who is asking, as a controller parameter: the signed-in person, the household they are working
 * in, and their role there. Filled in by CurrentUserArgumentResolver from what
 * CurrentHouseholdFilter read from the database for this request.
 *
 * <p>{@code householdId} and {@code role} are null only when the person has no household; such a
 * person reaches only the few endpoints that let them create or join one.
 */
public record CurrentUser(UUID id, UUID householdId, Role role) {

    /**
     * The person a {@code scope} query value (Reports, Home) counts the accounts of: null for
     * {@code household} (the default), this person for {@code me}. Anything else, or {@code me}
     * from a guest (who owns no accounts), is a {@code validation_failed} on {@code scope}.
     */
    public UUID ownerFor(String scope) {
        if (ViewScope.parse(scope) == ViewScope.HOUSEHOLD) {
            return null;
        }
        if (role == Role.GUEST) {
            throw ApiException.invalidField("scope", "Guests see the household view only.");
        }
        return id;
    }
}
