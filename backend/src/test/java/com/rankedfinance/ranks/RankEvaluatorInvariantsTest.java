package com.rankedfinance.ranks;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.DebtType;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.EnumSet;
import java.util.List;
import java.util.Optional;
import java.util.Random;
import java.util.Set;
import java.util.function.Supplier;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

/**
 * Things that must hold for any facts at all. The generator starts from a person at a random rank
 * and then moves some numbers, often to a line or one cent either side of it. The seed is fixed, so
 * a failure repeats; the failing facts are printed in the assertion message.
 */
class RankEvaluatorInvariantsTest {

    private static final long SEED = 20261206L;
    private static final int PEOPLE = 5_000;
    private static final BigDecimal CENT = new BigDecimal("0.01");
    private static final RankRules RULES = TestRankRules.shipped();

    private static final List<Supplier<RankFactsBuilder>> STARTS =
            List.of(
                    RankFactsBuilder::aPersonWithNothing,
                    RankFactsBuilder::anIronPerson,
                    RankFactsBuilder::aBronzePerson,
                    RankFactsBuilder::aSilverPerson,
                    RankFactsBuilder::aGoldPerson,
                    RankFactsBuilder::aPlatinumPerson,
                    RankFactsBuilder::aDiamondPerson,
                    RankFactsBuilder::aMasterPerson,
                    RankFactsBuilder::aGrandmasterPerson,
                    RankFactsBuilder::aLegendPerson);
    private static final String[] SPENDING = {"0.00", "1000.00", "3000.00", "3333.33", "4000.00"};
    private static final String[] INCOME = {"0.00", "0.01", "12345.67", "20000.00"};
    private static final String[] APRS = {
        null, "0.000", "3.900", "4.999", "5.000", "5.001", "7.999", "8.000", "8.001", "24.000"
    };

    private static List<RankFacts> people;

    @BeforeAll
    static void generate() {
        Random random = new Random(SEED);
        people = new ArrayList<>();
        for (int i = 0; i < PEOPLE; i++) {
            people.add(person(random));
        }
    }

    @Test
    void theGeneratorReachesEveryRankAndNoRank() {
        Set<Rank> seen = EnumSet.noneOf(Rank.class);
        boolean nothing = false;
        for (RankFacts facts : people) {
            Optional<Rank> qualifying = evaluate(facts).qualifying();
            qualifying.ifPresent(seen::add);
            nothing |= qualifying.isEmpty();
        }
        assertThat(seen).containsExactly(Rank.values());
        assertThat(nothing).isTrue();
    }

    @Test
    void ranksStack() {
        for (RankFacts facts : people) {
            RankResult result = evaluate(facts);
            assertThat(result.statuses()).as("%s", facts).containsOnlyKeys(Rank.values());

            // The first rank whose own rule is not MET (failed or unverified); the qualifying rank
            // is the one below it.
            Optional<Rank> expected = Optional.empty();
            for (Rank rank : Rank.values()) {
                if (result.statuses().get(rank).outcome() != Outcome.MET) {
                    break;
                }
                expected = Optional.of(rank);
            }
            assertThat(result.qualifying()).as("%s", facts).isEqualTo(expected);

            for (Rank rank : Rank.values()) {
                boolean atOrBelow = rank.ordinal() <= height(result);
                if (atOrBelow) {
                    assertThat(result.statuses().get(rank).met())
                            .as("%s is at or below the qualifying rank of %s", rank, facts)
                            .isTrue();
                } else if (!result.statuses().get(rank).met()) {
                    assertThat(height(result))
                            .as("%s is not met for %s", rank, facts)
                            .isLessThan(rank.ordinal());
                }
            }
        }
    }

    @Test
    void markingAnAccountStaleNeverMakesARankMet() {
        Random random = new Random(SEED + 5);
        AccountKind[] kinds = AccountKind.values();
        for (RankFacts facts : people) {
            RankFactsBuilder staler = RankFactsBuilder.from(facts);
            // One stale account of a random kind, and often a stale copy of one of the debts.
            staler.staleAccount(kinds[random.nextInt(kinds.length)], random.nextBoolean());
            if (!facts.debts().isEmpty() && random.nextBoolean()) {
                RankFacts.Debt debt = facts.debts().get(random.nextInt(facts.debts().size()));
                staler.account(
                        new RankFacts.FactAccount(debt.id(), AccountKind.DEBT, false, false, true));
            }
            RankFacts stale = staler.build();

            RankResult before = evaluate(facts);
            RankResult after = evaluate(stale);
            for (Rank rank : Rank.values()) {
                if (after.statuses().get(rank).outcome() == Outcome.MET) {
                    assertThat(before.statuses().get(rank).outcome())
                            .as("%s before: %s%nafter: %s", rank, facts, stale)
                            .isEqualTo(Outcome.MET);
                }
            }
        }
    }

    @Test
    void withCompleteDataNothingIsUnverified() {
        int checked = 0;
        for (RankFacts facts : people) {
            boolean complete =
                    facts.accounts().stream().noneMatch(RankFacts.FactAccount::stale)
                            && facts.debts().stream().allMatch(debt -> debt.apr() != null)
                            && facts.monthlySpending().isPresent()
                            && facts.monthlySpendingWithoutDebtPayments().isPresent()
                            && facts.investing().isPresent();
            if (!complete) {
                continue;
            }
            checked++;
            evaluate(facts)
                    .statuses()
                    .forEach(
                            (rank, status) ->
                                    assertThat(status.outcome())
                                            .as("%s for %s", rank, facts)
                                            .isNotEqualTo(Outcome.UNVERIFIED));
        }
        assertThat(checked).isGreaterThan(100);
    }

    @Test
    void addingEmergencyFundMoneyNeverLowersTheRank() {
        Random random = new Random(SEED + 1);
        for (RankFacts facts : people) {
            BigDecimal more = facts.emergencyFund().add(extra(random));
            RankFacts richer =
                    RankFactsBuilder.from(facts)
                            .emergencyFund(more.toPlainString())
                            .emergencyFundAccount(facts.hasEmergencyFundAccount())
                            .build();
            assertNeverLower(facts, richer);
        }
    }

    @Test
    void addingNetWorthNeverLowersTheRank() {
        Random random = new Random(SEED + 2);
        for (RankFacts facts : people) {
            BigDecimal more = facts.netWorth().add(extra(random));
            assertNeverLower(
                    facts, RankFactsBuilder.from(facts).netWorth(more.toPlainString()).build());
        }
    }

    @Test
    void addingInvestmentsNeverLowersTheRank() {
        Random random = new Random(SEED + 3);
        for (RankFacts facts : people) {
            RankFactsBuilder richer = RankFactsBuilder.from(facts);
            // Any mix of: a bigger brokerage, more invested assets, more invested in the window.
            int mix = 1 + random.nextInt(7);
            if ((mix & 1) != 0) {
                richer.brokerage(facts.brokerage().add(extra(random)).toPlainString());
            }
            if ((mix & 2) != 0) {
                richer.investedAssets(facts.investedAssets().add(extra(random)).toPlainString());
            }
            if ((mix & 4) != 0) {
                richer.invested(
                        facts.investing()
                                .orElseThrow()
                                .invested()
                                .add(extra(random))
                                .toPlainString());
            }
            assertNeverLower(facts, richer.build());
        }
    }

    @Test
    void addingHighInterestDebtNeverRaisesTheRank() {
        Random random = new Random(SEED + 4);
        DebtType[] types = DebtType.values();
        for (RankFacts facts : people) {
            String apr = random.nextBoolean() ? "8.001" : "24.000";
            String balance =
                    random.nextBoolean() ? "0.01" : cents(random, 2_000_000).toPlainString();
            RankFacts deeper =
                    RankFactsBuilder.from(facts)
                            .debt(types[random.nextInt(types.length)], balance, apr)
                            .build();
            assertThat(height(evaluate(deeper)))
                    .as("before: %s%nafter: %s", facts, deeper)
                    .isLessThanOrEqualTo(height(evaluate(facts)));
        }
    }

    private static void assertNeverLower(RankFacts before, RankFacts after) {
        assertThat(height(evaluate(after)))
                .as("before: %s%nafter: %s", before, after)
                .isGreaterThanOrEqualTo(height(evaluate(before)));
    }

    private static RankResult evaluate(RankFacts facts) {
        return RankEvaluator.evaluate(facts, RULES);
    }

    /** The qualifying rank as a number, with -1 for no rank, so two results can be compared. */
    private static int height(RankResult result) {
        return result.qualifying().map(Rank::ordinal).orElse(-1);
    }

    // ---- The generator ----------------------------------------------------------------------

    private static RankFacts person(Random random) {
        RankFactsBuilder person = STARTS.get(random.nextInt(STARTS.size())).get();

        // The numbers other lines hang off come first.
        if (chance(random, 30)) {
            if (chance(random, 25)) {
                person.noSpendingHistory();
            } else {
                person.spending(pick(random, SPENDING));
            }
        }
        if (chance(random, 30)) {
            if (chance(random, 25)) {
                person.noSpendingWithoutDebtPayments();
            } else {
                person.spendingWithoutDebtPayments(pick(random, SPENDING));
            }
        }
        if (chance(random, 30)) {
            person.income(pick(random, INCOME));
        }
        int debts = chance(random, 40) ? 1 + random.nextInt(3) : 0;
        for (int i = 0; i < debts; i++) {
            DebtType type = DebtType.values()[random.nextInt(DebtType.values().length)];
            String balance =
                    chance(random, 15)
                            ? pick(random, new String[] {"0.00", "-25.00", "0.01"})
                            : cents(random, 2_000_000).toPlainString();
            person.debt(type, balance, pick(random, APRS), !chance(random, 15));
        }
        RankFacts soFar = person.build();
        BigDecimal goldLine =
                soFar.monthlySpending()
                        .map(s -> s.multiply(BigDecimal.valueOf(RULES.spendingMonths())))
                        .orElse(BigDecimal.ZERO);
        BigDecimal owed =
                soFar.debts().stream()
                        .filter(debt -> debt.isDebt() && debt.type() != DebtType.MORTGAGE)
                        .map(RankFacts.Debt::balance)
                        .filter(balance -> balance.signum() > 0)
                        .reduce(BigDecimal.ZERO, BigDecimal::add);

        if (chance(random, 30)) {
            String fund =
                    money(random, 6_000_000, RULES.emergencyFund(), goldLine, goldLine.add(owed));
            person.emergencyFund(fund);
        }
        if (chance(random, 10)) {
            person.emergencyFundAccount(random.nextBoolean());
        }
        if (chance(random, 10)) {
            person.countedAccount(random.nextBoolean());
        }
        if (chance(random, 40)) {
            BigDecimal beyondGold =
                    person.build().emergencyFund().subtract(goldLine).max(BigDecimal.ZERO);
            person.brokerage(money(random, 6_000_000, owed, owed.subtract(beyondGold)));
        }
        if (chance(random, 30)) {
            BigDecimal line =
                    RULES.investedShare()
                            .multiply(person.build().investing().orElseThrow().income())
                            .setScale(2, RoundingMode.CEILING);
            person.invested(money(random, 1_000_000, line));
        }
        if (chance(random, 30)) {
            person.netWorth(
                    money(
                            random,
                            100_000_000,
                            RULES.netWorth(Rank.DIAMOND),
                            RULES.netWorth(Rank.MASTER),
                            RULES.netWorth(Rank.GRANDMASTER),
                            new BigDecimal("-5000.00")));
        }
        if (chance(random, 30)) {
            BigDecimal line =
                    person.build()
                            .monthlySpendingWithoutDebtPayments()
                            .map(
                                    s ->
                                            s.multiply(
                                                    BigDecimal.valueOf(
                                                            RULES.spendingMultiple() * 12L)))
                            .orElse(BigDecimal.ZERO);
            person.investedAssets(money(random, 200_000_000, line));
        }
        return person.build();
    }

    /** Half the time a line or one cent either side of it; otherwise any amount up to the limit. */
    private static String money(Random random, int limitCents, BigDecimal... lines) {
        BigDecimal amount;
        if (random.nextBoolean()) {
            BigDecimal line = lines[random.nextInt(lines.length)];
            amount = line.add(CENT.multiply(BigDecimal.valueOf(random.nextInt(3) - 1)));
        } else {
            amount = cents(random, limitCents);
        }
        return amount.setScale(2, RoundingMode.UNNECESSARY).toPlainString();
    }

    /** An amount to add: often a single cent, never nothing. */
    private static BigDecimal extra(Random random) {
        return random.nextBoolean() ? CENT : cents(random, 50_000_000).add(CENT);
    }

    /** A whole number of cents from 0.00 up to the limit, with no {@code double} involved. */
    private static BigDecimal cents(Random random, int limitCents) {
        return BigDecimal.valueOf(random.nextInt(limitCents + 1), 2);
    }

    private static boolean chance(Random random, int percent) {
        return random.nextInt(100) < percent;
    }

    private static String pick(Random random, String[] values) {
        return values[random.nextInt(values.length)];
    }
}
