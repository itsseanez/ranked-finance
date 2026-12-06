package com.rankedfinance.sync;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountBuilder;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountSource;
import com.rankedfinance.accounts.LinkedAccountUpdate;
import com.rankedfinance.accounts.UpdateReminder;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class LinkedAccountPlannerTest {

    static final LocalDate TODAY = LocalDate.of(2026, 12, 5);
    static final String BANK = "Test Bank";

    static ProviderAccount incoming(String id, String currency) {
        return new ProviderAccount(
                id,
                "Plaid Checking",
                "depository",
                "checking",
                AccountKind.CASH,
                true,
                "0000",
                currency,
                new BigDecimal("110.00"),
                null,
                null,
                null,
                null,
                null);
    }

    static ProviderAccount card(String id, BigDecimal apr) {
        return new ProviderAccount(
                id,
                "Plaid Card",
                "credit",
                "credit card",
                AccountKind.DEBT,
                true,
                "3333",
                "USD",
                new BigDecimal("410.00"),
                apr,
                new BigDecimal("25.00"),
                new BigDecimal("400.00"),
                new BigDecimal("50.00"),
                new BigDecimal("4.10"));
    }

    /** A linked account already on the connection. */
    static Account linked(
            String providerAccountId,
            String name,
            AccountKind kind,
            BigDecimal apr,
            LocalDate closedOn,
            boolean closedByProvider,
            boolean kindSetByOwner) {
        return new Account(
                UUID.randomUUID(),
                AccountSource.PROVIDER,
                name,
                BANK,
                "0000",
                kind,
                "USD",
                apr,
                null,
                UpdateReminder.NEVER,
                false,
                closedOn,
                new BigDecimal("100.00"),
                TODAY.minusDays(1),
                2,
                UUID.randomUUID(),
                "active",
                providerAccountId,
                true,
                kindSetByOwner,
                closedByProvider,
                null,
                null);
    }

    static Account linked(String providerAccountId) {
        return linked(providerAccountId, "My Checking", AccountKind.CASH, null, null, false, false);
    }

    static AccountPlan plan(
            List<Account> onConnection, List<ProviderAccount> incoming, List<Account> manual) {
        return LinkedAccountPlanner.plan(onConnection, incoming, manual, BANK, "USD", TODAY);
    }

    @Test
    void newAccountIsInserted() {
        AccountPlan plan = plan(List.of(), List.of(incoming("acc-1", "USD")), List.of());

        assertThat(plan.inserts()).hasSize(1);
        assertThat(plan.inserts().getFirst().account().providerAccountId()).isEqualTo("acc-1");
        assertThat(plan.inserts().getFirst().possibleDuplicateOf()).isNull();
        assertThat(plan.updates()).isEmpty();
        assertThat(plan.closes()).isEmpty();
        assertThat(plan.reopens()).isEmpty();
        assertThat(plan.skipped()).isEmpty();
    }

    @Test
    void newAccountMatchingAManualOneIsHeldAsAPossibleDuplicate() {
        Account other = AccountBuilder.account().name("Savings").institution("Other Bank").build();
        Account manual =
                AccountBuilder.account().name("Checking").institution(BANK).mask("0000").build();

        AccountPlan plan =
                plan(List.of(), List.of(incoming("acc-1", "USD")), List.of(other, manual));

        assertThat(plan.inserts().getFirst().possibleDuplicateOf()).isEqualTo(manual.id());
    }

    @Test
    void accountInAnotherCurrencyIsSkipped() {
        AccountPlan plan =
                plan(
                        List.of(),
                        List.of(incoming("acc-1", "USD"), incoming("acc-2", "CAD")),
                        List.of());

        assertThat(plan.inserts())
                .extracting(i -> i.account().providerAccountId())
                .containsExactly("acc-1");
        assertThat(plan.skipped())
                .containsExactly(new AccountPlan.Skipped("Plaid Checking", "CAD"));
    }

    @Test
    void missingAccountIsClosedByTheProviderToday() {
        Account open = linked("acc-1");
        Account alreadyClosed =
                linked("acc-2", "Old", AccountKind.CASH, null, TODAY.minusDays(9), false, false);

        AccountPlan plan = plan(List.of(open, alreadyClosed), List.of(), List.of());

        assertThat(plan.closes()).containsExactly(new AccountPlan.Close(open.id(), TODAY));
        assertThat(plan.updates()).isEmpty();
    }

    @Test
    void returningAccountIsReopened() {
        Account closedByProvider =
                linked(
                        "acc-1",
                        "My Checking",
                        AccountKind.CASH,
                        null,
                        TODAY.minusDays(3),
                        true,
                        false);
        Account closedByOwner =
                linked("acc-2", "Mine", AccountKind.CASH, null, TODAY.minusDays(3), false, false);

        AccountPlan plan =
                plan(
                        List.of(closedByProvider, closedByOwner),
                        List.of(incoming("acc-1", "USD"), incoming("acc-2", "USD")),
                        List.of());

        assertThat(plan.reopens()).containsExactly(closedByProvider.id());
        assertThat(plan.updates())
                .extracting(AccountPlan.Update::accountId)
                .containsExactlyInAnyOrder(closedByProvider.id(), closedByOwner.id());
    }

    @Test
    void ownerSetKindIsKept() {
        Account ownerSet =
                linked("acc-1", "Brokerage", AccountKind.INVESTMENT, null, null, false, true);
        Account guessed =
                linked("acc-2", "Other", AccountKind.INVESTMENT, null, null, false, false);
        ProviderAccount second = incoming("acc-2", "USD");

        AccountPlan plan =
                plan(
                        List.of(ownerSet, guessed),
                        List.of(incoming("acc-1", "USD"), second),
                        List.of());

        assertThat(updateFor(plan, ownerSet).change().kindOrNull()).isNull();
        assertThat(updateFor(plan, ownerSet).change().kindConfirmedOrNull()).isNull();
        assertThat(updateFor(plan, guessed).change().kindOrNull()).isEqualTo(AccountKind.CASH);
        assertThat(updateFor(plan, guessed).change().kindConfirmedOrNull()).isTrue();
    }

    @Test
    void plaidAprReplacesATypedApr() {
        Account existing =
                linked(
                        "card-1",
                        "Card",
                        AccountKind.DEBT,
                        new BigDecimal("19.990"),
                        null,
                        false,
                        false);

        AccountPlan plan =
                plan(
                        List.of(existing),
                        List.of(card("card-1", new BigDecimal("24.240"))),
                        List.of());

        AccountPlan.Update update = updateFor(plan, existing);
        assertThat(update.change().aprOrNull()).isEqualByComparingTo("24.240");
        assertThat(update.change().minimumPaymentOrNull()).isEqualByComparingTo("25.00");
        assertThat(update.change().lastStatementBalanceOrNull()).isEqualByComparingTo("400.00");
        assertThat(update.change().lastPaymentAmountOrNull()).isEqualByComparingTo("50.00");
        assertThat(update.change().lastStatementInterestOrNull()).isEqualByComparingTo("4.10");
        assertThat(update.change().mask()).isEqualTo("3333");
        assertThat(update.change().rawType()).isEqualTo("credit");
        assertThat(update.change().rawSubtype()).isEqualTo("credit card");
        assertThat(update.balance()).isEqualByComparingTo("410.00");
    }

    @Test
    void missingPlaidAprKeepsTheTypedApr() {
        Account existing =
                linked(
                        "card-1",
                        "Card",
                        AccountKind.DEBT,
                        new BigDecimal("19.990"),
                        null,
                        false,
                        false);

        AccountPlan plan = plan(List.of(existing), List.of(card("card-1", null)), List.of());

        // Null leaves the column as it is (LinkedAccountUpdate).
        assertThat(updateFor(plan, existing).change().aprOrNull()).isNull();
    }

    @Test
    void nameIsNeverOverwritten() {
        Account existing = linked("acc-1");

        AccountPlan plan = plan(List.of(existing), List.of(incoming("acc-1", "USD")), List.of());

        // An update carries no name at all, so the owner's "My Checking" stays.
        assertThat(plan.updates()).hasSize(1);
        assertThat(plan.inserts()).isEmpty();
        assertThat(AccountPlan.Update.class.getRecordComponents())
                .noneMatch(c -> c.getName().toLowerCase().contains("name"));
        assertThat(Arrays.stream(LinkedAccountUpdate.class.getRecordComponents()))
                .noneMatch(c -> c.getName().toLowerCase().contains("name"));
    }

    private static AccountPlan.Update updateFor(AccountPlan plan, Account account) {
        return plan.updates().stream()
                .filter(u -> u.accountId().equals(account.id()))
                .findFirst()
                .orElseThrow();
    }
}
