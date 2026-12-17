package com.rankedfinance.ranks;

import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.DebtType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

/**
 * Builds {@link RankFacts} for tests. Start from a person who qualifies for nothing, or from a
 * person at a rank (each is built on the one before, using the shipped numbers), then set only what
 * the test cares about.
 */
public final class RankFactsBuilder {
    private boolean hasCountedAccount;
    private boolean hasEmergencyFundAccount;
    private BigDecimal emergencyFund = d("0.00");
    private final List<RankFacts.Debt> debts = new ArrayList<>();
    private Optional<BigDecimal> monthlySpending = Optional.empty();
    private Optional<BigDecimal> monthlySpendingWithoutDebtPayments = Optional.empty();
    private final List<RankFacts.FactAccount> accounts = new ArrayList<>();
    private Optional<RankFacts.HabitWindow> investing =
            Optional.of(
                    new RankFacts.HabitWindow(
                            LocalDate.of(2026, 11, 1),
                            LocalDate.of(2026, 11, 30),
                            d("0.00"),
                            d("0.00")));
    private BigDecimal investedAssets = d("0.00");
    // Null means "the same as investedAssets", the way the facts carry it when no rank averages.
    private BigDecimal investedAssetsAverage;
    private UUID unchosenPropertyId;
    private UUID unlinkedRentalId;

    private RankFactsBuilder() {}

    public static RankFactsBuilder aPersonWithNothing() {
        return new RankFactsBuilder();
    }

    public static RankFactsBuilder anIronPerson() {
        return aPersonWithNothing().countedAccount(true);
    }

    /** Carries a balance on a 24% card, which is what keeps Silver out of reach. */
    public static RankFactsBuilder aBronzePerson() {
        return anIronPerson().emergencyFund("1000.00").debt(DebtType.CARD, "500.00", "24.000");
    }

    /** The Bronze person with the card paid off. */
    public static RankFactsBuilder aSilverPerson() {
        return aBronzePerson().noDebts();
    }

    public static RankFactsBuilder aGoldPerson() {
        return aSilverPerson().spending("3000.00").emergencyFund("9000.00");
    }

    public static RankFactsBuilder aPlatinumPerson() {
        return aGoldPerson().income("20000.00").invested("3000.00");
    }

    /**
     * Spends 3,000.00 a month without debt payments, so a year of spending is 36,000.00: Diamond (1
     * year) asks for 36,000.00 invested, Master (5) 180,000.00, Grandmaster (15) 540,000.00, and
     * Legend (25) 900,000.00.
     */
    public static RankFactsBuilder aDiamondPerson() {
        return aPlatinumPerson().spendingWithoutDebtPayments("3000.00").investedAssets("36000.00");
    }

    public static RankFactsBuilder aMasterPerson() {
        return aDiamondPerson().investedAssets("180000.00");
    }

    public static RankFactsBuilder aGrandmasterPerson() {
        return aMasterPerson().investedAssets("540000.00");
    }

    /** The independence number is 900,000.00. */
    public static RankFactsBuilder aLegendPerson() {
        return aGrandmasterPerson().investedAssets("900000.00");
    }

    /** A builder holding the same values as {@code facts}, to change one thing. */
    public static RankFactsBuilder from(RankFacts facts) {
        RankFactsBuilder builder = new RankFactsBuilder();
        builder.hasCountedAccount = facts.hasCountedAccount();
        builder.hasEmergencyFundAccount = facts.hasEmergencyFundAccount();
        builder.emergencyFund = facts.emergencyFund();
        builder.debts.addAll(facts.debts());
        builder.monthlySpending = facts.monthlySpending();
        builder.monthlySpendingWithoutDebtPayments = facts.monthlySpendingWithoutDebtPayments();
        builder.accounts.addAll(facts.accounts());
        builder.investing = facts.investing();
        builder.investedAssets = facts.investedAssets();
        builder.investedAssetsAverage =
                facts.investedAssetsAverage().compareTo(facts.investedAssets()) == 0
                        ? null
                        : facts.investedAssetsAverage();
        builder.unchosenPropertyId = facts.unchosenPropertyId();
        builder.unlinkedRentalId = facts.unlinkedRentalId();
        return builder;
    }

    public RankFactsBuilder countedAccount(boolean has) {
        this.hasCountedAccount = has;
        return this;
    }

    /** Marks an emergency fund account and sets what it holds. */
    public RankFactsBuilder emergencyFund(String amount) {
        this.hasEmergencyFundAccount = true;
        this.emergencyFund = d(amount);
        return this;
    }

    public RankFactsBuilder emergencyFundAccount(boolean marked) {
        this.hasEmergencyFundAccount = marked;
        return this;
    }

    public RankFactsBuilder noDebts() {
        debts.clear();
        return this;
    }

    /** A debt that counts as debt. */
    public RankFactsBuilder debt(DebtType type, String balance, String apr) {
        return debt(type, balance, apr, true);
    }

    /** A debt with a known id, for tests that match today's debts to stored accounts. */
    public RankFactsBuilder debt(UUID id, DebtType type, String balance, String apr) {
        debts.add(new RankFacts.Debt(id, type, d(balance), d(apr), true));
        return this;
    }

    public RankFactsBuilder debtWithNoApr(DebtType type, String balance) {
        return debt(type, balance, null, true);
    }

    /** A card balance that {@code CardDebt} says is not debt. */
    public RankFactsBuilder paidInFullCard(String balance, String apr) {
        return debt(DebtType.CARD, balance, apr, false);
    }

    public RankFactsBuilder debt(DebtType type, String balance, String apr, boolean isDebt) {
        debts.add(
                new RankFacts.Debt(
                        UUID.randomUUID(), type, d(balance), apr == null ? null : d(apr), isDebt));
        return this;
    }

    public RankFactsBuilder spending(String amount) {
        this.monthlySpending = Optional.of(d(amount));
        return this;
    }

    public RankFactsBuilder noSpendingHistory() {
        this.monthlySpending = Optional.empty();
        return this;
    }

    public RankFactsBuilder spendingWithoutDebtPayments(String amount) {
        this.monthlySpendingWithoutDebtPayments = Optional.of(d(amount));
        return this;
    }

    public RankFactsBuilder noSpendingWithoutDebtPayments() {
        this.monthlySpendingWithoutDebtPayments = Optional.empty();
        return this;
    }

    /** Sets Platinum's window income, keeping what was invested. */
    public RankFactsBuilder income(String amount) {
        return investing(amount, investing.map(w -> w.invested().toPlainString()).orElse("0.00"));
    }

    /** Sets what was invested in Platinum's window, keeping the income. */
    public RankFactsBuilder invested(String amount) {
        return investing(investing.map(w -> w.income().toPlainString()).orElse("0.00"), amount);
    }

    public RankFactsBuilder investing(String income, String invested) {
        this.investing =
                Optional.of(
                        new RankFacts.HabitWindow(
                                LocalDate.of(2026, 11, 1),
                                LocalDate.of(2026, 11, 30),
                                d(income),
                                d(invested)));
        return this;
    }

    /** Not enough history to fill Platinum's window. */
    public RankFactsBuilder noInvestingHistory() {
        this.investing = Optional.empty();
        return this;
    }

    public RankFactsBuilder account(RankFacts.FactAccount account) {
        accounts.add(account);
        return this;
    }

    /**
     * A stale counted account with a random id: a linked account that stopped syncing. Legend reads
     * it when it is one of the kinds Legend always counts.
     */
    public RankFactsBuilder staleAccount(AccountKind kind, boolean emergencyFund) {
        return staleAccount(kind, emergencyFund, LegendAssets.isLiquid(kind));
    }

    /** A stale counted account, saying whether Legend reads it (a rental or its linked loan). */
    public RankFactsBuilder staleAccount(
            AccountKind kind, boolean emergencyFund, boolean countsTowardLegend) {
        return account(
                new RankFacts.FactAccount(
                        UUID.randomUUID(), kind, emergencyFund, countsTowardLegend, true));
    }

    /** A debt that counts, whose own account is stale. */
    public RankFactsBuilder staleDebt(DebtType type, String balance, String apr) {
        debt(type, balance, apr);
        return account(
                new RankFacts.FactAccount(
                        debts.get(debts.size() - 1).id(), AccountKind.DEBT, false, false, true));
    }

    public RankFactsBuilder investedAssets(String amount) {
        this.investedAssets = d(amount);
        return this;
    }

    public RankFactsBuilder investedAssetsAverage(String amount) {
        this.investedAssetsAverage = d(amount);
        return this;
    }

    public RankFactsBuilder unchosenProperty(UUID propertyId) {
        this.unchosenPropertyId = propertyId;
        return this;
    }

    public RankFactsBuilder unlinkedRental(UUID rentalId) {
        this.unlinkedRentalId = rentalId;
        return this;
    }

    public RankFacts build() {
        return new RankFacts(
                hasCountedAccount,
                hasEmergencyFundAccount,
                emergencyFund,
                debts,
                monthlySpending,
                monthlySpendingWithoutDebtPayments,
                accounts,
                investing,
                investedAssets,
                investedAssetsAverage == null ? investedAssets : investedAssetsAverage,
                unchosenPropertyId,
                unlinkedRentalId);
    }

    private static BigDecimal d(String value) {
        return new BigDecimal(value);
    }
}
