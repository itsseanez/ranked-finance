package com.rankedfinance.categories;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * Finds likely transfers between a user's own accounts: an outflow and an inflow of exactly the
 * same amount, in different accounts, within five days. Pure: rows go in, pairs come out. A pair is
 * only a suggestion; the owner confirms it.
 */
public final class TransferMatcher {

    static final int MAX_DAYS_APART = 5;

    /** Categories whose payments to a lender are spending even when matched to a transfer. */
    static final Set<String> LOAN_PAYMENT_KEYS =
            Set.of(
                    "housing.mortgage",
                    "transport.car_payment",
                    "debt.student_loan",
                    "debt.personal_loan");

    /**
     * Payments to people, which are spending unless they turn out to be a move to your own account
     * elsewhere, so they are still offered as transfers.
     */
    static final String PEOPLE_KEY = "cash.people";

    public record Candidate(
            UUID id,
            UUID accountId,
            LocalDate date,
            BigDecimal amount,
            CategoryKind kind,
            String categoryKey) {}

    public record Pair(UUID outId, UUID inId) {}

    private TransferMatcher() {}

    /**
     * Pairs each changed row with rows in {@code nearby} (which may include the changed rows),
     * closest dates first. A row can appear in several pairs; the owner picks one.
     */
    public static List<Pair> match(List<Candidate> changed, List<Candidate> nearby) {
        record Scored(Pair pair, long distance) {}
        // Only rows with the same amount (ignoring sign) can pair, so group by that and compare
        // within a group instead of every row against every row.
        Map<BigDecimal, List<Candidate>> byAmount = new HashMap<>();
        for (Candidate b : nearby) {
            if (eligible(b)) {
                byAmount.computeIfAbsent(key(b), k -> new ArrayList<>()).add(b);
            }
        }
        Set<Pair> seen = new LinkedHashSet<>();
        List<Scored> found = new ArrayList<>();
        for (Candidate a : changed) {
            if (!eligible(a)) {
                continue;
            }
            for (Candidate b : byAmount.getOrDefault(key(a), List.of())) {
                Candidate out = a.amount().signum() < 0 ? a : b;
                Candidate in = out == a ? b : a;
                if (!isPair(out, in)) {
                    continue;
                }
                Pair pair = new Pair(out.id(), in.id());
                if (seen.add(pair)) {
                    found.add(
                            new Scored(
                                    pair,
                                    Math.abs(ChronoUnit.DAYS.between(out.date(), in.date()))));
                }
            }
        }
        // List.sort is stable, so equal distances keep the order they were found in.
        found.sort(Comparator.comparingLong(Scored::distance));
        return found.stream().map(Scored::pair).toList();
    }

    // stripTrailingZeros makes 500.0 and 500.00 the same key (BigDecimal equals compares scale).
    private static BigDecimal key(Candidate c) {
        return c.amount().abs().stripTrailingZeros();
    }

    /** Whether {@code out} and {@code in} are the two halves of one transfer. */
    static boolean isPair(Candidate out, Candidate in) {
        return out.amount().signum() < 0
                && out.amount().compareTo(in.amount().negate()) == 0
                && !out.accountId().equals(in.accountId())
                && Math.abs(ChronoUnit.DAYS.between(out.date(), in.date())) <= MAX_DAYS_APART
                && eligible(out)
                && eligible(in);
    }

    static boolean eligible(Candidate c) {
        return c.kind() == CategoryKind.TRANSFER
                || LOAN_PAYMENT_KEYS.contains(c.categoryKey())
                || PEOPLE_KEY.equals(c.categoryKey())
                || Category.UNCATEGORIZED_KEY.equals(c.categoryKey());
    }
}
