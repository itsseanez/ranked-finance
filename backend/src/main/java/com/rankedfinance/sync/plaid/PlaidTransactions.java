package com.rankedfinance.sync.plaid;

import com.rankedfinance.sync.ProviderTransaction;

final class PlaidTransactions {

    private PlaidTransactions() {}

    /**
     * Plaid's sign is flipped here, once (ADR 0019): Plaid says a purchase is positive, we say
     * money in is positive.
     */
    static ProviderTransaction toProvider(PlaidJson.Transaction t) {
        String currency =
                t.isoCurrencyCode() != null ? t.isoCurrencyCode() : t.unofficialCurrencyCode();
        var category = t.personalFinanceCategory();
        return new ProviderTransaction(
                t.transactionId(),
                t.accountId(),
                t.date(),
                t.authorizedDate(),
                PlaidMoney.cents(t.amount().negate()),
                currency,
                t.pending(),
                t.pendingTransactionId(),
                t.name(),
                t.merchantName(),
                category == null ? null : category.primary() + "/" + category.detailed());
    }
}
