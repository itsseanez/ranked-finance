package com.rankedfinance.accounts;

import static com.rankedfinance.accounts.AccountBuilder.account;
import static org.assertj.core.api.Assertions.assertThat;

import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

class DuplicateAccountMatcherTest {
    @Test
    void sameNameAndKindMatches() {
        Account existing = account().name("Checking").build();
        assertThat(
                        DuplicateAccountMatcher.matches(
                                account().name("Checking").build(), List.of(existing)))
                .containsExactly(existing);
    }

    @Test
    void nameIgnoresCaseAndSpaces() {
        Account existing = account().name("fidelity roth").build();
        assertThat(
                        DuplicateAccountMatcher.matches(
                                account().name(" Fidelity  Roth ").build(), List.of(existing)))
                .containsExactly(existing);
    }

    @Test
    void differentKindNeverMatches() {
        Account existing = account().kind(AccountKind.CASH).build();
        assertThat(
                        DuplicateAccountMatcher.matches(
                                account().kind(AccountKind.DEBT).build(), List.of(existing)))
                .isEmpty();
    }

    @Test
    void closedAccountsNeverMatch() {
        Account closed = account().closedOn(LocalDate.of(2026, 1, 1)).build();
        assertThat(DuplicateAccountMatcher.matches(account().build(), List.of(closed))).isEmpty();
    }

    @Test
    void institutionAndMaskMatch() {
        Account existing =
                account()
                        .source(AccountSource.PROVIDER)
                        .name("Everyday")
                        .institution("Chase")
                        .mask("1234")
                        .build();
        Account candidate =
                account().name("Totally Different").institution(" chase ").mask("1234").build();
        assertThat(DuplicateAccountMatcher.matches(candidate, List.of(existing)))
                .containsExactly(existing);
    }

    @Test
    void sameMaskAtAnotherInstitutionDoesNotMatch() {
        Account existing = account().name("Everyday").institution("Chase").mask("1234").build();
        Account candidate = account().name("Savings").institution("Ally").mask("1234").build();
        assertThat(DuplicateAccountMatcher.matches(candidate, List.of(existing))).isEmpty();
    }

    private static AccountBuilder linked() {
        return account().source(AccountSource.PROVIDER);
    }

    @Test
    void linkedMatchesManualByInstitutionAndMask() {
        Account manual = account().institution("Chase").mask("1234").build();
        Account candidate =
                linked().name("Plaid Checking").institution("chase").mask("1234").build();
        assertThat(DuplicateAccountMatcher.matches(candidate, List.of(manual)))
                .containsExactly(manual);
    }

    @Test
    void linkedMatchesManualAtTheSameInstitutionWhenAMaskIsMissing() {
        Account manualWithoutMask = account().institution("Chase").build();
        Account manualWithMask = account().institution("Chase").mask("1234").build();
        Account linkedWithMask = linked().institution("Chase").mask("1234").build();
        Account linkedWithoutMask = linked().institution("Chase").build();
        assertThat(DuplicateAccountMatcher.matches(linkedWithMask, List.of(manualWithoutMask)))
                .containsExactly(manualWithoutMask);
        assertThat(DuplicateAccountMatcher.matches(linkedWithoutMask, List.of(manualWithMask)))
                .containsExactly(manualWithMask);
        assertThat(DuplicateAccountMatcher.matches(manualWithMask, List.of(linkedWithoutMask)))
                .containsExactly(linkedWithoutMask);
    }

    @Test
    void linkedWithADifferentMaskDoesNotMatch() {
        Account manual = account().institution("Chase").mask("1234").build();
        Account candidate = linked().institution("Chase").mask("9999").build();
        assertThat(DuplicateAccountMatcher.matches(candidate, List.of(manual))).isEmpty();
    }

    @Test
    void linkedNeverMatchesManualAtAnotherInstitution() {
        Account manual = account().name("Checking").institution("Ally").build();
        Account candidate = linked().name("Checking").institution("Chase").build();
        assertThat(DuplicateAccountMatcher.matches(candidate, List.of(manual))).isEmpty();
        Account noInstitution = account().name("Checking").build();
        assertThat(
                        DuplicateAccountMatcher.matches(
                                linked().name("Checking").build(), List.of(noInstitution)))
                .isEmpty();
    }

    // Merging would make later syncs write USD balances onto a CAD account.
    @Test
    void linkedNeverMatchesManualInAnotherCurrency() {
        Account manual = account().institution("Chase").mask("1234").currency("CAD").build();
        Account candidate = linked().institution("Chase").mask("1234").currency("USD").build();
        assertThat(DuplicateAccountMatcher.matches(candidate, List.of(manual))).isEmpty();
        assertThat(DuplicateAccountMatcher.matches(manual, List.of(candidate))).isEmpty();
    }

    @Test
    void linkedNeverMatchesLinked() {
        Account existing = linked().institution("Chase").mask("1234").build();
        Account candidate = linked().institution("Chase").mask("1234").build();
        assertThat(DuplicateAccountMatcher.matches(candidate, List.of(existing))).isEmpty();
    }
}
