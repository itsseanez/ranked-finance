package com.rankedfinance.accounts;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
import org.junit.jupiter.api.Test;

class AccountGroupsTest {

    @Test
    void cardDebtIsCreditCards() {
        assertThat(AccountGroups.of(AccountKind.DEBT, DebtType.CARD)).isEqualTo("credit_cards");
    }

    @Test
    void otherDebtIsLoans() {
        assertThat(AccountGroups.of(AccountKind.DEBT, DebtType.MORTGAGE)).isEqualTo("loans");
    }

    @Test
    void debtWithNoTypeIsLoans() {
        assertThat(AccountGroups.of(AccountKind.DEBT, null)).isEqualTo("loans");
    }

    @Test
    void nonDebtIgnoresDebtType() {
        assertThat(AccountGroups.of(AccountKind.CASH, null)).isEqualTo("cash");
        assertThat(AccountGroups.of(AccountKind.RETIREMENT, null)).isEqualTo("investments");
        assertThat(AccountGroups.of(AccountKind.OTHER_ASSET, null)).isEqualTo("property");
    }

    @Test
    void keysInOrder() {
        assertThat(AccountGroups.KEYS)
                .isEqualTo(List.of("cash", "investments", "credit_cards", "loans", "property"));
    }
}
