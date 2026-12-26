package com.rankedfinance.peers;

import static com.rankedfinance.accounts.AccountBuilder.account;
import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.DebtType;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import org.junit.jupiter.api.Test;

/** The household's savings and assets today by SCF row (spec, Savings & assets vs peers). */
class PeerAssetsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 24);

    private static PeerAssets.Household assets(boolean ownsNoHome, Account... accounts) {
        return PeerAssets.household(List.of(accounts), "USD", TODAY, ownsNoHome);
    }

    private static BigDecimal money(String v) {
        return new BigDecimal(v);
    }

    @Test
    void kindsMapToRows() {
        PeerAssets.Household h =
                assets(
                        false,
                        account().kind(AccountKind.CASH).balance("4000.00").build(),
                        account().kind(AccountKind.CASH).balance("6000.00").build(),
                        account().kind(AccountKind.RETIREMENT).balance("85000.00").build(),
                        account().kind(AccountKind.INVESTMENT).balance("12000.00").build(),
                        account()
                                .kind(AccountKind.CASH)
                                .balance("9999.00")
                                .privateAccount()
                                .build(),
                        account().debt(DebtType.CARD).balance("500.00").build());

        assertThat(h.amounts())
                .containsOnlyKeys("cash", "retirement", "investments")
                .containsEntry("cash", money("10000.00"))
                .containsEntry("retirement", money("85000.00"))
                .containsEntry("investments", money("12000.00"));
        assertThat(h.notComparedKinds()).isEmpty();
    }

    @Test
    void rowsWithNoAccountsAreZero() {
        PeerAssets.Household h = assets(false);

        assertThat(h.amounts()).containsOnlyKeys("cash", "retirement", "investments");
        assertThat(h.amounts().values()).allSatisfy(v -> assertThat(v).isEqualByComparingTo("0"));
    }

    @Test
    void homeEquityIsResidenceMinusLinkedLoan() {
        Account loan = account().debt(DebtType.MORTGAGE).balance("320000.00").build();
        Account home =
                account()
                        .kind(AccountKind.PROPERTY)
                        .balance("450000.00")
                        .primaryResidence(true)
                        .linkedLoan(loan.id())
                        .build();

        PeerAssets.Household h = assets(false, loan, home);

        assertThat(h.amounts()).containsEntry("home_equity", money("130000.00"));
        assertThat(h.ownsHome()).isTrue();
        assertThat(h.notComparedKinds()).isEmpty();
    }

    @Test
    void underwaterHomeEquityIsNegative() {
        Account loan = account().debt(DebtType.MORTGAGE).balance("400000.00").build();
        Account home =
                account()
                        .kind(AccountKind.PROPERTY)
                        .balance("395000.00")
                        .primaryResidence(true)
                        .linkedLoan(loan.id())
                        .build();

        assertThat(assets(false, loan, home).amounts())
                .containsEntry("home_equity", money("-5000.00"));
    }

    @Test
    void uncountedLinkedLoanIsNotSubtracted() {
        Account loan =
                account()
                        .debt(DebtType.MORTGAGE)
                        .balance("320000.00")
                        .closedOn(TODAY.minusDays(3))
                        .build();
        Account home =
                account()
                        .kind(AccountKind.PROPERTY)
                        .balance("450000.00")
                        .primaryResidence(true)
                        .linkedLoan(loan.id())
                        .build();

        assertThat(assets(false, loan, home).amounts())
                .containsEntry("home_equity", money("450000.00"));
    }

    @Test
    void noResidenceFlaggedHasNoEquityAndUnknownOwnership() {
        PeerAssets.Household h =
                assets(false, account().kind(AccountKind.CASH).balance("100.00").build());

        assertThat(h.amounts()).doesNotContainKey("home_equity");
        assertThat(h.ownsHome()).isNull();
    }

    @Test
    void ownsNoHomeIsFalse() {
        PeerAssets.Household h =
                assets(true, account().kind(AccountKind.CASH).balance("100.00").build());

        assertThat(h.amounts()).doesNotContainKey("home_equity");
        assertThat(h.ownsHome()).isFalse();
    }

    @Test
    void hsaAndCryptoNamedNotCompared() {
        PeerAssets.Household h =
                assets(
                        false,
                        account().kind(AccountKind.CRYPTO).balance("2000.00").build(),
                        account().kind(AccountKind.HSA).balance("3000.00").build(),
                        account().kind(AccountKind.HSA).balance("1000.00").build(),
                        account()
                                .kind(AccountKind.PROPERTY)
                                .balance("300000.00")
                                .primaryResidence(false)
                                .build(),
                        account().kind(AccountKind.OTHER_ASSET).noSnapshot().build(),
                        account()
                                .kind(AccountKind.OTHER_ASSET)
                                .balance("8000.00")
                                .privateAccount()
                                .build());

        assertThat(h.notComparedKinds()).containsExactly("hsa", "crypto", "property");
        assertThat(h.amounts()).doesNotContainKey("home_equity");
        assertThat(h.ownsHome()).isNull();
    }
}
