package com.rankedfinance.user;

import com.rankedfinance.errors.ApiException;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.Year;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;

/**
 * Reads and saves a person's About you. Only its owner saves it; everyone in their household can
 * see it (the people list in household settings), and the peers package reads it through {@link
 * #forUser} to place the household's reference person in a group. Never shown outside the
 * household.
 */
@Service
public class AboutYouService {

    private static final int EARLIEST_BIRTH_YEAR = 1900;

    /** The largest amount numeric(14,2) holds. */
    private static final BigDecimal MAX_INCOME = new BigDecimal("999999999999.99");

    private static final Set<String> SEXES = Set.of("male", "female");
    private static final Set<String> LIVING_SITUATIONS =
            Set.of("alone", "partner", "parents", "other");

    private final UserRepository users;
    private final Clock clock;

    public AboutYouService(UserRepository users, Clock clock) {
        this.users = users;
        this.clock = clock;
    }

    /** The person's About you; {@link AboutYou#EMPTY} for a person who isn't there. */
    public AboutYou forUser(UUID userId) {
        return users.aboutYou(userId).orElse(AboutYou.EMPTY);
    }

    /**
     * Replaces the person's About you (a field left null is cleared) and returns it. An unknown
     * value, a birth year before 1900 or after this year, or an income below 0 or with more than
     * two decimal places, is 400 validation_failed naming the field.
     */
    AboutYou save(UUID userId, AboutYou about) {
        Integer year = about.birthYear();
        int thisYear = Year.now(clock).getValue();
        if (year != null && (year < EARLIEST_BIRTH_YEAR || year > thisYear)) {
            throw ApiException.invalidField(
                    "birthYear",
                    "Birth year must be between " + EARLIEST_BIRTH_YEAR + " and " + thisYear + ".");
        }
        if (about.sex() != null && !SEXES.contains(about.sex())) {
            throw ApiException.invalidField("sex", "Use male, female, or leave it empty.");
        }
        if (about.livingSituation() != null
                && !LIVING_SITUATIONS.contains(about.livingSituation())) {
            throw ApiException.invalidField(
                    "livingSituation", "Use alone, partner, parents, or other.");
        }
        BigDecimal income = about.grossIncomeYearly();
        if (income != null
                && (income.signum() < 0
                        || income.stripTrailingZeros().scale() > 2
                        || income.compareTo(MAX_INCOME) > 0)) {
            throw ApiException.invalidField(
                    "grossIncomeYearly", "Enter a yearly amount in dollars and cents, 0 or more.");
        }
        users.setAboutYou(userId, about);
        return forUser(userId);
    }
}
