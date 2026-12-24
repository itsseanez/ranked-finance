package com.rankedfinance.households;

import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.user.Household;
import com.rankedfinance.user.HouseholdRepository;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * The households package's public API for the peers package: the household's country and its
 * reference person. Public and in the package root, so Spring Modulith lets other features call it.
 */
@Service
public class HouseholdComparison {

    private final HouseholdRepository households;

    public HouseholdComparison(HouseholdRepository households) {
        this.households = households;
    }

    /** The household's comparison settings, with the reference-person fallback applied. */
    public ComparisonSettings of(UUID householdId) {
        Household household =
                households
                        .find(householdId)
                        .orElseThrow(
                                () ->
                                        new ApiException(
                                                ErrorCode.NOT_FOUND, "Household not found."));
        return new ComparisonSettings(
                household.country(), households.effectiveReferenceUserId(householdId).orElse(null));
    }
}
