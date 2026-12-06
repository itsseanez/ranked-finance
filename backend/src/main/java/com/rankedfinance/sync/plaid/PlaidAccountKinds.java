package com.rankedfinance.sync.plaid;

import com.rankedfinance.accounts.AccountKind;
import java.util.Locale;
import java.util.Set;

final class PlaidAccountKinds {

    /** {@code confirmed} is false when we guessed, so the owner should check it. */
    record MappedKind(AccountKind kind, boolean confirmed) {}

    private static final Set<String> INVESTMENT =
            Set.of("brokerage", "non-taxable brokerage account", "tfsa", "stock plan");

    private static final Set<String> RETIREMENT =
            Set.of(
                    "401a",
                    "401k",
                    "403b",
                    "457b",
                    "ira",
                    "roth",
                    "roth 401k",
                    "sep ira",
                    "simple ira",
                    "sarsep",
                    "keogh",
                    "pension",
                    "profit sharing plan",
                    "retirement",
                    "rrsp",
                    "rrif",
                    "lira",
                    "lrif",
                    "lrsp",
                    "lif",
                    "prif",
                    "rlif",
                    "rdsp",
                    "sipp",
                    "thrift savings plan");

    private PlaidAccountKinds() {}

    static MappedKind map(String type, String subtype) {
        String t = type == null ? "" : type.toLowerCase(Locale.ROOT);
        String s = subtype == null ? "" : subtype.toLowerCase(Locale.ROOT);
        switch (t) {
            case "depository":
                return new MappedKind(s.equals("hsa") ? AccountKind.HSA : AccountKind.CASH, true);
            case "credit", "loan":
                return new MappedKind(AccountKind.DEBT, true);
            case "investment":
                if (s.equals("hsa")) {
                    return new MappedKind(AccountKind.HSA, true);
                }
                if (s.equals("crypto exchange")) {
                    return new MappedKind(AccountKind.CRYPTO, true);
                }
                if (INVESTMENT.contains(s)) {
                    return new MappedKind(AccountKind.INVESTMENT, true);
                }
                if (RETIREMENT.contains(s)) {
                    return new MappedKind(AccountKind.RETIREMENT, true);
                }
                break;
            default:
                break;
        }
        return new MappedKind(AccountKind.RETIREMENT, false);
    }
}
