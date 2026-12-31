package com.rankedfinance.plan;

import com.rankedfinance.categories.MerchantKey;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.UUID;

/**
 * Finds income sources in recent deposits: the same payer into the same account on at least two
 * days. Pure. It only proposes; a person confirms (docs/design.md, "Uneven income").
 */
public final class IncomeDetector {

    /** How many days of deposits to read, today included: 16 weeks. */
    static final int WINDOW_DAYS = 112;

    /** The longest merchant key a source can store. Longer ones are cut the same way here. */
    static final int MAX_KEY_LENGTH = 120;

    static final int MAX_NAME_LENGTH = 80;

    /** Fixed pay varies by at most this much of its median. */
    private static final BigDecimal FIXED_PAY_SPREAD = new BigDecimal("0.05");

    /** How far a semimonthly payday can sit from its day, for weekends and holidays. */
    private static final int WEEKEND_DAYS = 2;

    private IncomeDetector() {}

    private record Group(UUID accountId, String key) {
        String matchKey() {
            return matchKeyOf(accountId, key);
        }
    }

    /** The stable name of one payer's deposits into one account. */
    static String matchKeyOf(UUID accountId, String merchantKey) {
        return accountId + ":" + merchantKey;
    }

    /**
     * The deposits no source covers and nobody dismissed, newest payday first. A source covers its
     * merchant key on its account, or on every account when it names none; a paused source still
     * covers its deposits.
     */
    public static List<IncomeProposal> detect(
            List<IncomeDeposit> deposits,
            List<IncomeSource> sources,
            Set<String> dismissedMatchKeys) {
        Map<Group, List<IncomeDeposit>> groups = new LinkedHashMap<>();
        for (IncomeDeposit deposit : deposits) {
            String key = keyOf(deposit);
            if (!key.isEmpty()) {
                groups.computeIfAbsent(new Group(deposit.accountId(), key), g -> new ArrayList<>())
                        .add(deposit);
            }
        }
        List<IncomeProposal> proposals = new ArrayList<>();
        groups.forEach(
                (group, rows) -> {
                    if (!dismissedMatchKeys.contains(group.matchKey())
                            && sources.stream().noneMatch(s -> covers(s, group))) {
                        propose(group, rows).ifPresent(proposals::add);
                    }
                });
        proposals.sort(
                Comparator.comparing(IncomeProposal::lastDepositDate, Comparator.reverseOrder())
                        .thenComparing(IncomeProposal::averageAmount, Comparator.reverseOrder())
                        .thenComparing(IncomeProposal::matchKey));
        return proposals;
    }

    private static boolean covers(IncomeSource source, Group group) {
        return group.key().equals(source.matchMerchantKey())
                && (source.accountId() == null || source.accountId().equals(group.accountId()));
    }

    /**
     * The stored merchant key, or one made the same way, or (when only digits and punctuation were
     * there to begin with) the description itself.
     */
    private static String keyOf(IncomeDeposit deposit) {
        String key = deposit.merchantKey();
        if (key == null || key.isBlank()) {
            key = MerchantKey.of(deposit.merchant(), deposit.description());
        }
        if (key.isBlank() && deposit.description() != null) {
            key = deposit.description().toUpperCase(Locale.ROOT);
        }
        key = key.replaceAll("[\\p{Cntrl}\\s]+", " ").strip();
        return cut(key, MAX_KEY_LENGTH);
    }

    private static Optional<IncomeProposal> propose(Group group, List<IncomeDeposit> deposits) {
        // One day's deposits are one payday: pay split in two, or two people with one employer.
        // Counted apart they would put gaps of 0 days between paydays.
        TreeMap<LocalDate, BigDecimal> paydays = new TreeMap<>();
        deposits.forEach(d -> paydays.merge(d.date(), d.amount(), BigDecimal::add));
        if (paydays.size() < 2) {
            return Optional.empty();
        }
        List<BigDecimal> amounts = List.copyOf(paydays.values());
        BigDecimal low = Collections.min(amounts).setScale(2, RoundingMode.HALF_UP);
        BigDecimal high = Collections.max(amounts).setScale(2, RoundingMode.HALF_UP);
        BigDecimal median = SteadyPay.fixedSteadyAmount(amounts);
        boolean fixed = high.subtract(low).compareTo(median.multiply(FIXED_PAY_SPREAD)) <= 0;
        IncomeDeposit newest =
                Collections.max(
                        deposits,
                        Comparator.comparing(IncomeDeposit::date)
                                .thenComparing(IncomeDeposit::amount)
                                .thenComparing(d -> nameOf(d, group.key())));
        return Optional.of(
                new IncomeProposal(
                        group.matchKey(),
                        group.key(),
                        nameOf(newest, group.key()),
                        group.accountId(),
                        newest.accountName(),
                        fixed ? IncomeType.SALARY : IncomeType.HOURLY,
                        schedule(List.copyOf(paydays.keySet())),
                        fixed ? median : SteadyPay.variableSteadyAmount(amounts),
                        average(amounts),
                        low,
                        high,
                        paydays.size(),
                        paydays.lastKey()));
    }

    private static BigDecimal average(Collection<BigDecimal> amounts) {
        return amounts.stream()
                .reduce(BigDecimal.ZERO, BigDecimal::add)
                .divide(BigDecimal.valueOf(amounts.size()), 2, RoundingMode.HALF_UP);
    }

    /** The schedule the median gap between paydays fits, from at least two days in order. */
    private static PaySchedule schedule(List<LocalDate> days) {
        List<Long> gaps = new ArrayList<>();
        for (int i = 1; i < days.size(); i++) {
            gaps.add(ChronoUnit.DAYS.between(days.get(i - 1), days.get(i)));
        }
        Collections.sort(gaps);
        // Twice the median, so a median halfway between two gaps stays a whole number.
        long twice = gaps.get((gaps.size() - 1) / 2) + gaps.get(gaps.size() / 2);
        if (twice >= 2 * 5 && twice <= 2 * 9) {
            return PaySchedule.WEEKLY;
        }
        if (twice >= 2 * 12 && twice <= 2 * 17 && semimonthly(days, gaps)) {
            return PaySchedule.SEMIMONTHLY;
        }
        if (twice >= 2 * 12 && twice <= 2 * 16) {
            return PaySchedule.BIWEEKLY;
        }
        if (twice >= 2 * 26 && twice <= 2 * 35) {
            return PaySchedule.MONTHLY;
        }
        return PaySchedule.IRREGULAR;
    }

    /**
     * True when every payday is near the 15th or the turn of the month, and both are hit. Every
     * second Friday can pass that for a month or so; it gives itself away by being exactly 14 days
     * apart each time, so then the days must be exactly the 1st, the 15th, or the last.
     */
    private static boolean semimonthly(List<LocalDate> days, List<Long> gaps) {
        int slack = gaps.stream().allMatch(g -> g == 14) ? 0 : WEEKEND_DAYS;
        boolean middle = false;
        boolean turn = false;
        for (LocalDate day : days) {
            if (Math.abs(day.getDayOfMonth() - 15) <= slack) {
                middle = true;
            } else if (day.getDayOfMonth() <= 1 + slack
                    || day.lengthOfMonth() - day.getDayOfMonth() <= slack) {
                turn = true;
            } else {
                return false;
            }
        }
        return middle && turn;
    }

    /** What the bank calls the payer, tidied to what a source's name allows. */
    private static String nameOf(IncomeDeposit deposit, String key) {
        String merchant = deposit.merchant();
        String name = merchant == null || merchant.isBlank() ? deposit.description() : merchant;
        String tidy =
                name == null
                        ? ""
                        : cut(name.replaceAll("[\\p{Cntrl}\\s]+", " ").strip(), MAX_NAME_LENGTH);
        return tidy.isEmpty() ? cut(key, MAX_NAME_LENGTH) : tidy;
    }

    private static String cut(String value, int max) {
        String text = value.strip();
        return text.length() <= max ? text : text.substring(0, max).strip();
    }
}
