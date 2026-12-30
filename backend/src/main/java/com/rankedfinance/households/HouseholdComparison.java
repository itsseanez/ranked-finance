package com.rankedfinance.households;

import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.user.ComparisonPerson;
import com.rankedfinance.user.Household;
import com.rankedfinance.user.HouseholdRepository;
import com.rankedfinance.user.Role;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * The households package's public API for the peers package: the household's country, its reference
 * person and couple rule, and its income before tax. Public and in the package root, so Spring
 * Modulith lets other features call it. Everything is worked out on each read from who is in the
 * household now (spec 5C-2, Everything automatic after joining), so joining, leaving, a role
 * change, or an About you edit shows the next time it's read.
 */
@Service
public class HouseholdComparison {

    private static final String PARTNER = "partner";

    private final HouseholdRepository households;

    public HouseholdComparison(HouseholdRepository households) {
        this.households = households;
    }

    /** The household's comparison settings; 404 for a household that doesn't exist. */
    public ComparisonSettings of(UUID householdId) {
        Household household =
                households
                        .find(householdId)
                        .orElseThrow(
                                () ->
                                        new ApiException(
                                                ErrorCode.NOT_FOUND, "Household not found."));
        List<ComparisonPerson> people = households.comparisonPeople(householdId);
        Optional<ComparisonPerson> reference = pick(people);
        return new ComparisonSettings(
                household.country(),
                reference.map(ComparisonPerson::userId).orElse(null),
                reference.map(ComparisonPerson::displayName).orElse(null),
                couple(people));
    }

    /** The household's income before tax, from its admins and members. */
    public GrossIncome grossIncome(UUID householdId) {
        return grossIncome(households.comparisonPeople(householdId));
    }

    /**
     * The reference person: the oldest admin or member with a birth year (the smallest year); a tie
     * goes to whoever has been in the household longest, which is the earlier one in {@code people}
     * (oldest membership first). Empty when nobody has given a birth year.
     */
    static Optional<ComparisonPerson> pick(List<ComparisonPerson> people) {
        ComparisonPerson oldest = null;
        for (ComparisonPerson p : people) {
            Integer year = p.about().birthYear();
            if (owner(p) && year != null && (oldest == null || year < oldest.about().birthYear())) {
                oldest = p;
            }
        }
        return Optional.ofNullable(oldest);
    }

    /**
     * A couple when the reference person lives with a partner, or when two or more admins or
     * members say they do (each may have filled in About you differently); else single.
     */
    static boolean couple(List<ComparisonPerson> people) {
        boolean referenceHasPartner =
                pick(people).map(p -> PARTNER.equals(p.about().livingSituation())).orElse(false);
        long withPartner =
                people.stream()
                        .filter(HouseholdComparison::owner)
                        .filter(p -> PARTNER.equals(p.about().livingSituation()))
                        .count();
        return referenceHasPartner || withPartner >= 2;
    }

    /** The sum of the admins' and members' income before tax, and who has and hasn't entered it. */
    static GrossIncome grossIncome(List<ComparisonPerson> people) {
        BigDecimal total = null;
        List<String> included = new ArrayList<>();
        List<String> missing = new ArrayList<>();
        for (ComparisonPerson p : people) {
            if (!owner(p)) {
                continue;
            }
            BigDecimal income = p.about().grossIncomeYearly();
            if (income == null) {
                missing.add(p.displayName());
            } else {
                total = total == null ? income : total.add(income);
                included.add(p.displayName());
            }
        }
        return new GrossIncome(total, List.copyOf(included), List.copyOf(missing));
    }

    /** Admins and members own the household's money; guests don't. */
    private static boolean owner(ComparisonPerson p) {
        return p.role() == Role.ADMIN || p.role() == Role.MEMBER;
    }
}
