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

import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.ranks.RankResult.None;
import com.rankedfinance.ranks.RankResult.Parts;
import com.rankedfinance.ranks.RankResult.Remaining;
import com.rankedfinance.ranks.RankResult.Status;
import com.rankedfinance.ranks.RankResult.Target;
import java.math.BigDecimal;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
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
        assertThat(result.statuses().get(Rank.IRON))
                .isEqualTo(new Status(Outcome.FAILED, new None(), null));
    }

    @Test
    void oneAccountIsIron() {
        RankResult result = evaluate(aPersonWithNothing().countedAccount(true));

        assertThat(result.qualifying()).contains(Rank.IRON);
        assertThat(result.statuses().get(Rank.IRON))
                .isEqualTo(new Status(Outcome.MET, new None(), null));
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
                        aPlatinumPerson().emergencyFund("14000.00").debt(AUTO, "5000.00", "4.999"),
                        Rank.PLATINUM),
                row(
                        "loanExactlyFive",
                        aPlatinumPerson().emergencyFund("14000.00").debt(AUTO, "5000.00", "5.000"),
                        Rank.GOLD),
                row(
                        "loanJustOverFive",
                        aPlatinumPerson().emergencyFund("14000.00").debt(AUTO, "5000.00", "5.001"),
                        Rank.GOLD),
                // Platinum: 15% of 20,000.00 invested.
                row("investedOneCentShort", aPlatinumPerson().invested("2999.99"), Rank.GOLD),
                row("investedOnTheLine", aPlatinumPerson().invested("3000.00"), Rank.PLATINUM),
                row("investedOneCentOver", aPlatinumPerson().invested("3000.01"), Rank.PLATINUM),
                // Diamond: 1 x 12 x 3,000.00 = 36,000.00 invested.
                row(
                        "yearOfSpendingOneCentShort",
                        aDiamondPerson().investedAssets("35999.99"),
                        Rank.PLATINUM),
                row(
                        "yearOfSpendingOnTheLine",
                        aDiamondPerson().investedAssets("36000.00"),
                        Rank.DIAMOND),
                row(
                        "yearOfSpendingOneCentOver",
                        aDiamondPerson().investedAssets("36000.01"),
                        Rank.DIAMOND),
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
                        .spendingWithoutDebtPayments("3000.00")
                        .investedAssets("150000.00")
                        .debt(CARD, "5000.00", "24.000");

        RankResult result = evaluate(person);

        assertThat(result.qualifying()).contains(Rank.IRON);
        assertThat(result.statuses().get(Rank.BRONZE).met()).isFalse();
        assertThat(result.statuses().get(Rank.SILVER).met()).isFalse();
        assertThat(result.statuses().get(Rank.DIAMOND).met()).isTrue();
    }

    // Grandmaster and Legend now read the same measure, so Legend met means Grandmaster met; the
    // rank in the way is Platinum (no income, nothing invested).
    @Test
    void legendWaitsForTheRanksBelow() {
        // Independence number: 25 x 12 x 1,000.00 = 300,000.00.
        RankFactsBuilder person =
                aGoldPerson().spendingWithoutDebtPayments("1000.00").investedAssets("350000.00");

        RankResult result = evaluate(person);

        assertThat(result.qualifying()).contains(Rank.GOLD);
        assertThat(result.statuses().get(Rank.PLATINUM).met()).isFalse();
        assertThat(result.statuses().get(Rank.GRANDMASTER).met()).isTrue();
        assertThat(result.statuses().get(Rank.LEGEND))
                .isEqualTo(new Status(Outcome.MET, target("350000.00", "300000.00"), null));
    }

    @Test
    void progressIsReportedAboveTheQualifyingRank() {
        RankFactsBuilder person =
                anIronPerson().spendingWithoutDebtPayments("3000.00").investedAssets("120000.00");

        RankResult result = evaluate(person);

        assertThat(result.qualifying()).contains(Rank.IRON);
        assertThat(result.statuses().get(Rank.BRONZE))
                .isEqualTo(
                        new Status(
                                Outcome.FAILED,
                                target("0.00", "1000.00"),
                                "choose_emergency_fund"));
        assertThat(result.statuses().get(Rank.SILVER))
                .isEqualTo(new Status(Outcome.MET, remaining(0, "0.00"), null));
        assertThat(result.statuses().get(Rank.DIAMOND))
                .isEqualTo(new Status(Outcome.MET, target("120000.00", "36000.00"), null));
        assertThat(result.statuses().get(Rank.MASTER))
                .isEqualTo(new Status(Outcome.FAILED, target("120000.00", "180000.00"), null));
        assertThat(result.statuses().get(Rank.GRANDMASTER))
                .isEqualTo(new Status(Outcome.FAILED, target("120000.00", "540000.00"), null));
    }

    // ---- Bronze -----------------------------------------------------------------------------

    @Test
    void investmentsNeverCountAsEmergencyFund() {
        RankFactsBuilder person = anIronPerson().investedAssets("50000.00");

        RankResult result = evaluate(person);

        assertThat(result.qualifying()).contains(Rank.IRON);
        assertThat(result.statuses().get(Rank.BRONZE))
                .isEqualTo(
                        new Status(
                                Outcome.FAILED,
                                target("0.00", "1000.00"),
                                "choose_emergency_fund"));
    }

    @Test
    void aMarkedEmergencyFundHasNoBronzeReason() {
        assertThat(status(anIronPerson().emergencyFund("250.00"), Rank.BRONZE))
                .isEqualTo(new Status(Outcome.FAILED, target("250.00", "1000.00"), null));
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
                .isEqualTo(new Status(Outcome.FAILED, remaining(2, "1500.75"), null));
        assertThat(evaluate(person).qualifying()).contains(Rank.BRONZE);
    }

    /** Review Focus 3: {@code CardDebt} said this card is a bill, not debt. */
    @Test
    void aPurchaseOnAPaidInFullCardKeepsSilver() {
        RankFactsBuilder person = aSilverPerson().paidInFullCard("900.00", "24.000");

        assertThat(evaluate(person).qualifying()).contains(Rank.SILVER);
        assertThat(status(person, Rank.SILVER))
                .isEqualTo(new Status(Outcome.MET, remaining(0, "0.00"), null));
    }

    @Test
    void aDebtWithNoAprBlocksSilver() {
        RankFactsBuilder person = aSilverPerson().debtWithNoApr(STUDENT, "4000.00");

        assertThat(evaluate(person).qualifying()).contains(Rank.BRONZE);
        assertThat(status(person, Rank.SILVER))
                .isEqualTo(new Status(Outcome.UNVERIFIED, remaining(1, "4000.00"), "enter_apr"));
    }

    // A known rate over the limit fails Silver outright, never just unverified, even beside a debt
    // with no APR and whatever else the day misses.
    private static Stream<Arguments> aKnownHighRateDebtFailsSilver() {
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
    void aKnownHighRateDebtFailsSilver(String name, RankFactsBuilder person) {
        assertThat(status(person, Rank.SILVER).outcome()).isEqualTo(Outcome.FAILED);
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
                .isEqualTo(new Status(Outcome.MET, remaining(0, "0.00"), null));
        assertThat(result.statuses().get(Rank.PLATINUM))
                .isEqualTo(
                        new Status(
                                Outcome.MET,
                                new Parts(remaining(0, "0.00"), target("3000.00", "3000.00")),
                                null));
    }

    // ---- Gold -------------------------------------------------------------------------------

    @Test
    void goldNeedsSpendingHistory() {
        RankFactsBuilder person = aSilverPerson().emergencyFund("50000.00");

        assertThat(evaluate(person).qualifying()).contains(Rank.SILVER);
        assertThat(status(person, Rank.GOLD))
                .isEqualTo(new Status(Outcome.UNVERIFIED, new None(), "needs_spending_history"));
    }

    @Test
    void goldIsThreeTimesTheAverage() {
        RankFactsBuilder onTheLine = aSilverPerson().spending("3333.33").emergencyFund("9999.99");
        RankFactsBuilder oneCentShort =
                aSilverPerson().spending("3333.33").emergencyFund("9999.98");

        assertThat(status(onTheLine, Rank.GOLD))
                .isEqualTo(new Status(Outcome.MET, target("9999.99", "9999.99"), null));
        assertThat(evaluate(onTheLine).qualifying()).contains(Rank.GOLD);
        assertThat(status(oneCentShort, Rank.GOLD))
                .isEqualTo(new Status(Outcome.FAILED, target("9999.98", "9999.99"), null));
        assertThat(evaluate(oneCentShort).qualifying()).contains(Rank.SILVER);
    }

    /** Refunds can outweigh a month's spending; a target is never below zero. */
    @Test
    void spendingBelowZeroIsATargetOfZero() {
        RankFactsBuilder person =
                aSilverPerson().spending("-100.00").spendingWithoutDebtPayments("-100.00");

        assertThat(status(person, Rank.GOLD))
                .isEqualTo(new Status(Outcome.MET, target("1000.00", "0.00"), null));
        assertThat(status(person, Rank.LEGEND))
                .isEqualTo(new Status(Outcome.MET, target("0.00", "0.00"), null));
    }

    // ---- Platinum: debt ---------------------------------------------------------------------

    @Test
    void platinumCoverIsTheEmergencyFundBeyondGold() {
        // Beyond Gold: 21,000 - 3 x 3,000 = 12,000.
        RankFactsBuilder covered =
                aPlatinumPerson().emergencyFund("21000.00").debt(AUTO, "12000.00", "3.900");
        RankFactsBuilder oneCentShort =
                aPlatinumPerson().emergencyFund("20999.99").debt(AUTO, "12000.00", "3.900");

        assertThat(evaluate(covered).qualifying()).contains(Rank.PLATINUM);
        assertThat(status(covered, Rank.PLATINUM))
                .isEqualTo(
                        new Status(
                                Outcome.MET,
                                new Parts(remaining(0, "0.00"), target("3000.00", "3000.00")),
                                null));
        assertThat(evaluate(oneCentShort).qualifying()).contains(Rank.GOLD);
        assertThat(status(oneCentShort, Rank.PLATINUM))
                .isEqualTo(
                        new Status(
                                Outcome.FAILED,
                                new Parts(remaining(1, "12000.00"), target("3000.00", "3000.00")),
                                null));
    }

    @Test
    void brokerageNoLongerCovers() {
        // Gold's target is 3 x 2,000 = 6,000, so 8,000 leaves 2,000 beyond it. A brokerage
        // isn't part of the facts at all, so nothing makes up the rest of the 5,000 loan.
        RankFactsBuilder person =
                aPlatinumPerson()
                        .spending("2000.00")
                        .emergencyFund("8000.00")
                        .debt(AUTO, "5000.00", "3.000");

        assertThat(status(person, Rank.PLATINUM).met()).isFalse();
        assertThat(((Parts) status(person, Rank.PLATINUM).progress()).debt())
                .isEqualTo(remaining(1, "5000.00"));
    }

    @Test
    void emergencyFundBeyondGoldCovers() {
        RankFactsBuilder person =
                aPlatinumPerson()
                        .spending("2000.00")
                        .emergencyFund("11000.00")
                        .debt(AUTO, "5000.00", "3.000");

        assertThat(status(person, Rank.PLATINUM).met()).isTrue();
        assertThat(((Parts) status(person, Rank.PLATINUM).progress()).debt())
                .isEqualTo(remaining(0, "0.00"));
    }

    @Test
    void staleBrokerageDoesNotAffectPlatinum() {
        RankFactsBuilder person =
                aPlatinumPerson()
                        .spending("2000.00")
                        .emergencyFund("11000.00")
                        .debt(AUTO, "5000.00", "3.000")
                        .staleAccount(AccountKind.INVESTMENT, false);

        Status platinum = status(person, Rank.PLATINUM);

        assertThat(platinum.outcome()).isEqualTo(Outcome.MET);
        assertThat(platinum.staleAccountIds()).isEmpty();
    }

    @Test
    void theCoverMustReachEveryLowRateLoanTogether() {
        RankFactsBuilder twoLoans =
                aPlatinumPerson()
                        .emergencyFund("18999.99")
                        .debt(AUTO, "6000.00", "3.900")
                        .debt(STUDENT, "4000.00", "4.500");

        assertThat(status(twoLoans, Rank.PLATINUM).progress())
                .isEqualTo(new Parts(remaining(2, "10000.00"), target("3000.00", "3000.00")));
        assertThat(status(twoLoans.emergencyFund("19000.00"), Rank.PLATINUM).met()).isTrue();
    }

    /** An emergency fund short of Gold covers nothing. */
    @Test
    void anEmergencyFundBelowGoldCoversNothing() {
        RankFactsBuilder person =
                aPlatinumPerson().emergencyFund("1000.00").debt(AUTO, "12000.00", "3.900");

        assertThat(((Parts) status(person, Rank.PLATINUM).progress()).debt())
                .isEqualTo(remaining(1, "12000.00"));
    }

    @Test
    void withoutSpendingHistoryThereIsNoCover() {
        RankFactsBuilder person =
                aPlatinumPerson()
                        .noSpendingHistory()
                        .emergencyFund("50000.00")
                        .debt(AUTO, "5000.00", "3.900");

        assertThat(((Parts) status(person, Rank.PLATINUM).progress()).debt())
                .isEqualTo(remaining(1, "5000.00"));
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
                aPlatinumPerson().emergencyFund("60000.00").debt(STUDENT, "2000.00", "6.000");

        RankResult result = evaluate(person);

        assertThat(result.qualifying()).contains(Rank.GOLD);
        assertThat(result.statuses().get(Rank.SILVER).met()).isTrue();
        assertThat(result.statuses().get(Rank.PLATINUM))
                .isEqualTo(
                        new Status(
                                Outcome.FAILED,
                                new Parts(remaining(1, "2000.00"), target("3000.00", "3000.00")),
                                null));
    }

    /** A covered low-rate loan is not in the way; the loan at 6% beside it is. */
    @Test
    void onlyTheDebtsInTheWayAreCounted() {
        RankFactsBuilder person =
                aPlatinumPerson()
                        .emergencyFund("60000.00")
                        .debt(AUTO, "12000.00", "3.900")
                        .debt(STUDENT, "2000.00", "6.000");

        assertThat(((Parts) status(person, Rank.PLATINUM).progress()).debt())
                .isEqualTo(remaining(1, "2000.00"));
    }

    @Test
    void aDebtWithNoAprBlocksPlatinum() {
        RankFactsBuilder person =
                aPlatinumPerson().emergencyFund("60000.00").debtWithNoApr(AUTO, "2000.00");

        assertThat(status(person, Rank.PLATINUM))
                .isEqualTo(
                        new Status(
                                Outcome.UNVERIFIED,
                                new Parts(remaining(1, "2000.00"), target("3000.00", "3000.00")),
                                "enter_apr"));
    }

    // ---- Platinum: investing ----------------------------------------------------------------

    @Test
    void platinumNeedsIncome() {
        RankFactsBuilder person = aGoldPerson().income("0.00").invested("3000.00");

        assertThat(evaluate(person).qualifying()).contains(Rank.GOLD);
        assertThat(status(person, Rank.PLATINUM))
                .isEqualTo(
                        new Status(
                                Outcome.FAILED,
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
                                Outcome.FAILED,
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
                                Outcome.FAILED,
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

    /** 3,000.00 a month: 36,000.00, 180,000.00, and 540,000.00 invested. */
    private static Stream<Arguments> spendingMultipleTiers() {
        return Stream.of(
                row("belowDiamond", aDiamondPerson().investedAssets("35999.99"), Rank.PLATINUM),
                row("diamond", aDiamondPerson().investedAssets("36000.00"), Rank.DIAMOND),
                row("justOverDiamond", aDiamondPerson().investedAssets("36000.01"), Rank.DIAMOND),
                row("belowMaster", aDiamondPerson().investedAssets("179999.99"), Rank.DIAMOND),
                row("master", aDiamondPerson().investedAssets("180000.00"), Rank.MASTER),
                row("justOverMaster", aDiamondPerson().investedAssets("180000.01"), Rank.MASTER),
                row("belowGrandmaster", aDiamondPerson().investedAssets("539999.99"), Rank.MASTER),
                row("grandmaster", aDiamondPerson().investedAssets("540000.00"), Rank.GRANDMASTER),
                row(
                        "justOverGrandmaster",
                        aDiamondPerson().investedAssets("540000.01"),
                        Rank.GRANDMASTER),
                // A rental under water can make the total negative.
                row(
                        "negativeInvestedAssets",
                        aDiamondPerson().investedAssets("-5000.00"),
                        Rank.PLATINUM));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource
    void spendingMultipleTiers(String name, RankFactsBuilder person, Optional<Rank> expected) {
        assertThat(evaluate(person).qualifying()).isEqualTo(expected);
    }

    // ---- Diamond to Legend scale with spending ----------------------------------------------

    /** Spends 2,000.00 a month without debt payments, so a year of spending is 24,000.00. */
    private static RankFactsBuilder spendsTwoThousand() {
        return aPlatinumPerson().spendingWithoutDebtPayments("2000.00");
    }

    @Test
    void diamondAtOneYearOfSpending() {
        RankFactsBuilder met = spendsTwoThousand().investedAssets("24000.00");
        RankFactsBuilder oneCentShort = spendsTwoThousand().investedAssets("23999.99");

        assertThat(status(met, Rank.DIAMOND))
                .isEqualTo(new Status(Outcome.MET, target("24000.00", "24000.00"), null));
        assertThat(evaluate(met).qualifying()).contains(Rank.DIAMOND);
        assertThat(status(oneCentShort, Rank.DIAMOND))
                .isEqualTo(new Status(Outcome.FAILED, target("23999.99", "24000.00"), null));
        assertThat(evaluate(oneCentShort).qualifying()).contains(Rank.PLATINUM);
    }

    @Test
    void masterAtFiveYears() {
        RankFactsBuilder met = spendsTwoThousand().investedAssets("120000.00");

        assertThat(status(met, Rank.MASTER))
                .isEqualTo(new Status(Outcome.MET, target("120000.00", "120000.00"), null));
        assertThat(evaluate(met).qualifying()).contains(Rank.MASTER);
        assertThat(evaluate(spendsTwoThousand().investedAssets("119999.99")).qualifying())
                .contains(Rank.DIAMOND);
    }

    @Test
    void grandmasterAtFifteenYears() {
        RankFactsBuilder met = spendsTwoThousand().investedAssets("360000.00");

        assertThat(status(met, Rank.GRANDMASTER))
                .isEqualTo(new Status(Outcome.MET, target("360000.00", "360000.00"), null));
        assertThat(evaluate(met).qualifying()).contains(Rank.GRANDMASTER);
        assertThat(evaluate(spendsTwoThousand().investedAssets("359999.99")).qualifying())
                .contains(Rank.MASTER);
    }

    /** A paid-off 500,000.00 home is net worth, but the residence never counts toward a rank. */
    @Test
    void homeEquityNoLongerCounts() {
        RankFactsBuilder person =
                spendsTwoThousand()
                        .account(
                                new RankFacts.FactAccount(
                                        UUID.randomUUID(),
                                        AccountKind.PROPERTY,
                                        false,
                                        false,
                                        false))
                        .investedAssets("0.00");

        assertThat(status(person, Rank.DIAMOND))
                .isEqualTo(new Status(Outcome.FAILED, target("0.00", "24000.00"), null));
        assertThat(evaluate(person).qualifying()).contains(Rank.PLATINUM);
    }

    @Test
    void diamondUnverifiedWithoutSpending() {
        RankFactsBuilder person =
                aPlatinumPerson().noSpendingWithoutDebtPayments().investedAssets("500000.00");

        for (Rank rank : List.of(Rank.DIAMOND, Rank.MASTER, Rank.GRANDMASTER, Rank.LEGEND)) {
            assertThat(status(person, rank))
                    .as("%s", rank)
                    .isEqualTo(
                            new Status(Outcome.UNVERIFIED, new None(), "needs_spending_history"));
        }
        assertThat(evaluate(person).qualifying()).contains(Rank.PLATINUM);
    }

    @Test
    void masterUsesTheBetterOfTodayAndTheAverage() {
        RankFactsBuilder person =
                spendsTwoThousand().investedAssets("110000.00").investedAssetsAverage("121000.00");

        // Met on the average; the progress shows today's number.
        assertThat(status(person, Rank.MASTER))
                .isEqualTo(new Status(Outcome.MET, target("110000.00", "120000.00"), null));
        assertThat(evaluate(person).qualifying()).contains(Rank.MASTER);
    }

    @Test
    void diamondStalenessFollowsLegend() {
        RankFactsBuilder diamond = spendsTwoThousand().investedAssets("24000.00");

        // The residence, or its mortgage: not counted, so its staleness doesn't matter.
        Status notCounted =
                status(diamond.staleAccount(AccountKind.PROPERTY, false, false), Rank.DIAMOND);
        assertThat(notCounted.outcome()).isEqualTo(Outcome.MET);
        assertThat(notCounted.staleAccountIds()).isEmpty();

        Status counted =
                status(
                        spendsTwoThousand()
                                .investedAssets("24000.00")
                                .staleAccount(AccountKind.INVESTMENT, false, true),
                        Rank.DIAMOND);
        assertThat(counted.outcome()).isEqualTo(Outcome.UNVERIFIED);
        assertThat(counted.lockedReason()).isEqualTo("reconnect_account");
        assertThat(counted.staleAccountIds()).hasSize(1);
    }

    @Test
    void residenceHintOnTheLowestUnmetRank() {
        UUID property = UUID.randomUUID();

        RankResult belowDiamond =
                evaluate(spendsTwoThousand().investedAssets("0.00").unchosenProperty(property));
        assertHintOnlyOn(belowDiamond, Rank.DIAMOND, "choose_primary_residence", property);

        RankResult allMet = evaluate(aLegendPerson().unchosenProperty(property));
        assertHintOnlyOn(allMet, Rank.LEGEND, "choose_primary_residence", property);
    }

    @Test
    void rentalLoanHintOnTheLowestUnmetRank() {
        UUID rental = UUID.randomUUID();

        // Diamond is met and Master isn't, so Master carries the hint.
        RankResult result =
                evaluate(spendsTwoThousand().investedAssets("24000.00").unlinkedRental(rental));
        assertHintOnlyOn(result, Rank.MASTER, "link_rental_loan", rental);

        // An unverified rank isn't met, so it carries the hint too.
        RankResult unverified =
                evaluate(aLegendPerson().noSpendingWithoutDebtPayments().unlinkedRental(rental));
        assertHintOnlyOn(unverified, Rank.DIAMOND, "link_rental_loan", rental);
    }

    private static void assertHintOnlyOn(
            RankResult result, Rank rank, String hint, UUID accountId) {
        for (Rank each : Rank.values()) {
            Status status = result.statuses().get(each);
            if (each == rank) {
                assertThat(status.hint()).as("%s", each).isEqualTo(hint);
                assertThat(status.hintAccountId()).as("%s", each).isEqualTo(accountId);
            } else {
                assertThat(status.hint()).as("%s", each).isNull();
                assertThat(status.hintAccountId()).as("%s", each).isNull();
            }
        }
    }

    // ---- Legend -----------------------------------------------------------------------------

    @Test
    void legendUsesSpendingWithoutDebtPayments() {
        // 5,000.00 a month with debt payments, 4,000.00 without: 25 x 12 x 4,000 = 1,200,000.
        RankFactsBuilder person =
                aGrandmasterPerson()
                        .spending("5000.00")
                        .emergencyFund("15000.00")
                        .spendingWithoutDebtPayments("4000.00");

        assertThat(status(person.investedAssets("1200000.00"), Rank.LEGEND))
                .isEqualTo(new Status(Outcome.MET, target("1200000.00", "1200000.00"), null));
        assertThat(evaluate(person).qualifying()).contains(Rank.LEGEND);
        assertThat(status(person.investedAssets("1199999.99"), Rank.LEGEND))
                .isEqualTo(new Status(Outcome.FAILED, target("1199999.99", "1200000.00"), null));
        assertThat(evaluate(person).qualifying()).contains(Rank.GRANDMASTER);
    }

    @Test
    void legendHintsCarryTheAccount() {
        UUID property = UUID.randomUUID();
        UUID rental = UUID.randomUUID();

        RankResult choose = evaluate(aLegendPerson().unchosenProperty(property));
        assertThat(choose.statuses().get(Rank.LEGEND).hint()).isEqualTo("choose_primary_residence");
        assertThat(choose.statuses().get(Rank.LEGEND).hintAccountId()).isEqualTo(property);

        RankResult link = evaluate(aLegendPerson().unlinkedRental(rental));
        assertThat(link.statuses().get(Rank.LEGEND).hint()).isEqualTo("link_rental_loan");
        assertThat(link.statuses().get(Rank.LEGEND).hintAccountId()).isEqualTo(rental);

        Status none = status(aLegendPerson(), Rank.LEGEND);
        assertThat(none.hint()).isNull();
        assertThat(none.hintAccountId()).isNull();

        for (RankResult result : List.of(choose, link)) {
            result.statuses().entrySet().stream()
                    .filter(entry -> entry.getKey() != Rank.LEGEND)
                    .forEach(
                            entry -> {
                                assertThat(entry.getValue().hint()).isNull();
                                assertThat(entry.getValue().hintAccountId()).isNull();
                            });
        }
    }

    @Test
    void legendIsNotMetWhileThatSpendingIsUnknown() {
        RankFactsBuilder person = aLegendPerson().noSpendingWithoutDebtPayments();

        // Diamond to Grandmaster read the same spending, so they are unverified too.
        assertThat(evaluate(person).qualifying()).contains(Rank.PLATINUM);
        assertThat(status(person, Rank.LEGEND))
                .isEqualTo(new Status(Outcome.UNVERIFIED, new None(), "needs_spending_history"));
    }

    @Test
    void aLegendTargetOfZeroNeedsACountedAccount() {
        RankFactsBuilder withAnAccount =
                anIronPerson().spendingWithoutDebtPayments("0.00").investedAssets("10.00");
        RankFactsBuilder withNothing = aPersonWithNothing().spendingWithoutDebtPayments("0.00");

        assertThat(status(withAnAccount, Rank.LEGEND))
                .isEqualTo(new Status(Outcome.MET, target("10.00", "0.00"), null));
        assertThat(status(withNothing, Rank.LEGEND))
                .isEqualTo(new Status(Outcome.FAILED, target("0.00", "0.00"), null));
    }

    // ---- Timing policies: met, failed, or unverified ----------------------------------------

    private static Stream<Arguments> staleInputs() {
        // Each row starts from a Legend person, so every rank is met until one account goes stale.
        // Diamond to Legend read the same accounts, so they always move together.
        Set<Rank> scaled = RankRules.SCALED_TO_SPENDING;
        return Stream.of(
                Arguments.of(
                        "emergencyFundCash",
                        AccountKind.CASH,
                        true,
                        union(Set.of(Rank.BRONZE, Rank.GOLD), scaled)),
                Arguments.of("otherCash", AccountKind.CASH, false, scaled),
                Arguments.of("debt", AccountKind.DEBT, false, Set.of(Rank.SILVER, Rank.PLATINUM)),
                Arguments.of("brokerage", AccountKind.INVESTMENT, false, scaled),
                Arguments.of("retirement", AccountKind.RETIREMENT, false, scaled),
                Arguments.of("hsa", AccountKind.HSA, false, scaled),
                Arguments.of("crypto", AccountKind.CRYPTO, false, scaled),
                // The unflagged residence: nothing reads it.
                Arguments.of("property", AccountKind.PROPERTY, false, Set.of()));
    }

    private static Set<Rank> union(Set<Rank> a, Set<Rank> b) {
        Set<Rank> all = EnumSet.noneOf(Rank.class);
        all.addAll(a);
        all.addAll(b);
        return all;
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource
    void staleInputs(String name, AccountKind kind, boolean emergencyFund, Set<Rank> expected) {
        RankFactsBuilder person = aLegendPerson().staleAccount(kind, emergencyFund);

        RankResult result = evaluate(person);

        for (Rank rank : Rank.values()) {
            Status status = result.statuses().get(rank);
            if (expected.contains(rank)) {
                assertThat(status.outcome()).as("%s", rank).isEqualTo(Outcome.UNVERIFIED);
                assertThat(status.lockedReason()).as("%s", rank).isEqualTo("reconnect_account");
                assertThat(status.staleAccountIds()).as("%s", rank).hasSize(1);
            } else {
                assertThat(status.outcome()).as("%s", rank).isEqualTo(Outcome.MET);
                assertThat(status.staleAccountIds()).as("%s", rank).isEmpty();
            }
        }
    }

    // The emergency fund feeds Platinum only through its cover, so with no low-rate debt to cover
    // a stale one leaves Platinum to its numbers. A brokerage never feeds it.
    @Test
    void staleBrokerageWithNoDebtLeavesPlatinumToItsNumbers() {
        RankFactsBuilder person = aPlatinumPerson().staleAccount(AccountKind.INVESTMENT, false);

        Status platinum = status(person, Rank.PLATINUM);

        assertThat(platinum.outcome()).isEqualTo(Outcome.MET);
        assertThat(platinum.staleAccountIds()).isEmpty();
    }

    @Test
    void staleBrokerageWithNoDebtStillFailsPlatinumOnItsNumbers() {
        RankFactsBuilder person =
                aPlatinumPerson().invested("0.00").staleAccount(AccountKind.INVESTMENT, false);

        assertThat(status(person, Rank.PLATINUM).outcome()).isEqualTo(Outcome.FAILED);
    }

    @Test
    void staleEmergencyFundUnverifiesPlatinumWhenALoanNeedsCover() {
        RankFactsBuilder person =
                aPlatinumPerson()
                        .emergencyFund("19000.00")
                        .debt(AUTO, "8000.00", "3.000")
                        .staleAccount(AccountKind.CASH, true);

        Status platinum = status(person, Rank.PLATINUM);

        assertThat(platinum.outcome()).isEqualTo(Outcome.UNVERIFIED);
        assertThat(platinum.lockedReason()).isEqualTo(RankEvaluator.RECONNECT_ACCOUNT);
        assertThat(platinum.staleAccountIds()).hasSize(1);
    }

    @Test
    void staleCoverAccountIsIgnoredWhenTheOnlyDebtIsAMortgage() {
        RankFactsBuilder person =
                aPlatinumPerson()
                        .debt(MORTGAGE, "200000.00", "3.000")
                        .staleAccount(AccountKind.INVESTMENT, false);

        assertThat(status(person, Rank.PLATINUM).outcome()).isEqualTo(Outcome.MET);
    }

    @Test
    void staleAccountUnverifiesEvenWhenNumbersPass() {
        RankFactsBuilder person = aBronzePerson().staleAccount(AccountKind.CASH, true);

        Status bronze = status(person, Rank.BRONZE);

        assertThat(bronze.outcome()).isEqualTo(Outcome.UNVERIFIED);
        assertThat(bronze.lockedReason()).isEqualTo(RankEvaluator.RECONNECT_ACCOUNT);
        assertThat(bronze.progress()).isEqualTo(target("1000.00", "1000.00"));
        assertThat(evaluate(person).qualifying()).contains(Rank.IRON);
    }

    @Test
    void staleNonEmergencyCashLeavesBronzeAlone() {
        RankFactsBuilder person = aGoldPerson().staleAccount(AccountKind.CASH, false);

        assertThat(status(person, Rank.BRONZE).outcome()).isEqualTo(Outcome.MET);
        assertThat(status(person, Rank.GOLD).outcome()).isEqualTo(Outcome.MET);
    }

    @Test
    void staleCardUnverifiesSilverAndPlatinumOnly() {
        RankFactsBuilder person = aLegendPerson().staleAccount(AccountKind.DEBT, false);

        RankResult result = evaluate(person);

        for (Rank rank : Rank.values()) {
            Outcome expected =
                    switch (rank) {
                        case SILVER, PLATINUM -> Outcome.UNVERIFIED;
                        default -> Outcome.MET;
                    };
            assertThat(result.statuses().get(rank).outcome()).as("%s", rank).isEqualTo(expected);
        }
    }

    @Test
    void aStaleMortgageDoesNotUnverifyPlatinum() {
        RankFactsBuilder person = aPlatinumPerson().staleDebt(MORTGAGE, "200000.00", "4.000");

        assertThat(status(person, Rank.SILVER).outcome()).isEqualTo(Outcome.UNVERIFIED);
        assertThat(status(person, Rank.PLATINUM).outcome()).isEqualTo(Outcome.MET);
    }

    @Test
    void ironIgnoresStaleness() {
        RankFactsBuilder person =
                anIronPerson()
                        .staleAccount(AccountKind.CASH, true)
                        .staleAccount(AccountKind.DEBT, false);

        Status iron = status(person, Rank.IRON);

        assertThat(iron.outcome()).isEqualTo(Outcome.MET);
        assertThat(iron.staleAccountIds()).isEmpty();
    }

    @Test
    void staleAccountIdsFollowTheOrderOfTheDaysAccounts() {
        RankFacts facts =
                aLegendPerson()
                        .staleAccount(AccountKind.RETIREMENT, false)
                        .staleAccount(AccountKind.PROPERTY, false)
                        .staleAccount(AccountKind.CASH, false)
                        .build();

        RankResult result = RankEvaluator.evaluate(facts, RULES);

        for (Rank rank : RankRules.SCALED_TO_SPENDING) {
            assertThat(result.statuses().get(rank).staleAccountIds())
                    .as("%s", rank)
                    .containsExactly(facts.accounts().get(0).id(), facts.accounts().get(2).id());
        }
    }

    // A rental's linked mortgage comes off the rental's value, so Legend reads it; the
    // residence's mortgage comes off nothing Legend counts, so it doesn't.
    @Test
    void staleRentalLoanMakesLegendUnverified() {
        RankFactsBuilder rentalLoan = aLegendPerson().staleAccount(AccountKind.DEBT, false, true);
        RankFactsBuilder residenceLoan =
                aLegendPerson().staleAccount(AccountKind.DEBT, false, false);

        Status rental = status(rentalLoan, Rank.LEGEND);
        assertThat(rental.outcome()).isEqualTo(Outcome.UNVERIFIED);
        assertThat(rental.lockedReason()).isEqualTo("reconnect_account");
        assertThat(rental.staleAccountIds()).hasSize(1);

        assertThat(status(residenceLoan, Rank.LEGEND))
                .isEqualTo(new Status(Outcome.MET, target("900000.00", "900000.00"), null));
    }

    @Test
    void reconnectComesBeforeEnterApr() {
        RankFactsBuilder person =
                aSilverPerson()
                        .debtWithNoApr(STUDENT, "4000.00")
                        .staleAccount(AccountKind.DEBT, false);

        assertThat(status(person, Rank.SILVER).lockedReason()).isEqualTo("reconnect_account");
    }

    @Test
    void debtWithNoAprIsUnverifiedForSilver() {
        RankFactsBuilder person = aSilverPerson().debtWithNoApr(STUDENT, "4000.00");

        assertThat(status(person, Rank.SILVER).outcome()).isEqualTo(Outcome.UNVERIFIED);
    }

    @Test
    void knownHighInterestBeatsMissingApr() {
        RankFactsBuilder person =
                aSilverPerson().debtWithNoApr(STUDENT, "4000.00").debt(CARD, "500.00", "24.000");

        Status silver = status(person, Rank.SILVER);

        assertThat(silver.outcome()).isEqualTo(Outcome.FAILED);
        assertThat(silver.lockedReason()).isNull();
    }

    @Test
    void reconnectComesBeforeAHistoryCode() {
        RankFactsBuilder person =
                aSilverPerson().emergencyFund("50000.00").staleAccount(AccountKind.CASH, true);

        Status gold = status(person, Rank.GOLD);

        assertThat(gold.outcome()).isEqualTo(Outcome.UNVERIFIED);
        assertThat(gold.lockedReason()).isEqualTo("reconnect_account");
    }

    @Test
    void goldWithoutHistoryIsUnverified() {
        RankFactsBuilder person = aSilverPerson().emergencyFund("50000.00");

        assertThat(status(person, Rank.GOLD).outcome()).isEqualTo(Outcome.UNVERIFIED);
        assertThat(status(person, Rank.GOLD).lockedReason()).isEqualTo("needs_spending_history");
    }

    @Test
    void platinumWithoutAWholeMonthIsUnverified() {
        RankFactsBuilder person = aGoldPerson().noInvestingHistory();

        Status platinum = status(person, Rank.PLATINUM);

        assertThat(platinum.outcome()).isEqualTo(Outcome.UNVERIFIED);
        assertThat(platinum.lockedReason()).isEqualTo(RankEvaluator.NEEDS_INVESTING_HISTORY);
        assertThat(evaluate(person).qualifying()).contains(Rank.GOLD);
    }

    @Test
    void platinumWithNoIncomeFails() {
        RankFactsBuilder person = aGoldPerson().income("0.00").invested("0.00");

        Status platinum = status(person, Rank.PLATINUM);

        assertThat(platinum.outcome()).isEqualTo(Outcome.FAILED);
        assertThat(platinum.lockedReason()).isEqualTo("needs_income");
    }

    private static Stream<Arguments> platinumWithMissingAprs() {
        return Stream.of(
                Arguments.of(
                        "onlyDebtsWithNoAprAndInvestingMet",
                        aPlatinumPerson().debtWithNoApr(AUTO, "1000.00"),
                        Outcome.UNVERIFIED,
                        "enter_apr"),
                Arguments.of(
                        "investingNotMet",
                        aPlatinumPerson().debtWithNoApr(AUTO, "1000.00").invested("10.00"),
                        Outcome.FAILED,
                        null),
                Arguments.of(
                        "aKnownHighDebtAlsoInTheWay",
                        aPlatinumPerson()
                                .debtWithNoApr(AUTO, "1000.00")
                                .debt(CARD, "500.00", "24.000"),
                        Outcome.FAILED,
                        null));
    }

    @ParameterizedTest(name = "{0}")
    @MethodSource
    void platinumWithMissingAprs(
            String name, RankFactsBuilder person, Outcome outcome, String reason) {
        Status platinum = status(person, Rank.PLATINUM);

        assertThat(platinum.outcome()).isEqualTo(outcome);
        assertThat(platinum.lockedReason()).isEqualTo(reason);
    }

    @Test
    void legendMetByAverageAfterADip() {
        // Independence number 900,000.00: today 24x (864,000.00), the average 25.2x (907,200.00).
        RankFactsBuilder person =
                aLegendPerson().investedAssets("864000.00").investedAssetsAverage("907200.00");

        Status legend = status(person, Rank.LEGEND);

        assertThat(legend.outcome()).isEqualTo(Outcome.MET);
        assertThat(legend.progress()).isEqualTo(target("864000.00", "900000.00"));
        assertThat(evaluate(person).qualifying()).contains(Rank.LEGEND);
    }

    @Test
    void legendMetWithGrandmasterOnTodayStopsBelowGrandmaster() {
        // Grandmaster reads only today: 300,000.00 is under 15x (360,000.00). Legend reads the
        // average: 610,000.00 is over 25x (600,000.00).
        RankRules rules = TestRankRules.withMeasure(Rank.GRANDMASTER, Measure.CURRENT, null);
        RankFactsBuilder person =
                aLegendPerson()
                        .spendingWithoutDebtPayments("2000.00")
                        .investedAssets("300000.00")
                        .investedAssetsAverage("610000.00");

        RankResult result = RankEvaluator.evaluate(person.build(), rules);

        assertThat(result.statuses().get(Rank.LEGEND).outcome()).isEqualTo(Outcome.MET);
        assertThat(result.statuses().get(Rank.GRANDMASTER).outcome()).isEqualTo(Outcome.FAILED);
        assertThat(result.qualifying()).contains(Rank.MASTER);
    }

    @Test
    void legendFailsWhenBothAreBelow() {
        RankFactsBuilder person =
                aLegendPerson().investedAssets("864000.00").investedAssetsAverage("880000.00");

        assertThat(status(person, Rank.LEGEND).outcome()).isEqualTo(Outcome.FAILED);
    }

    @Test
    void qualifyingStopsAtFirstUnverified() {
        RankFactsBuilder person = aLegendPerson().staleAccount(AccountKind.DEBT, false);

        assertThat(evaluate(person).qualifying()).contains(Rank.BRONZE);
    }

    @Test
    void outcomeKeysAreLowercase() {
        assertThat(Outcome.UNVERIFIED.key()).isEqualTo("unverified");
        assertThat(Outcome.MET.key()).isEqualTo("met");
        assertThat(Outcome.FAILED.key()).isEqualTo("failed");
    }
}
