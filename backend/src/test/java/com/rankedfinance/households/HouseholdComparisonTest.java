package com.rankedfinance.households;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.user.AboutYou;
import com.rankedfinance.user.ComparisonPerson;
import com.rankedfinance.user.Role;
import java.math.BigDecimal;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Who the household is compared with (spec, Everything automatic after joining): the reference
 * person is the oldest admin or member with a birth year, a couple follows the living situations,
 * and income before tax adds up the admins' and members'. People come in oldest membership first,
 * as {@code HouseholdRepository.comparisonPeople} lists them.
 */
class HouseholdComparisonTest {

    private static ComparisonPerson person(String name, Role role, Integer birthYear) {
        return person(name, role, birthYear, null, null);
    }

    private static ComparisonPerson person(
            String name, Role role, Integer birthYear, String living, String income) {
        return new ComparisonPerson(
                UUID.randomUUID(),
                name,
                role,
                new AboutYou(
                        birthYear, null, living, income == null ? null : new BigDecimal(income)));
    }

    @Test
    void referenceIsOldestWithBirthYear() {
        // The 1990 person joined first; the 1980 person is older.
        ComparisonPerson sam = person("Sam", Role.ADMIN, 1990);
        ComparisonPerson ann = person("Ann", Role.MEMBER, 1980);
        ComparisonPerson lee = person("Lee", Role.ADMIN, null);

        assertThat(HouseholdComparison.pick(List.of(sam, ann, lee))).contains(ann);
    }

    @Test
    void tieGoesToLongestStanding() {
        ComparisonPerson first = person("First", Role.MEMBER, 1985);
        ComparisonPerson second = person("Second", Role.ADMIN, 1985);

        assertThat(HouseholdComparison.pick(List.of(first, second))).contains(first);
    }

    @Test
    void guestIsNeverReference() {
        ComparisonPerson guest = person("Gil", Role.GUEST, 1950);
        ComparisonPerson ann = person("Ann", Role.ADMIN, 1980);

        assertThat(HouseholdComparison.pick(List.of(guest, ann))).contains(ann);
        assertThat(HouseholdComparison.pick(List.of(guest))).isEmpty();
    }

    @Test
    void noBirthYearsMeansAllHouseholds() {
        assertThat(
                        HouseholdComparison.pick(
                                List.of(
                                        person("Ann", Role.ADMIN, null),
                                        person("Sam", Role.MEMBER, null))))
                .isEmpty();
        assertThat(HouseholdComparison.pick(List.of())).isEmpty();
    }

    @Test
    void coupleWhenReferenceLivesWithPartner() {
        ComparisonPerson ann = person("Ann", Role.ADMIN, 1980, "partner", null);
        ComparisonPerson sam = person("Sam", Role.MEMBER, 1990, "alone", null);

        assertThat(HouseholdComparison.couple(List.of(sam, ann))).isTrue();
    }

    @Test
    void coupleWhenTwoMembersSayPartner() {
        // The reference person (Ann, the oldest) lives alone; two others say partner.
        ComparisonPerson ann = person("Ann", Role.ADMIN, 1970, "alone", null);
        ComparisonPerson sam = person("Sam", Role.MEMBER, 1990, "partner", null);
        ComparisonPerson lee = person("Lee", Role.MEMBER, null, "partner", null);

        assertThat(HouseholdComparison.couple(List.of(ann, sam, lee))).isTrue();
    }

    @Test
    void singleOtherwise() {
        ComparisonPerson ann = person("Ann", Role.ADMIN, 1970, "alone", null);
        ComparisonPerson sam = person("Sam", Role.MEMBER, 1990, "partner", null);
        // A guest's partner doesn't count: guests own no money here.
        ComparisonPerson gil = person("Gil", Role.GUEST, 1960, "partner", null);

        assertThat(HouseholdComparison.couple(List.of(ann, sam, gil))).isFalse();
        assertThat(HouseholdComparison.couple(List.of())).isFalse();
    }

    @Test
    void guestIncomeNeverCounts() {
        ComparisonPerson ann = person("Ann", Role.ADMIN, null, null, "80000.00");
        ComparisonPerson sam = person("Sam", Role.MEMBER, null, null, null);
        ComparisonPerson gil = person("Gil", Role.GUEST, null, null, "50000.00");

        GrossIncome income = HouseholdComparison.grossIncome(List.of(ann, sam, gil));

        assertThat(income.total()).isEqualByComparingTo("80000.00");
        assertThat(income.includedNames()).containsExactly("Ann");
        assertThat(income.missingNames()).containsExactly("Sam");
    }

    @Test
    void grossIncomeIsNullWhenNobodyEnteredOne() {
        GrossIncome income =
                HouseholdComparison.grossIncome(
                        List.of(
                                person("Ann", Role.ADMIN, 1980),
                                person("Gil", Role.GUEST, null, null, "50000.00")));

        assertThat(income.total()).isNull();
        assertThat(income.includedNames()).isEmpty();
        assertThat(income.missingNames()).containsExactly("Ann");
    }

    @Test
    void zeroIncomeIsIncluded() {
        GrossIncome income =
                HouseholdComparison.grossIncome(
                        List.of(
                                person("Ann", Role.ADMIN, null, null, "0.00"),
                                person("Sam", Role.MEMBER, null, null, "42000.50")));

        assertThat(income.total()).isEqualByComparingTo("42000.50");
        assertThat(income.includedNames()).containsExactly("Ann", "Sam");
        assertThat(income.missingNames()).isEmpty();
    }
}
