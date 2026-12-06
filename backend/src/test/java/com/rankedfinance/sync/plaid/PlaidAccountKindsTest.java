package com.rankedfinance.sync.plaid;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.accounts.AccountKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class PlaidAccountKindsTest {

    @ParameterizedTest
    @CsvSource({
        "depository, checking, CASH, true",
        "depository, savings, CASH, true",
        "depository, money market, CASH, true",
        "depository, cash management, CASH, true",
        "depository, cd, CASH, true",
        "depository, hsa, HSA, true",
        "depository, prepaid, CASH, true",
        "investment, brokerage, INVESTMENT, true",
        "investment, non-taxable brokerage account, INVESTMENT, true",
        "investment, tfsa, INVESTMENT, true",
        "investment, stock plan, INVESTMENT, true",
        "investment, 401a, RETIREMENT, true",
        "investment, 401k, RETIREMENT, true",
        "investment, 403B, RETIREMENT, true",
        "investment, 457b, RETIREMENT, true",
        "investment, ira, RETIREMENT, true",
        "investment, roth, RETIREMENT, true",
        "investment, roth 401k, RETIREMENT, true",
        "investment, sep ira, RETIREMENT, true",
        "investment, simple ira, RETIREMENT, true",
        "investment, sarsep, RETIREMENT, true",
        "investment, keogh, RETIREMENT, true",
        "investment, pension, RETIREMENT, true",
        "investment, profit sharing plan, RETIREMENT, true",
        "investment, retirement, RETIREMENT, true",
        "investment, rrsp, RETIREMENT, true",
        "investment, rrif, RETIREMENT, true",
        "investment, lira, RETIREMENT, true",
        "investment, lrif, RETIREMENT, true",
        "investment, lrsp, RETIREMENT, true",
        "investment, lif, RETIREMENT, true",
        "investment, prif, RETIREMENT, true",
        "investment, rlif, RETIREMENT, true",
        "investment, rdsp, RETIREMENT, true",
        "investment, sipp, RETIREMENT, true",
        "investment, thrift savings plan, RETIREMENT, true",
        "investment, crypto exchange, CRYPTO, true",
        "investment, hsa, HSA, true",
        "credit, credit card, DEBT, true",
        "loan, mortgage, DEBT, true",
        "loan, student, DEBT, true"
    })
    void mapsTheTable(String type, String subtype, AccountKind kind, boolean confirmed) {
        var mapped = PlaidAccountKinds.map(type, subtype);
        assertThat(mapped.kind()).isEqualTo(kind);
        assertThat(mapped.confirmed()).isEqualTo(confirmed);
    }

    @Test
    void a529DefaultsToUnconfirmedRetirement() {
        var mapped = PlaidAccountKinds.map("investment", "529");
        assertThat(mapped.kind()).isEqualTo(AccountKind.RETIREMENT);
        assertThat(mapped.confirmed()).isFalse();
    }

    @Test
    void unknownTypeDefaultsToUnconfirmedRetirement() {
        var mapped = PlaidAccountKinds.map("other", "other");
        assertThat(mapped.kind()).isEqualTo(AccountKind.RETIREMENT);
        assertThat(mapped.confirmed()).isFalse();
    }

    @Test
    void subtypeCaseIsIgnored() {
        var mapped = PlaidAccountKinds.map("Investment", "CRYPTO EXCHANGE");
        assertThat(mapped.kind()).isEqualTo(AccountKind.CRYPTO);
        assertThat(mapped.confirmed()).isTrue();
    }
}
