package com.rankedfinance.accounts;

import static com.rankedfinance.accounts.AccountBuilder.account;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class AccountHealthTest {
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 28);
    private static final ConnectionFlags HEALTHY = new ConnectionFlags("active", false, false);

    private static AccountHealth summarize(List<Account> accounts) {
        return AccountHealth.summarize(accounts, List.of(), TODAY);
    }

    @Test
    void closedAccountsCountNowhere() {
        List<Account> accounts =
                List.of(account().closedOn(LocalDate.of(2026, 1, 1)).noSnapshot().build());
        assertThat(summarize(accounts)).isEqualTo(new AccountHealth(0, 0));
    }

    @Test
    void hiddenAccountsCountAsUpToDate() {
        List<Account> accounts = List.of(account().hidden().noSnapshot().build());
        assertThat(summarize(accounts)).isEqualTo(new AccountHealth(1, 0));
    }

    @Test
    void staleAccountsNeedAttention() {
        List<Account> accounts =
                List.of(
                        account().balanceAsOf(LocalDate.of(2026, 11, 20)).build(),
                        account().balanceAsOf(LocalDate.of(2026, 9, 1)).build());
        assertThat(summarize(accounts)).isEqualTo(new AccountHealth(1, 1));
    }

    @Test
    void brokenConnectionFlagsEvenWhenItsAccountsAreHidden() {
        List<Account> accounts = List.of(account().linked().hidden().build());
        List<ConnectionFlags> connections =
                List.of(
                        HEALTHY,
                        new ConnectionFlags("needs_reconnect", false, false),
                        new ConnectionFlags("revoked", false, false),
                        new ConnectionFlags("active", true, false),
                        new ConnectionFlags("active", false, true));

        assertThat(AccountHealth.summarize(accounts, connections, TODAY))
                .isEqualTo(new AccountHealth(1, 4));
    }

    @Test
    void unconfirmedKindNeedsAttention() {
        List<Account> accounts =
                List.of(account().linked().kindUnconfirmed().build(), account().linked().build());
        assertThat(summarize(accounts)).isEqualTo(new AccountHealth(1, 1));
    }

    @Test
    void debtWithoutAnAprNeedsAttention() {
        List<Account> accounts =
                List.of(
                        account().linked().kind(AccountKind.DEBT).build(),
                        account().linked().kind(AccountKind.DEBT).apr("19.99").build(),
                        account()
                                .linked()
                                .kind(AccountKind.DEBT)
                                .closedOn(LocalDate.of(2026, 1, 1))
                                .build());
        assertThat(summarize(accounts)).isEqualTo(new AccountHealth(1, 1));
    }

    @Test
    void possibleDuplicateNeedsAttentionEvenWhenHidden() {
        List<Account> accounts =
                List.of(account().linked().hidden().possibleDuplicateOf(UUID.randomUUID()).build());
        assertThat(summarize(accounts)).isEqualTo(new AccountHealth(0, 1));
    }

    @Test
    void accountWithTwoFlagsCountsOnce() {
        List<Account> accounts =
                List.of(
                        account()
                                .linked()
                                .kind(AccountKind.DEBT)
                                .kindUnconfirmed()
                                .possibleDuplicateOf(UUID.randomUUID())
                                .build());
        assertThat(summarize(accounts)).isEqualTo(new AccountHealth(0, 1));
    }
}
