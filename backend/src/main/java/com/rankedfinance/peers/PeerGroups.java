package com.rankedfinance.peers;

import com.rankedfinance.user.AboutYou;
import java.util.ArrayList;
import java.util.List;

/**
 * Who the household is compared with (spec, Who the household is compared with). Pure: the
 * reference person's About you and the current year go in, a group and its fallback chain come out.
 *
 * <p>The pipeline leaves out every group with too few survey households (100 for a rank share, 200
 * for a percentile), so the first group in a chain that has rows is the one to use.
 */
final class PeerGroups {

    static final String RANK_SHARE = "rank_share";
    static final String NET_WORTH = "net_worth";
    static final String INCOME = "income_after_tax";

    private static final String COUPLE = "couple";
    private static final String SINGLE = "single";

    private PeerGroups() {}

    /**
     * The group the reference person's About you implies. No birth year: all U.S. households. A
     * couple ({@code couple}: the reference person lives with a partner, or two admins or members
     * say they do; HouseholdComparison decides) or with a partner: couples. With parents:
     * unpartnered adults, person-level. On their own or with roommates: singles. Singles are split
     * by sex unless it's "prefer not to say". No living situation: everyone in the age band.
     */
    static PeerGroup requested(AboutYou ref, boolean couple, int currentYear) {
        if (ref.birthYear() == null) {
            return PeerGroup.ALL_HOUSEHOLDS;
        }
        String band = ageBand(currentYear - ref.birthYear());
        if (couple) {
            return new PeerGroup(band, COUPLE, PeerGroup.HOUSEHOLD);
        }
        String living = ref.livingSituation();
        if (living == null) {
            return new PeerGroup(band, PeerGroup.ALL, PeerGroup.HOUSEHOLD);
        }
        if (living.equals("partner")) {
            return new PeerGroup(band, COUPLE, PeerGroup.HOUSEHOLD);
        }
        String single = ref.sex() == null ? SINGLE : SINGLE + "_" + ref.sex();
        String unit = living.equals("parents") ? PeerGroup.PERSON : PeerGroup.HOUSEHOLD;
        return new PeerGroup(band, single, unit);
    }

    /** The SCF's standard age bands; the age is this year minus the birth year. */
    static String ageBand(int age) {
        if (age < 35) {
            return "under_35";
        }
        if (age < 45) {
            return "35_44";
        }
        if (age < 55) {
            return "45_54";
        }
        if (age < 65) {
            return "55_64";
        }
        if (age < 75) {
            return "65_74";
        }
        return "75_plus";
    }

    /**
     * The groups to try for one metric, the requested one first: singles of one sex → singles of
     * both sexes → everyone in the age band → everyone. Person-level groups take the same steps in
     * person rows, then end at all households. SCF has no person rows, so for rank shares a
     * person-level group starts from the matching household singles.
     */
    static List<PeerGroup> chain(PeerGroup requested, String metric) {
        PeerGroup start = requested;
        if (metric.equals(RANK_SHARE) && requested.unit().equals(PeerGroup.PERSON)) {
            start =
                    new PeerGroup(
                            requested.ageBand(), requested.householdType(), PeerGroup.HOUSEHOLD);
        }
        List<PeerGroup> chain = new ArrayList<>();
        String band = start.ageBand();
        String type = start.householdType();
        String unit = start.unit();
        chain.add(start);
        if (type.startsWith(SINGLE + "_")) {
            chain.add(new PeerGroup(band, SINGLE, unit));
        }
        if (!type.equals(PeerGroup.ALL)) {
            chain.add(new PeerGroup(band, PeerGroup.ALL, unit));
        }
        if (!band.equals(PeerGroup.ALL)) {
            chain.add(new PeerGroup(PeerGroup.ALL, PeerGroup.ALL, unit));
        }
        if (unit.equals(PeerGroup.PERSON)) {
            chain.add(PeerGroup.ALL_HOUSEHOLDS);
        }
        return List.copyOf(chain);
    }
}
