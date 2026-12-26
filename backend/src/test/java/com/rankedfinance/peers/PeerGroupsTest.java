package com.rankedfinance.peers;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.user.AboutYou;
import java.util.List;
import org.junit.jupiter.api.Test;

/**
 * Who the household is compared with (spec, Who the household is compared with): the reference
 * person's About you and the current year in, a group and its fallback chain out.
 */
class PeerGroupsTest {

    private static final int YEAR = 2026;

    private static PeerGroup group(String ageBand, String householdType, String unit) {
        return new PeerGroup(ageBand, householdType, unit);
    }

    @Test
    void groupWithoutBirthYearIsAllHouseholds() {
        assertThat(PeerGroups.requested(new AboutYou(null, "female", "partner", null), false, YEAR))
                .isEqualTo(group("all", "all", "household"));
        assertThat(PeerGroups.requested(AboutYou.EMPTY, false, YEAR))
                .isEqualTo(PeerGroup.ALL_HOUSEHOLDS);
    }

    @Test
    void partnerIsCouple() {
        // Sex matters only for singles.
        assertThat(PeerGroups.requested(new AboutYou(1980, "male", "partner", null), false, YEAR))
                .isEqualTo(group("45_54", "couple", "household"));
        assertThat(PeerGroups.requested(new AboutYou(1980, null, "partner", null), false, YEAR))
                .isEqualTo(group("45_54", "couple", "household"));
    }

    // Two admins or members living with a partner make a couple even when the reference person
    // said otherwise; without a birth year there is no age band, so still all households.
    @Test
    void coupleFlagMakesCouple() {
        assertThat(PeerGroups.requested(new AboutYou(1985, "female", "alone", null), true, YEAR))
                .isEqualTo(group("35_44", "couple", "household"));
        assertThat(PeerGroups.requested(new AboutYou(2000, null, "parents", null), true, YEAR))
                .isEqualTo(group("under_35", "couple", "household"));
        assertThat(PeerGroups.requested(new AboutYou(1985, null, null, null), true, YEAR))
                .isEqualTo(group("35_44", "couple", "household"));
        assertThat(PeerGroups.requested(AboutYou.EMPTY, true, YEAR))
                .isEqualTo(PeerGroup.ALL_HOUSEHOLDS);
    }

    @Test
    void parentsUsesPersonUnit() {
        assertThat(PeerGroups.requested(new AboutYou(2000, "female", "parents", null), false, YEAR))
                .isEqualTo(group("under_35", "single_female", "person"));
        assertThat(PeerGroups.requested(new AboutYou(2000, null, "parents", null), false, YEAR))
                .isEqualTo(group("under_35", "single", "person"));
    }

    @Test
    void preferNotToSayUsesSingles() {
        assertThat(PeerGroups.requested(new AboutYou(1985, null, "alone", null), false, YEAR))
                .isEqualTo(group("35_44", "single", "household"));
        // With roommates counts as single.
        assertThat(PeerGroups.requested(new AboutYou(1985, "male", "other", null), false, YEAR))
                .isEqualTo(group("35_44", "single_male", "household"));
    }

    @Test
    void missingLivingSituationUsesAgeBandAll() {
        assertThat(PeerGroups.requested(new AboutYou(1970, "male", null, null), false, YEAR))
                .isEqualTo(group("55_64", "all", "household"));
    }

    @Test
    void ageFromCurrentYear() {
        assertThat(
                        PeerGroups.requested(new AboutYou(1991, null, null, null), false, 2026)
                                .ageBand())
                .isEqualTo("35_44");
        assertThat(
                        PeerGroups.requested(new AboutYou(1992, null, null, null), false, 2026)
                                .ageBand())
                .isEqualTo("under_35");
        assertThat(
                        PeerGroups.requested(new AboutYou(1992, null, null, null), false, 2027)
                                .ageBand())
                .isEqualTo("35_44");
        assertThat(
                        PeerGroups.requested(new AboutYou(1962, null, null, null), false, 2026)
                                .ageBand())
                .isEqualTo("55_64");
        assertThat(
                        PeerGroups.requested(new AboutYou(1952, null, null, null), false, 2026)
                                .ageBand())
                .isEqualTo("65_74");
        assertThat(
                        PeerGroups.requested(new AboutYou(1951, null, null, null), false, 2026)
                                .ageBand())
                .isEqualTo("75_plus");
    }

    @Test
    void chainForSingleWoman() {
        assertThat(
                        PeerGroups.chain(
                                group("35_44", "single_female", "household"), PeerGroups.NET_WORTH))
                .containsExactly(
                        group("35_44", "single_female", "household"),
                        group("35_44", "single", "household"),
                        group("35_44", "all", "household"),
                        group("all", "all", "household"));
        assertThat(PeerGroups.chain(group("75_plus", "couple", "household"), PeerGroups.INCOME))
                .containsExactly(
                        group("75_plus", "couple", "household"),
                        group("75_plus", "all", "household"),
                        group("all", "all", "household"));
        assertThat(PeerGroups.chain(PeerGroup.ALL_HOUSEHOLDS, PeerGroups.RANK_SHARE))
                .containsExactly(PeerGroup.ALL_HOUSEHOLDS);
    }

    @Test
    void rankShareChainForPersonUsesHouseholdSingles() {
        PeerGroup livingWithParents = group("under_35", "single_female", "person");
        assertThat(PeerGroups.chain(livingWithParents, PeerGroups.RANK_SHARE))
                .containsExactly(
                        group("under_35", "single_female", "household"),
                        group("under_35", "single", "household"),
                        group("under_35", "all", "household"),
                        group("all", "all", "household"));
        // Percentiles keep the person unit, then end at all households.
        assertThat(PeerGroups.chain(livingWithParents, PeerGroups.NET_WORTH))
                .containsExactly(
                        group("under_35", "single_female", "person"),
                        group("under_35", "single", "person"),
                        group("under_35", "all", "person"),
                        group("all", "all", "person"),
                        group("all", "all", "household"));
    }

    // CE and the SCF's newer rows have no person rows either, so they start from household
    // singles too instead of falling straight through to all households.
    @Test
    void surveyItemChainsForPersonUseHouseholdSingles() {
        PeerGroup livingWithParents = group("under_35", "single_female", "person");
        for (String metric :
                List.of(
                        PeerGroups.SPENDING_MEAN,
                        PeerGroups.DEBT_HOLDER_SHARE,
                        PeerGroups.ASSET,
                        PeerGroups.SAVED_SHARE)) {
            assertThat(PeerGroups.chain(livingWithParents, metric))
                    .as(metric)
                    .containsExactly(
                            group("under_35", "single_female", "household"),
                            group("under_35", "single", "household"),
                            group("under_35", "all", "household"),
                            group("all", "all", "household"));
        }
    }
}
