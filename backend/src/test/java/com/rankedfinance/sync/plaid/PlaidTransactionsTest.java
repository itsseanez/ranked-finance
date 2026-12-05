package com.rankedfinance.sync.plaid;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.sync.ProviderTransaction;
import java.math.BigDecimal;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;

class PlaidTransactionsTest {

    private static PlaidJson.Transaction plaid(String amount, String pendingId, String primary) {
        return new PlaidJson.Transaction(
                "tx1",
                "acct1",
                new BigDecimal(amount),
                "USD",
                null,
                LocalDate.of(2026, 12, 5),
                LocalDate.of(2026, 12, 4),
                false,
                pendingId,
                "UBER 063015",
                "Uber",
                primary == null
                        ? null
                        : new PlaidJson.PersonalFinanceCategory(primary, primary + "_TAXIS"));
    }

    @Test
    void purchaseBecomesNegative() {
        ProviderTransaction tx = PlaidTransactions.toProvider(plaid("12.202726", null, null));
        assertThat(tx.amount()).isEqualTo(new BigDecimal("-12.20"));
    }

    @Test
    void depositBecomesPositive() {
        ProviderTransaction tx = PlaidTransactions.toProvider(plaid("-500", null, null));
        assertThat(tx.amount()).isEqualTo(new BigDecimal("500.00"));
    }

    @Test
    void postedCarriesThePendingIdItReplaces() {
        ProviderTransaction tx = PlaidTransactions.toProvider(plaid("5", "pend1", null));
        assertThat(tx.replacesPendingId()).isEqualTo("pend1");
    }

    @Test
    void categoryIsPrimarySlashDetailed() {
        ProviderTransaction tx = PlaidTransactions.toProvider(plaid("5", null, "TRANSPORTATION"));
        assertThat(tx.providerCategory()).isEqualTo("TRANSPORTATION/TRANSPORTATION_TAXIS");
        assertThat(PlaidTransactions.toProvider(plaid("5", null, null)).providerCategory())
                .isNull();
    }

    @Test
    void datesStayLocalDates() {
        ProviderTransaction tx = PlaidTransactions.toProvider(plaid("5", null, null));
        assertThat(tx.date()).isEqualTo(LocalDate.of(2026, 12, 5));
        assertThat(tx.authorizedDate()).isEqualTo(LocalDate.of(2026, 12, 4));
    }

    @Test
    void namesAndCurrencyCarryOver() {
        ProviderTransaction tx = PlaidTransactions.toProvider(plaid("5", null, null));
        assertThat(tx.description()).isEqualTo("UBER 063015");
        assertThat(tx.merchant()).isEqualTo("Uber");
        assertThat(tx.currency()).isEqualTo("USD");
    }

    @Test
    void unofficialCurrencyIsTheFallback() {
        var t = plaid("5", null, null);
        var crypto =
                new PlaidJson.Transaction(
                        t.transactionId(),
                        t.accountId(),
                        t.amount(),
                        null,
                        "BTC",
                        t.date(),
                        t.authorizedDate(),
                        false,
                        null,
                        t.name(),
                        null,
                        null);
        assertThat(PlaidTransactions.toProvider(crypto).currency()).isEqualTo("BTC");
    }
}
