package com.rankedfinance.categories;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.categories.TransferMatcher.Candidate;
import com.rankedfinance.categories.TransferMatcher.Pair;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class TransferMatcherTest {

    static final UUID CHECKING = UUID.randomUUID();
    static final UUID SAVINGS = UUID.randomUUID();
    static final LocalDate DAY = LocalDate.of(2026, 11, 10);

    private Candidate tx(UUID account, int dayOffset, String amount, String key) {
        CategoryKind kind =
                key.startsWith("transfer.") ? CategoryKind.TRANSFER : CategoryKind.SPENDING;
        return new Candidate(
                UUID.randomUUID(),
                account,
                DAY.plusDays(dayOffset),
                new BigDecimal(amount),
                kind,
                key);
    }

    private Candidate uncategorized(UUID account, int dayOffset, String amount) {
        return new Candidate(
                UUID.randomUUID(),
                account,
                DAY.plusDays(dayOffset),
                new BigDecimal(amount),
                CategoryKind.SPENDING,
                Category.UNCATEGORIZED_KEY);
    }

    @Test
    void exactOppositeAmountsWithinFiveDaysMatch() {
        Candidate out = uncategorized(CHECKING, 0, "-500.00");
        Candidate in = uncategorized(SAVINGS, 5, "500.00");

        assertThat(TransferMatcher.match(List.of(out), List.of(in)))
                .containsExactly(new Pair(out.id(), in.id()));
    }

    @Test
    void sixDaysApartDontMatch() {
        Candidate out = uncategorized(CHECKING, 0, "-500.00");
        Candidate in = uncategorized(SAVINGS, 6, "500.00");

        assertThat(TransferMatcher.match(List.of(out), List.of(in))).isEmpty();
    }

    @Test
    void sameAccountNeverMatches() {
        Candidate out = uncategorized(CHECKING, 0, "-500.00");
        Candidate in = uncategorized(CHECKING, 1, "500.00");

        assertThat(TransferMatcher.match(List.of(out), List.of(in))).isEmpty();
    }

    @Test
    void oneCentOffNeverMatches() {
        Candidate out = uncategorized(CHECKING, 0, "-500.00");
        Candidate in = uncategorized(SAVINGS, 1, "500.01");

        assertThat(TransferMatcher.match(List.of(out), List.of(in))).isEmpty();
    }

    @Test
    void ordinarySpendingIsNeverProposed() {
        Candidate groceries = tx(CHECKING, 0, "-50.00", "food.groceries");
        Candidate other = uncategorized(SAVINGS, 0, "50.00");

        assertThat(TransferMatcher.match(List.of(groceries), List.of(other, groceries))).isEmpty();
        assertThat(TransferMatcher.match(List.of(other), List.of(groceries))).isEmpty();
    }

    @Test
    void loanPaymentBillsAndTransferKindsAreEligible() {
        Candidate mortgage = tx(CHECKING, 0, "-900.00", "housing.mortgage");
        Candidate received = tx(SAVINGS, 1, "900.00", "transfer.payment_received");

        assertThat(TransferMatcher.match(List.of(mortgage), List.of(received)))
                .containsExactly(new Pair(mortgage.id(), received.id()));
    }

    // A Zelle or Venmo payment to your own account elsewhere is still offered as a transfer.
    @Test
    void paymentsToPeopleAreEligible() {
        Candidate zelle = tx(CHECKING, 0, "-300.00", "cash.people");
        Candidate in = uncategorized(SAVINGS, 1, "300.00");

        assertThat(TransferMatcher.match(List.of(zelle), List.of(in)))
                .containsExactly(new Pair(zelle.id(), in.id()));
    }

    @Test
    void cashWithdrawalsAreNeverProposed() {
        Candidate atm = tx(CHECKING, 0, "-200.00", "cash.atm");
        Candidate in = uncategorized(SAVINGS, 1, "200.00");

        assertThat(TransferMatcher.match(List.of(atm), List.of(in))).isEmpty();
    }

    @Test
    void twoCandidatesAreBothProposedClosestFirst() {
        Candidate out = uncategorized(CHECKING, 0, "-500.00");
        Candidate far = uncategorized(SAVINGS, 4, "500.00");
        Candidate near = uncategorized(SAVINGS, 1, "500.00");

        assertThat(TransferMatcher.match(List.of(out), List.of(far, near)))
                .containsExactly(new Pair(out.id(), near.id()), new Pair(out.id(), far.id()));
    }

    @Test
    void aPairInsideChangedAndNearbyIsProposedOnce() {
        Candidate out = uncategorized(CHECKING, 0, "-500.00");
        Candidate in = uncategorized(SAVINGS, 0, "500.00");

        assertThat(TransferMatcher.match(List.of(out, in), List.of(out, in)))
                .containsExactly(new Pair(out.id(), in.id()));
    }

    @Test
    void thousandsOfRowsMatchQuickly() {
        List<Candidate> rows = new java.util.ArrayList<>();
        for (int i = 0; i < 5_000; i++) {
            // Distinct amounts, so exactly one pair per i; the accounts alternate.
            String cents = "%d.%02d".formatted(10 + i / 100, i % 100);
            rows.add(uncategorized(CHECKING, i % 3, "-" + cents));
            rows.add(uncategorized(SAVINGS, i % 3, cents));
        }

        long start = System.nanoTime();
        List<Pair> pairs = TransferMatcher.match(rows, rows);
        long millis = (System.nanoTime() - start) / 1_000_000;

        assertThat(pairs).hasSize(5_000);
        assertThat(millis).isLessThan(2_000);
    }

    @Test
    void amountsMatchWhateverTheirScale() {
        Candidate out = uncategorized(CHECKING, 0, "-500.0");
        Candidate in = uncategorized(SAVINGS, 0, "500.00");

        assertThat(TransferMatcher.match(List.of(out), List.of(in)))
                .containsExactly(new Pair(out.id(), in.id()));
    }
}
