package com.rankedfinance.categories;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class ProviderCategoryMapTest {

    private final ProviderCategoryMap map = ProviderCategoryMap.load();

    @Test
    void detailedOverrideWins() {
        assertThat(map.categoryKey("plaid", "FOOD_AND_DRINK/FOOD_AND_DRINK_GROCERIES", false))
                .contains("food.groceries");
    }

    @Test
    void unknownDetailedFallsBackToPrimary() {
        assertThat(map.categoryKey("plaid", "FOOD_AND_DRINK/FOOD_AND_DRINK_NEW_THING", false))
                .contains("food.restaurants");
    }

    @Test
    void unknownPrimaryIsEmpty() {
        assertThat(map.categoryKey("plaid", "MARTIAN/MARTIAN_FOOD", false)).isEmpty();
        assertThat(map.categoryKey("other", "FOOD_AND_DRINK/FOOD_AND_DRINK_COFFEE", false))
                .isEmpty();
        assertThat(map.categoryKey("plaid", null, false)).isEmpty();
    }

    @Test
    void cardPaymentIsATransfer() {
        assertThat(
                        map.categoryKey(
                                "plaid", "LOAN_PAYMENTS/LOAN_PAYMENTS_CREDIT_CARD_PAYMENT", false))
                .contains("transfer.card_payment");
    }

    @Test
    void mortgagePaymentIsHousing() {
        assertThat(map.categoryKey("plaid", "LOAN_PAYMENTS/LOAN_PAYMENTS_MORTGAGE_PAYMENT", false))
                .contains("housing.mortgage");
    }

    @Test
    void paymentArrivingOnADebtAccountIsNotSpending() {
        assertThat(map.categoryKey("plaid", "LOAN_PAYMENTS/LOAN_PAYMENTS_MORTGAGE_PAYMENT", true))
                .contains("transfer.payment_received");
        assertThat(map.categoryKey("plaid", "TRANSFER_IN/TRANSFER_IN_ACCOUNT_TRANSFER", true))
                .contains("transfer.payment_received");
    }

    @Test
    void atmWithdrawalIsCashSpending() {
        assertThat(map.categoryKey("plaid", "TRANSFER_OUT/TRANSFER_OUT_WITHDRAWAL", false))
                .contains("cash.atm");
    }

    // Plaid uses this one for moves to your own accounts at other banks too, so it stays a
    // transfer; payments to people are caught by the starter rules (Venmo, Zelle, Cash App).
    @Test
    void generalAccountTransferStaysATransfer() {
        assertThat(map.categoryKey("plaid", "TRANSFER_OUT/TRANSFER_OUT_ACCOUNT_TRANSFER", false))
                .contains("transfer.between_accounts");
    }
}
