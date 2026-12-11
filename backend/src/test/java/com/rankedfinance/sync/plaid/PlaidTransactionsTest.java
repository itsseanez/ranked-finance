package com.rankedfinance.sync.plaid;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.sync.ProviderTransaction;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class PlaidTransactionsTest {

    private static PlaidJson.Transaction plaid(String amount, String pendingId, String primary) {
        return plaid(amount, pendingId, primary, null, null);
    }

    private static PlaidJson.Transaction plaid(
            String amount,
            String pendingId,
            String primary,
            String logoUrl,
            List<PlaidJson.Counterparty> counterparties) {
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
                        : new PlaidJson.PersonalFinanceCategory(primary, primary + "_TAXIS"),
                logoUrl,
                counterparties);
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
                        null,
                        null,
                        null);
        assertThat(PlaidTransactions.toProvider(crypto).currency()).isEqualTo("BTC");
    }

    @Test
    void usesTheTransactionLogo() {
        var t = plaid("5", null, null, "https://logo.example/t.png", null);
        assertThat(PlaidTransactions.toProvider(t).merchantLogoUrl())
                .isEqualTo("https://logo.example/t.png");
    }

    @Test
    void fallsBackToTheFirstCounterpartyLogo() {
        var t =
                plaid(
                        "5",
                        null,
                        null,
                        null,
                        List.of(
                                new PlaidJson.Counterparty("a", null),
                                new PlaidJson.Counterparty("b", "https://logo.example/b.png")));
        assertThat(PlaidTransactions.toProvider(t).merchantLogoUrl())
                .isEqualTo("https://logo.example/b.png");
    }

    @Test
    void noLogoIsNull() {
        assertThat(PlaidTransactions.toProvider(plaid("5", null, null)).merchantLogoUrl()).isNull();
    }
}
