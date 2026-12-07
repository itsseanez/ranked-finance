package com.rankedfinance.ranks;

import static com.rankedfinance.accounts.DebtType.AUTO;
import static com.rankedfinance.accounts.DebtType.CARD;
import static com.rankedfinance.accounts.DebtType.MORTGAGE;
import static com.rankedfinance.accounts.DebtType.OTHER;
import static com.rankedfinance.accounts.DebtType.STUDENT;
import static com.rankedfinance.ranks.RankFactsBuilder.aBronzePerson;
import static com.rankedfinance.ranks.RankFactsBuilder.aDiamondPerson;
import static com.rankedfinance.ranks.RankFactsBuilder.aGoldPerson;
import static com.rankedfinance.ranks.RankFactsBuilder.aGrandmasterPerson;
import static com.rankedfinance.ranks.RankFactsBuilder.aLegendPerson;
import static com.rankedfinance.ranks.RankFactsBuilder.aMasterPerson;
import static com.rankedfinance.ranks.RankFactsBuilder.aPersonWithNothing;
import static com.rankedfinance.ranks.RankFactsBuilder.aPlatinumPerson;
import static com.rankedfinance.ranks.RankFactsBuilder.aSilverPerson;
import static com.rankedfinance.ranks.RankFactsBuilder.anIronPerson;
import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.ranks.RankResult.None;
import com.rankedfinance.ranks.RankResult.Parts;
import com.rankedfinance.ranks.RankResult.Remaining;
import com.rankedfinance.ranks.RankResult.Status;
import com.rankedfinance.ranks.RankResult.Target;
import java.math.BigDecimal;
import java.util.Optional;
import java.util.stream.Stream;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.Arguments;
import org.junit.jupiter.params.provider.MethodSource;

class RankEvaluatorTest {

    private static final RankRules RULES = TestRankRules.shipped();

    private static RankResult evaluate(RankFactsBuilder person) {
        return RankEvaluator.evaluate(person.build(), RULES);
    }

    private static Status status(RankFactsBuilder person, Rank rank) {
        return evaluate(person).statuses().get(rank);
    }

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }

    private static Target target(String current, String target) {
        return new Target(d(current), d(target));
    }

    private static Remaining remaining(int count, String amount) {
        return new Remaining(count, d(amount));
    }

    private static Arguments row(String name, RankFactsBuilder person, Rank expected) {
        return Arguments.of(name, person, Optional.ofNullable(expected));
    }

    // ---- The ladder -------------------------------------------------------------------------

    @Test
    void noAccountsQualifiesForNothing() {
        RankResult result = evaluate(aPersonWithNothing());

        assertThat(result.qualifying()).isEmpty();
        assertThat(result.statuses()).containsOnlyKeys(Rank.values());
        assertThat(result.statuses().get(Rank.IRON)).isEqualTo(new Status(false, new None(), null));
    }

    @Test
    void oneAccountIsIron() {
        RankResult result = evaluate(aPersonWithNothing().countedAccount(true));

        assertThat(result.qualifying()).contains(Rank.IRON);
        assertThat(result.statuses().get(Rank.IRON)).isEqualTo(new Status(true, new None(), null));
    }

    private static Stream<Arguments> eachPersonQualifiesForTheirRank() {
        return Stream.of(
                row("nothing", aPersonWithNothing(), null),
                row("iron", anIronPerson(), Rank.IRON),
                row("bronze", aBronzePerson(), Rank.BRONZE),
                row("silver", aSilverPerson(), Rank.SILVER),
                row("gold", aGoldPerson(), Rank.GOLD),
                row("platinum", aPlatinumPerson(), Rank.PLATINUM),
                row("diamond", aDiamondPerson(), Rank.DIAMOND),
                row("master", aMasterPerson(), Rank.MASTER),
                row("grandmaster", aGrandmasterPerson(), Rank.GRANDMASTER),
                row("legend", aLegendPerson(), Rank.LEGEND));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource
    void eachPersonQualifiesForTheirRank(
            String name, RankFactsBuilder person, Optional<Rank> expected) {
        assertThat(evaluate(person).qualifying()).isEqualTo(expected);
    }

    // ---- Exactly on the line (Review Focus 1) -----------------------------------------------

    private static Stream<Arguments> theLineItselfCounts() {
        return Stream.of(
                // Bronze: 1,000.00 in the emergency fund. The card keeps Silver out of reach.
                row(
                        "emergencyFundOneCentShort",
                        aBronzePerson().emergencyFund("999.99"),
                        Rank.IRON),
                row(
                        "emergencyFundOnTheLine",
                        aBronzePerson().emergencyFund("1000.00"),
                        Rank.BRONZE),
                row(
                        "emergencyFundOneCentOver",
                        aBronzePerson().emergencyFund("1000.01"),
                        Rank.BRONZE),
                // Silver: 8.000% is not high-interest.
                row(
                        "aprJustUnderEight",
                        aSilverPerson().debt(OTHER, "500.00", "7.999"),
                        Rank.SILVER),
                row("aprExactlyEight", aSilverPerson().debt(OTHER, "500.00", "8.000"), Rank.SILVER),
                row(
                        "aprJustOverEight",
                        aSilverPerson().debt(OTHER, "500.00", "8.001"),
                        Rank.BRONZE),
                // Gold: 3 x 3,000.00.
                row("threeMonthsOneCentShort", aGoldPerson().emergencyFund("8999.99"), Rank.SILVER),
                row("threeMonthsOnTheLine", aGoldPerson().emergencyFund("9000.00"), Rank.GOLD),
                row("threeMonthsOneCentOver", aGoldPerson().emergencyFund("9000.01"), Rank.GOLD),
                // Platinum: a covered loan must be under 5.000%.
                row(
                        "loanJustUnderFiveCovered",
                        aPlatinumPerson().brokerage("5000.00").debt(AUTO, "5000.00", "4.999"),
                        Rank.PLATINUM),
                row(
                        "loanExactlyFive",
                        aPlatinumPerson().brokerage("5000.00").debt(AUTO, "5000.00", "5.000"),
                        Rank.GOLD),
                row(
                        "loanJustOverFive",
                        aPlatinumPerson().brokerage("5000.00").debt(AUTO, "5000.00", "5.001"),
                        Rank.GOLD),
                // Platinum: 15% of 20,000.00 invested.
                row("investedOneCentShort", aPlatinumPerson().invested("2999.99"), Rank.GOLD),
                row("investedOnTheLine", aPlatinumPerson().invested("3000.00"), Rank.PLATINUM),
                row("investedOneCentOver", aPlatinumPerson().invested("3000.01"), Rank.PLATINUM),
                // Diamond: 100,000.00 net worth.
                row("netWorthOneCentShort", aPlatinumPerson().netWorth("99999.99"), Rank.PLATINUM),
                row("netWorthOnTheLine", aPlatinumPerson().netWorth("100000.00"), Rank.DIAMOND),
                row("netWorthOneCentOver", aPlatinumPerson().netWorth("100000.01"), Rank.DIAMOND),
                // Legend: 25 x 12 x 3,000.00 = 900,000.00 invested.
                row(
                        "independenceOneCentShort",
                        aLegendPerson().investedAssets("899999.99"),
                        Rank.GRANDMASTER),
                row(
                        "independenceOnTheLine",
                        aLegendPerson().investedAssets("900000.00"),
                        Rank.LEGEND),
                row(
                        "independenceOneCentOver",
                        aLegendPerson().investedAssets("900000.01"),
                        Rank.LEGEND));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource
    void theLineItselfCounts(String name, RankFactsBuilder person, Optional<Rank> expected) {
        assertThat(evaluate(person).qualifying()).isEqualTo(expected);
    }

    // ---- Stacking ---------------------------------------------------------------------------

    /** Review Focus 2: 150,000 in a 401(k), no emergency fund, and a 24% card balance. */
    @Test
    void wealthWithoutTheLowerRanksIsIron() {
        RankFactsBuilder person =
                anIronPerson()
                        .investedAssets("150000.00")
                        .netWorth("145000.00")
                        .debt(CARD, "5000.00", "24.000");

        RankResult result = evaluate(person);

        assertThat(result.qualifying()).contains(Rank.IRON);
        assertThat(result.statuses().get(Rank.BRONZE).met()).isFalse();
        assertThat(result.statuses().get(Rank.SILVER).met()).isFalse();
        assertThat(result.statuses().get(Rank.DIAMOND).met()).isTrue();
    }

    @Test
    void legendWaitsForGrandmaster() {
        // Independence number: 25 x 12 x 1,000.00 = 300,000.00.
        RankFactsBuilder person =
                aPlatinumPerson()
                        .spendingWithoutDebtPayments("1000.00")
                        .investedAssets("350000.00")
                        .netWorth("400000.00");

        RankResult result = evaluate(person);

        assertThat(result.qualifying()).contains(Rank.MASTER);
        assertThat(result.statuses().get(Rank.GRANDMASTER).met()).isFalse();
        assertThat(result.statuses().get(Rank.LEGEND))
                .isEqualTo(new Status(true, target("350000.00", "300000.00"), null));
    }

    @Test
    void progressIsReportedAboveTheQualifyingRank() {
        RankFactsBuilder person = anIronPerson().netWorth("120000.00").brokerage("120000.00");

        RankResult result = evaluate(person);

        assertThat(result.qualifying()).contains(Rank.IRON);
        assertThat(result.statuses().get(Rank.BRONZE))
                .isEqualTo(new Status(false, target("0.00", "1000.00"), "choose_emergency_fund"));
        assertThat(result.statuses().get(Rank.SILVER))
                .isEqualTo(new Status(true, remaining(0, "0.00"), null));
        assertThat(result.statuses().get(Rank.DIAMOND))
                .isEqualTo(new Status(true, target("120000.00", "100000.00"), null));
        assertThat(result.statuses().get(Rank.MASTER))
                .isEqualTo(new Status(false, target("120000.00", "250000.00"), null));
        assertThat(result.statuses().get(Rank.GRANDMASTER))
                .isEqualTo(new Status(false, target("120000.00", "500000.00"), null));
    }

    // ---- Bronze -----------------------------------------------------------------------------

    @Test
    void brokerageNeverCountsAsEmergencyFund() {
        RankFactsBuilder person = anIronPerson().brokerage("50000.00").netWorth("50000.00");

        RankResult result = evaluate(person);

        assertThat(result.qualifying()).contains(Rank.IRON);
        assertThat(result.statuses().get(Rank.BRONZE))
                .isEqualTo(new Status(false, target("0.00", "1000.00"), "choose_emergency_fund"));
    }

    @Test
    void aMarkedEmergencyFundHasNoBronzeReason() {
        assertThat(status(anIronPerson().emergencyFund("250.00"), Rank.BRONZE))
                .isEqualTo(new Status(false, target("250.00", "1000.00"), null));
    }

    // ---- Silver -----------------------------------------------------------------------------

    @Test
    void highInterestDebtsAreCountedAndTotalled() {
        RankFactsBuilder person =
                aSilverPerson()
                        .debt(CARD, "1200.50", "24.000")
                        .debt(OTHER, "300.25", "9.500")
                        .debt(AUTO, "9000.00", "6.000");

        assertThat(status(person, Rank.SILVER))
                .isEqualTo(new Status(false, remaining(2, "1500.75"), null));
        assertThat(evaluate(person).qualifying()).contains(Rank.BRONZE);
    }

    /** Review Focus 3: {@code CardDebt} said this card is a bill, not debt. */
    @Test
    void aPurchaseOnAPaidInFullCardKeepsSilver() {
        RankFactsBuilder person = aSilverPerson().paidInFullCard("900.00", "24.000");

        assertThat(evaluate(person).qualifying()).contains(Rank.SILVER);
        assertThat(status(person, Rank.SILVER))
                .isEqualTo(new Status(true, remaining(0, "0.00"), null));
    }

    @Test
    void aDebtWithNoAprBlocksSilver() {
        RankFactsBuilder person = aSilverPerson().debtWithNoApr(STUDENT, "4000.00");

        assertThat(evaluate(person).qualifying()).contains(Rank.BRONZE);
        assertThat(status(person, Rank.SILVER))
                .isEqualTo(new Status(false, remaining(1, "4000.00"), "enter_apr"));
    }

    // A known rate over the limit marks the day for Silver, so the buffer takes Silver away on
    // the fast count (at once) rather than after the ordinary drop days.
    private static Stream<Arguments> aKnownHighRateDebtMarksTheDayForSilver() {
        return Stream.of(
                Arguments.of("aCard", aGoldPerson().debt(CARD, "500.00", "24.000")),
                Arguments.of(
                        "oneThousandthOverTheLimit", aGoldPerson().debt(AUTO, "9.00", "8.001")),
                Arguments.of(
                        "besideADebtWithNoApr",
                        aGoldPerson()
                                .debtWithNoApr(STUDENT, "4000.00")
                                .debt(CARD, "500.00", "24.000")),
                Arguments.of(
                        "evenWhenBronzeIsNotMetEither",
                        aGoldPerson().emergencyFund("10.00").debt(CARD, "500.00", "24.000")),
                Arguments.of(
                        "evenWithNothingElse",
                        aPersonWithNothing().debt(CARD, "500.00", "24.000")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource
    void aKnownHighRateDebtMarksTheDayForSilver(String name, RankFactsBuilder person) {
        assertThat(evaluate(person).fastDropRank()).contains(Rank.SILVER);
    }

    // Every other way of being below a rank is an ordinary day below.
    private static Stream<Arguments> noMarkWithoutAKnownHighRate() {
        return Stream.of(
                Arguments.of("silverIsMet", aSilverPerson()),
                Arguments.of("aRateUnderTheLimit", aSilverPerson().debt(AUTO, "900.00", "4.000")),
                Arguments.of("aRateOnTheLimit", aSilverPerson().debt(AUTO, "900.00", "8.000")),
                Arguments.of("aDebtWithNoApr", aSilverPerson().debtWithNoApr(STUDENT, "4000.00")),
                Arguments.of("theEmergencyFundIsShort", aGoldPerson().emergencyFund("999.99")),
                Arguments.of("noAccounts", aPersonWithNothing()),
                Arguments.of(
                        "aHighRateWithNoBalance", aSilverPerson().debt(CARD, "0.00", "24.000")),
                Arguments.of(
                        "aPaidInFullCard", aSilverPerson().paidInFullCard("900.00", "24.000")));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource
    void noMarkWithoutAKnownHighRate(String name, RankFactsBuilder person) {
        assertThat(evaluate(person).fastDropRank()).isEmpty();
    }

    @Test
    void theAprReasonIsReportedEvenBelowBronze() {
        RankFactsBuilder person = anIronPerson().debtWithNoApr(CARD, "100.00");

        assertThat(status(person, Rank.SILVER).lockedReason()).isEqualTo("enter_apr");
    }

    /** Silver has no mortgage exemption. */
    @Test
    void aMortgageOverEightPercentBlocksSilver() {
        RankFactsBuilder person = aSilverPerson().debt(MORTGAGE, "300000.00", "8.001");

        assertThat(evaluate(person).qualifying()).contains(Rank.BRONZE);
    }

    private static Stream<Arguments> aDebtThatIsNotOwedIsIgnored() {
        return Stream.of(
                Arguments.of("zeroBalanceHighApr", aLegendPerson().debt(CARD, "0.00", "24.000")),
                Arguments.of("zeroBalanceNoApr", aLegendPerson().debtWithNoApr(AUTO, "0.00")),
                Arguments.of("creditBalanceNoApr", aLegendPerson().debtWithNoApr(CARD, "-25.00")),
                Arguments.of("paidInFullCard", aLegendPerson().paidInFullCard("900.00", "24.000")),
                Arguments.of(
                        "paidInFullCardNoApr", aLegendPerson().debt(CARD, "900.00", null, false)));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource
    void aDebtThatIsNotOwedIsIgnored(String name, RankFactsBuilder person) {
        RankResult result = evaluate(person);

        assertThat(result.qualifying()).contains(Rank.LEGEND);
        assertThat(result.statuses().get(Rank.SILVER))
                .isEqualTo(new Status(true, remaining(0, "0.00"), null));
        assertThat(result.statuses().get(Rank.PLATINUM))
                .isEqualTo(
                        new Status(
                                true,
                                new Parts(remaining(0, "0.00"), target("3000.00", "3000.00")),
                                null));
    }

    // ---- Gold -------------------------------------------------------------------------------

    @Test
    void goldNeedsSpendingHistory() {
        RankFactsBuilder person = aSilverPerson().emergencyFund("50000.00");

        assertThat(evaluate(person).qualifying()).contains(Rank.SILVER);
        assertThat(status(person, Rank.GOLD))
                .isEqualTo(new Status(false, new None(), "needs_spending_history"));
    }

    @Test
    void goldIsThreeTimesTheMedian() {
        RankFactsBuilder onTheLine = aSilverPerson().spending("3333.33").emergencyFund("9999.99");
        RankFactsBuilder oneCentShort =
                aSilverPerson().spending("3333.33").emergencyFund("9999.98");

        assertThat(status(onTheLine, Rank.GOLD))
                .isEqualTo(new Status(true, target("9999.99", "9999.99"), null));
        assertThat(evaluate(onTheLine).qualifying()).contains(Rank.GOLD);
        assertThat(status(oneCentShort, Rank.GOLD))
                .isEqualTo(new Status(false, target("9999.98", "9999.99"), null));
        assertThat(evaluate(oneCentShort).qualifying()).contains(Rank.SILVER);
    }

    /** Refunds can outweigh a month's spending; a target is never below zero. */
    @Test
    void spendingBelowZeroIsATargetOfZero() {
        RankFactsBuilder person =
                aSilverPerson().spending("-100.00").spendingWithoutDebtPayments("-100.00");

        assertThat(status(person, Rank.GOLD))
                .isEqualTo(new Status(true, target("1000.00", "0.00"), null));
        assertThat(status(person, Rank.LEGEND))
                .isEqualTo(new Status(true, target("0.00", "0.00"), null));
    }

    // ---- Platinum: debt ---------------------------------------------------------------------

    @Test
    void platinumCoverUsesEmergencyFundBeyondGoldPlusBrokerage() {
        // Beyond Gold: 13,000 - 3 x 3,000 = 4,000. With the brokerage: 12,000.
        RankFactsBuilder covered =
                aPlatinumPerson()
                        .emergencyFund("13000.00")
                        .brokerage("8000.00")
                        .debt(AUTO, "12000.00", "3.900");
        RankFactsBuilder oneCentShort =
                aPlatinumPerson()
                        .emergencyFund("13000.00")
                        .brokerage("7999.99")
                        .debt(AUTO, "12000.00", "3.900");

        assertThat(evaluate(covered).qualifying()).contains(Rank.PLATINUM);
        assertThat(status(covered, Rank.PLATINUM))
                .isEqualTo(
                        new Status(
                                true,
                                new Parts(remaining(0, "0.00"), target("3000.00", "3000.00")),
                                null));
        assertThat(evaluate(oneCentShort).qualifying()).contains(Rank.GOLD);
        assertThat(status(oneCentShort, Rank.PLATINUM))
                .isEqualTo(
                        new Status(
                                false,
                                new Parts(remaining(1, "12000.00"), target("3000.00", "3000.00")),
                                null));
    }

    @Test
    void theCoverMustReachEveryLowRateLoanTogether() {
        RankFactsBuilder twoLoans =
                aPlatinumPerson()
                        .brokerage("9999.99")
                        .debt(AUTO, "6000.00", "3.900")
                        .debt(STUDENT, "4000.00", "4.500");

        assertThat(status(twoLoans, Rank.PLATINUM).progress())
                .isEqualTo(new Parts(remaining(2, "10000.00"), target("3000.00", "3000.00")));
        assertThat(status(twoLoans.brokerage("10000.00"), Rank.PLATINUM).met()).isTrue();
    }

    /** An emergency fund short of Gold adds nothing to the cover, and takes nothing away. */
    @Test
    void anEmergencyFundBelowGoldNeverShrinksTheCover() {
        RankFactsBuilder person =
                aPlatinumPerson()
                        .emergencyFund("1000.00")
                        .brokerage("12000.00")
                        .debt(AUTO, "12000.00", "3.900");

        assertThat(((Parts) status(person, Rank.PLATINUM).progress()).debt())
                .isEqualTo(remaining(0, "0.00"));
    }

    @Test
    void withoutSpendingHistoryTheCoverIsTheBrokerageOnly() {
        RankFactsBuilder person =
                aPlatinumPerson()
                        .noSpendingHistory()
                        .emergencyFund("50000.00")
                        .debt(AUTO, "5000.00", "3.900");

        assertThat(((Parts) status(person.brokerage("4999.99"), Rank.PLATINUM).progress()).debt())
                .isEqualTo(remaining(1, "5000.00"));
        assertThat(((Parts) status(person.brokerage("5000.00"), Rank.PLATINUM).progress()).debt())
                .isEqualTo(remaining(0, "0.00"));
    }

    @Test
    void aMortgageNeverBlocksPlatinum() {
        RankFactsBuilder person = aPlatinumPerson().debt(MORTGAGE, "300000.00", "6.500");

        assertThat(evaluate(person).qualifying()).contains(Rank.PLATINUM);
        assertThat(((Parts) status(person, Rank.PLATINUM).progress()).debt())
                .isEqualTo(remaining(0, "0.00"));
    }

    @Test
    void aMortgageWithNoAprDoesNotBlockPlatinumsOwnRule() {
        RankFactsBuilder person = aPlatinumPerson().debtWithNoApr(MORTGAGE, "300000.00");

        assertThat(status(person, Rank.PLATINUM).met()).isTrue();
        // Silver still needs the rate, and ranks stack.
        assertThat(evaluate(person).qualifying()).contains(Rank.BRONZE);
    }

    @Test
    void fivePercentToEightBlocksPlatinumButNotSilver() {
        // Plenty of cover: the rate alone is what blocks.
        RankFactsBuilder person =
                aPlatinumPerson().brokerage("50000.00").debt(STUDENT, "2000.00", "6.000");

        RankResult result = evaluate(person);

        assertThat(result.qualifying()).contains(Rank.GOLD);
        assertThat(result.statuses().get(Rank.SILVER).met()).isTrue();
        assertThat(result.statuses().get(Rank.PLATINUM))
                .isEqualTo(
                        new Status(
                                false,
                                new Parts(remaining(1, "2000.00"), target("3000.00", "3000.00")),
                                null));
    }

    /** A covered low-rate loan is not in the way; the loan at 6% beside it is. */
    @Test
    void onlyTheDebtsInTheWayAreCounted() {
        RankFactsBuilder person =
                aPlatinumPerson()
                        .brokerage("50000.00")
                        .debt(AUTO, "12000.00", "3.900")
                        .debt(STUDENT, "2000.00", "6.000");

        assertThat(((Parts) status(person, Rank.PLATINUM).progress()).debt())
                .isEqualTo(remaining(1, "2000.00"));
    }

    @Test
    void aDebtWithNoAprBlocksPlatinum() {
        RankFactsBuilder person =
                aPlatinumPerson().brokerage("50000.00").debtWithNoApr(AUTO, "2000.00");

        assertThat(status(person, Rank.PLATINUM))
                .isEqualTo(
                        new Status(
                                false,
                                new Parts(remaining(1, "2000.00"), target("3000.00", "3000.00")),
                                null));
    }

    // ---- Platinum: investing ----------------------------------------------------------------

    @Test
    void platinumNeedsIncome() {
        RankFactsBuilder person = aGoldPerson().income("0.00").invested("3000.00");

        assertThat(evaluate(person).qualifying()).contains(Rank.GOLD);
        assertThat(status(person, Rank.PLATINUM))
                .isEqualTo(
                        new Status(
                                false,
                                new Parts(remaining(0, "0.00"), target("3000.00", "0.00")),
                                "needs_income"));
    }

    /** Refunds of income can outweigh it. The target shown never goes below zero. */
    @ParameterizedTest(name = "{0}")
    @MethodSource("incomeBelowZero")
    void negativeIncomeIsNoIncome(String name, String income, String invested) {
        RankFactsBuilder person = aGoldPerson().income(income).invested(invested);

        assertThat(evaluate(person).qualifying()).contains(Rank.GOLD);
        assertThat(status(person, Rank.PLATINUM))
                .isEqualTo(
                        new Status(
                                false,
                                new Parts(remaining(0, "0.00"), target(invested, "0.00")),
                                "needs_income"));
    }

    private static Stream<Arguments> incomeBelowZero() {
        return Stream.of(
                Arguments.of("oneCentBelowZero", "-0.01", "3000.00"),
                Arguments.of("wellBelowZero", "-1000.00", "3000.00"),
                Arguments.of("nothingInvested", "-1000.00", "0.00"));
    }

    @Test
    void fifteenPercentExactlyCounts() {
        RankFactsBuilder met = aGoldPerson().income("20000.00").invested("3000.00");
        RankFactsBuilder oneCentShort = aGoldPerson().income("20000.00").invested("2999.99");

        assertThat(evaluate(met).qualifying()).contains(Rank.PLATINUM);
        assertThat(evaluate(oneCentShort).qualifying()).contains(Rank.GOLD);
        assertThat(status(oneCentShort, Rank.PLATINUM))
                .isEqualTo(
                        new Status(
                                false,
                                new Parts(remaining(0, "0.00"), target("2999.99", "3000.00")),
                                null));
    }

    /**
     * 15% of 12,345.67 is 1,851.8505. The product is compared unrounded, so 1,851.85 is short and
     * 1,851.86 is enough; the target shown is the first whole cent that passes.
     */
    @Test
    void fifteenPercentIsComparedUnrounded() {
        RankFactsBuilder short_ = aGoldPerson().income("12345.67").invested("1851.85");
        RankFactsBuilder enough = aGoldPerson().income("12345.67").invested("1851.86");

        assertThat(status(short_, Rank.PLATINUM).met()).isFalse();
        assertThat(((Parts) status(short_, Rank.PLATINUM).progress()).invested())
                .isEqualTo(target("1851.85", "1851.86"));
        assertThat(status(enough, Rank.PLATINUM).met()).isTrue();
    }

    // ---- Diamond, Master, Grandmaster -------------------------------------------------------

    private static Stream<Arguments> netWorthTiers() {
        return Stream.of(
                row("belowDiamond", aPlatinumPerson().netWorth("99999.99"), Rank.PLATINUM),
                row("diamond", aPlatinumPerson().netWorth("100000.00"), Rank.DIAMOND),
                row("justOverDiamond", aPlatinumPerson().netWorth("100000.01"), Rank.DIAMOND),
                row("belowMaster", aPlatinumPerson().netWorth("249999.99"), Rank.DIAMOND),
                row("master", aPlatinumPerson().netWorth("250000.00"), Rank.MASTER),
                row("justOverMaster", aPlatinumPerson().netWorth("250000.01"), Rank.MASTER),
                row("belowGrandmaster", aPlatinumPerson().netWorth("499999.99"), Rank.MASTER),
                row("grandmaster", aPlatinumPerson().netWorth("500000.00"), Rank.GRANDMASTER),
                row(
                        "justOverGrandmaster",
                        aPlatinumPerson().netWorth("500000.01"),
                        Rank.GRANDMASTER),
                row("negativeNetWorth", aPlatinumPerson().netWorth("-5000.00"), Rank.PLATINUM));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource
    void netWorthTiers(String name, RankFactsBuilder person, Optional<Rank> expected) {
        assertThat(evaluate(person).qualifying()).isEqualTo(expected);
    }

    // ---- Legend -----------------------------------------------------------------------------

    @Test
    void legendUsesSpendingWithoutDebtPayments() {
        // 5,000.00 a month with debt payments, 4,000.00 without: 25 x 12 x 4,000 = 1,200,000.
        RankFactsBuilder person =
                aGrandmasterPerson()
                        .spending("5000.00")
                        .emergencyFund("15000.00")
                        .spendingWithoutDebtPayments("4000.00")
                        .netWorth("2000000.00");

        assertThat(status(person.investedAssets("1200000.00"), Rank.LEGEND))
                .isEqualTo(new Status(true, target("1200000.00", "1200000.00"), null));
        assertThat(evaluate(person).qualifying()).contains(Rank.LEGEND);
        assertThat(status(person.investedAssets("1199999.99"), Rank.LEGEND))
                .isEqualTo(new Status(false, target("1199999.99", "1200000.00"), null));
        assertThat(evaluate(person).qualifying()).contains(Rank.GRANDMASTER);
    }

    @Test
    void legendIsNotMetWhileThatSpendingIsUnknown() {
        RankFactsBuilder person = aLegendPerson().noSpendingWithoutDebtPayments();

        assertThat(evaluate(person).qualifying()).contains(Rank.GRANDMASTER);
        assertThat(status(person, Rank.LEGEND))
                .isEqualTo(new Status(false, new None(), "needs_spending_history"));
    }

    @Test
    void aLegendTargetOfZeroNeedsACountedAccount() {
        RankFactsBuilder withAnAccount =
                anIronPerson().spendingWithoutDebtPayments("0.00").investedAssets("10.00");
        RankFactsBuilder withNothing = aPersonWithNothing().spendingWithoutDebtPayments("0.00");

        assertThat(status(withAnAccount, Rank.LEGEND))
                .isEqualTo(new Status(true, target("10.00", "0.00"), null));
        assertThat(status(withNothing, Rank.LEGEND))
                .isEqualTo(new Status(false, target("0.00", "0.00"), null));
    }
}
