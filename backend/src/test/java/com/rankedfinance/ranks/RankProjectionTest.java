package com.rankedfinance.ranks;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.within;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.EnumMap;
import java.util.Map;
import java.util.OptionalInt;
import org.junit.jupiter.api.Test;

class RankProjectionTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 11);

    private static BigDecimal d(String s) {
        return new BigDecimal(s);
    }

    /** Every rank reached except the ones a test sets. */
    private static Map<Rank, OwnProjection> allReached() {
        Map<Rank, OwnProjection> own = new EnumMap<>(Rank.class);
        for (Rank r : Rank.values()) {
            own.put(r, OwnProjection.reached());
        }
        return own;
    }

    // monthsAtPace

    @Test
    void wholeMonthsAtPace() {
        assertThat(RankProjection.monthsAtPace(d("1000"), d("9000"), d("1000")))
                .isEqualTo(OptionalInt.of(8));
    }

    @Test
    void partialMonthsRoundUp() {
        // 8000 / 1500 = 5.33, so 6.
        assertThat(RankProjection.monthsAtPace(d("1000"), d("9000"), d("1500")))
                .isEqualTo(OptionalInt.of(6));
    }

    @Test
    void atOrAboveTheTargetIsZeroMonths() {
        assertThat(RankProjection.monthsAtPace(d("9000"), d("9000"), d("100")))
                .isEqualTo(OptionalInt.of(0));
        assertThat(RankProjection.monthsAtPace(d("9500"), d("9000"), d("0")))
                .isEqualTo(OptionalInt.of(0));
    }

    @Test
    void noPaceOrFallingPaceIsEmpty() {
        assertThat(RankProjection.monthsAtPace(d("1000"), d("9000"), d("0"))).isEmpty();
        assertThat(RankProjection.monthsAtPace(d("1000"), d("9000"), d("-50"))).isEmpty();
    }

    @Test
    void beyondFiftyYearsIsNoPace() {
        assertThat(RankProjection.monthsAtPace(d("0"), d("1000000"), d("1"))).isEmpty();
    }

    @Test
    void exactlySixHundredMonthsIsStillReachable() {
        assertThat(RankProjection.monthsAtPace(d("0"), d("600"), d("1")))
                .isEqualTo(OptionalInt.of(600));
        assertThat(RankProjection.monthsAtPace(d("0"), d("601"), d("1"))).isEmpty();
    }

    // monthsWithGrowth

    @Test
    void growthAloneCanReachTheTarget() {
        OptionalInt months =
                RankProjection.monthsWithGrowth(
                        d("100000"), d("0"), d("0"), d("0"), d("0.05"), d("110000"));
        assertThat(months).isPresent();
        assertThat(months.getAsInt()).isCloseTo(24, within(1));

        assertThat(
                        RankProjection.monthsWithGrowth(
                                d("0"), d("0"), d("0"), d("0"), d("0.05"), d("110000")))
                .isEmpty();
    }

    @Test
    void growthAppliesOnlyToTheInvestedPart() {
        // 100000 sitting in cash never grows, so with no additions it never gets there.
        assertThat(
                        RankProjection.monthsWithGrowth(
                                d("0"), d("100000"), d("0"), d("0"), d("0.05"), d("110000")))
                .isEmpty();
    }

    @Test
    void additionsCountForBothParts() {
        // No growth: 1000 + 1000 a month closes a 10000 gap in 5 months.
        assertThat(
                        RankProjection.monthsWithGrowth(
                                d("0"), d("0"), d("1000"), d("1000"), d("0"), d("10000")))
                .isEqualTo(OptionalInt.of(5));
    }

    @Test
    void alreadyAtTheTargetWithGrowthIsZeroMonths() {
        assertThat(
                        RankProjection.monthsWithGrowth(
                                d("60000"), d("50000"), d("0"), d("0"), d("0.05"), d("110000")))
                .isEqualTo(OptionalInt.of(0));
    }

    // stack

    @Test
    void aHigherRankWaitsForTheLowerOnes() {
        Map<Rank, OwnProjection> own = allReached();
        own.put(Rank.GOLD, OwnProjection.inMonths(6));
        own.put(Rank.PLATINUM, OwnProjection.inMonths(3));
        own.put(Rank.DIAMOND, OwnProjection.inMonths(10));

        Map<Rank, Projection> stacked = RankProjection.stack(own, TODAY);

        assertThat(stacked.get(Rank.GOLD))
                .isEqualTo(new Projection(ProjectionOutcome.PROJECTED, TODAY.plusMonths(6)));
        assertThat(stacked.get(Rank.PLATINUM).projectedOn())
                .isEqualTo(stacked.get(Rank.GOLD).projectedOn());
        assertThat(stacked.get(Rank.DIAMOND))
                .isEqualTo(new Projection(ProjectionOutcome.PROJECTED, TODAY.plusMonths(10)));
    }

    @Test
    void aGrowingDebtStopsTheLadder() {
        Map<Rank, OwnProjection> own = allReached();
        own.put(Rank.SILVER, OwnProjection.noPace());
        own.put(Rank.GOLD, OwnProjection.inMonths(2));
        own.put(Rank.PLATINUM, OwnProjection.unknown());
        own.put(Rank.DIAMOND, OwnProjection.inMonths(40));
        own.put(Rank.MASTER, OwnProjection.inMonths(80));
        own.put(Rank.GRANDMASTER, OwnProjection.inMonths(120));
        own.put(Rank.LEGEND, OwnProjection.inMonths(200));

        Map<Rank, Projection> stacked = RankProjection.stack(own, TODAY);

        assertThat(stacked.get(Rank.SILVER).outcome()).isEqualTo(ProjectionOutcome.NO_PACE);
        for (Rank r :
                new Rank[] {
                    Rank.GOLD,
                    Rank.PLATINUM,
                    Rank.DIAMOND,
                    Rank.MASTER,
                    Rank.GRANDMASTER,
                    Rank.LEGEND
                }) {
            assertThat(stacked.get(r))
                    .as(r.key())
                    .isEqualTo(new Projection(ProjectionOutcome.NO_PACE, null));
        }
    }

    @Test
    void aLowerUnknownMakesHigherRanksUnknownUnlessTheyHaveNoPace() {
        Map<Rank, OwnProjection> own = allReached();
        own.put(Rank.BRONZE, OwnProjection.unknown());
        own.put(Rank.SILVER, OwnProjection.inMonths(4));
        own.put(Rank.GOLD, OwnProjection.noPace());
        own.put(Rank.PLATINUM, OwnProjection.inMonths(5));
        own.put(Rank.LEGEND, OwnProjection.inMonths(300));

        Map<Rank, Projection> stacked = RankProjection.stack(own, TODAY);

        assertThat(stacked.get(Rank.BRONZE).outcome()).isEqualTo(ProjectionOutcome.UNKNOWN);
        assertThat(stacked.get(Rank.SILVER))
                .isEqualTo(new Projection(ProjectionOutcome.UNKNOWN, null));
        assertThat(stacked.get(Rank.GOLD))
                .isEqualTo(new Projection(ProjectionOutcome.NO_PACE, null));
        // NO_PACE wins over UNKNOWN for everything above Gold.
        assertThat(stacked.get(Rank.PLATINUM).outcome()).isEqualTo(ProjectionOutcome.NO_PACE);
        assertThat(stacked.get(Rank.LEGEND).outcome()).isEqualTo(ProjectionOutcome.NO_PACE);
    }

    @Test
    void reachedRanksDoNotHoldAnythingBack() {
        // Iron to Silver are held (each met with every rank below met), so they add no date.
        Map<Rank, OwnProjection> own = allReached();
        own.put(Rank.GOLD, OwnProjection.inMonths(2));

        Map<Rank, Projection> stacked = RankProjection.stack(own, TODAY);

        assertThat(stacked.get(Rank.SILVER))
                .isEqualTo(new Projection(ProjectionOutcome.REACHED, null));
        assertThat(stacked.get(Rank.GOLD))
                .isEqualTo(new Projection(ProjectionOutcome.PROJECTED, TODAY.plusMonths(2)));
        // Platinum's own rule is met, but it isn't held until Gold is: Gold's date.
        assertThat(stacked.get(Rank.PLATINUM))
                .isEqualTo(
                        new Projection(
                                ProjectionOutcome.PROJECTED, TODAY.plusMonths(2), Rank.GOLD));
    }

    @Test
    void aReachedRankStaysReachedBelowANoPaceOne() {
        // Only ranks above a no-pace rank lose their "reached": Bronze, below it, is still held.
        Map<Rank, OwnProjection> own = allReached();
        own.put(Rank.SILVER, OwnProjection.noPace());

        Map<Rank, Projection> stacked = RankProjection.stack(own, TODAY);

        assertThat(stacked.get(Rank.IRON).outcome()).isEqualTo(ProjectionOutcome.REACHED);
        assertThat(stacked.get(Rank.BRONZE).outcome()).isEqualTo(ProjectionOutcome.REACHED);
        assertThat(stacked.get(Rank.SILVER).outcome()).isEqualTo(ProjectionOutcome.NO_PACE);
    }

    @Test
    void anOwnMetRankAboveAnUnreachedOneIsDatedByIt() {
        Map<Rank, OwnProjection> own = allReached();
        own.put(Rank.SILVER, OwnProjection.inMonths(4));

        Map<Rank, Projection> stacked = RankProjection.stack(own, TODAY);

        LocalDate silver = TODAY.plusMonths(4);
        assertThat(stacked.get(Rank.SILVER))
                .isEqualTo(new Projection(ProjectionOutcome.PROJECTED, silver));
        // Diamond's own rule is met today, but you'd hold it only once Silver is reached.
        assertThat(stacked.get(Rank.DIAMOND))
                .isEqualTo(new Projection(ProjectionOutcome.PROJECTED, silver, Rank.SILVER));
        assertThat(stacked.get(Rank.LEGEND))
                .isEqualTo(new Projection(ProjectionOutcome.PROJECTED, silver, Rank.SILVER));
    }

    @Test
    void anOwnMetRankNamesTheRankThatUnlocksIt() {
        Map<Rank, OwnProjection> own = allReached();
        own.put(Rank.SILVER, OwnProjection.inMonths(2));
        own.put(Rank.PLATINUM, OwnProjection.inMonths(4));

        Map<Rank, Projection> stacked = RankProjection.stack(own, TODAY);

        // Gold's own rule is met: it comes with Silver. Diamond and Master come with Platinum.
        assertThat(stacked.get(Rank.GOLD).unlocksWith()).isEqualTo(Rank.SILVER);
        assertThat(stacked.get(Rank.DIAMOND).unlocksWith()).isEqualTo(Rank.PLATINUM);
        assertThat(stacked.get(Rank.MASTER).unlocksWith()).isEqualTo(Rank.PLATINUM);
        // A rank still working on its own number, or one already held, names nothing.
        assertThat(stacked.get(Rank.PLATINUM).unlocksWith()).isNull();
        assertThat(stacked.get(Rank.BRONZE).unlocksWith()).isNull();
    }

    @Test
    void anOwnMetRankAboveANoPaceOneIsNoPace() {
        Map<Rank, OwnProjection> own = allReached();
        own.put(Rank.BRONZE, OwnProjection.unknown());
        own.put(Rank.SILVER, OwnProjection.noPace());

        Map<Rank, Projection> stacked = RankProjection.stack(own, TODAY);

        assertThat(stacked.get(Rank.GOLD))
                .isEqualTo(new Projection(ProjectionOutcome.NO_PACE, null, Rank.SILVER));
        assertThat(stacked.get(Rank.LEGEND))
                .isEqualTo(new Projection(ProjectionOutcome.NO_PACE, null, Rank.SILVER));
    }

    @Test
    void anOwnMetRankAboveAnUnknownOneIsUnknown() {
        Map<Rank, OwnProjection> own = allReached();
        own.put(Rank.GOLD, OwnProjection.unknown());

        Map<Rank, Projection> stacked = RankProjection.stack(own, TODAY);

        assertThat(stacked.get(Rank.PLATINUM))
                .isEqualTo(new Projection(ProjectionOutcome.UNKNOWN, null, Rank.GOLD));
    }

    @Test
    void datesAreTodayPlusWholeMonths() {
        LocalDate endOfJanuary = LocalDate.of(2027, 1, 31);
        Map<Rank, OwnProjection> own = allReached();
        own.put(Rank.BRONZE, OwnProjection.inMonths(1));
        own.put(Rank.GOLD, OwnProjection.inMonths(13));

        Map<Rank, Projection> stacked = RankProjection.stack(own, endOfJanuary);

        // plusMonths clamps to the last valid day: Jan 31 + 1 month = Feb 28.
        assertThat(stacked.get(Rank.BRONZE).projectedOn()).isEqualTo(LocalDate.of(2027, 2, 28));
        assertThat(stacked.get(Rank.GOLD).projectedOn()).isEqualTo(endOfJanuary.plusMonths(13));
    }

    @Test
    void aMissingRankIsUnknown() {
        Map<Rank, OwnProjection> own = allReached();
        own.remove(Rank.BRONZE);
        own.put(Rank.SILVER, OwnProjection.inMonths(3));

        Map<Rank, Projection> stacked = RankProjection.stack(own, TODAY);

        assertThat(stacked).containsOnlyKeys(Rank.values());
        assertThat(stacked.get(Rank.BRONZE).outcome()).isEqualTo(ProjectionOutcome.UNKNOWN);
        assertThat(stacked.get(Rank.SILVER).outcome()).isEqualTo(ProjectionOutcome.UNKNOWN);
    }
}
