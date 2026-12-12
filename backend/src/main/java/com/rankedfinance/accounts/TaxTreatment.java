package com.rankedfinance.accounts;

import java.util.Locale;
import java.util.Set;

/**
 * How a retirement account is taxed when money comes out, stored as {@code pre_tax} or {@code roth}
 * (null in the column means "the default for the kind"). Pre-tax money owes income tax on
 * withdrawal, so Diamond through Legend count it at a discount; Roth money is already taxed.
 */
public final class TaxTreatment {

    public static final String PRE_TAX = "pre_tax";
    public static final String ROTH = "roth";

    private static final Set<String> PRE_TAX_SUBTYPES =
            Set.of(
                    "401k",
                    "403b",
                    "457b",
                    "ira",
                    "sep ira",
                    "simple ira",
                    "keogh",
                    "pension",
                    "profit sharing plan",
                    "thrift savings plan");

    private TaxTreatment() {}

    /**
     * The one mapping from a provider's account subtype to a tax treatment. Uses no provider class,
     * so it works for any provider that fills raw_subtype. Anything unrecognized, or no subtype at
     * all, is null: the default applies.
     */
    public static String fromSubtype(String rawSubtype) {
        if (rawSubtype == null) {
            return null;
        }
        String subtype = rawSubtype.toLowerCase(Locale.ROOT);
        if (subtype.contains("roth")) {
            return ROTH;
        }
        return PRE_TAX_SUBTYPES.contains(subtype) ? PRE_TAX : null;
    }

    /**
     * What the account is treated as: the stored value, else pre-tax for a retirement account, and
     * null for every other kind (which counts in full and ignores the column).
     */
    public static String effective(AccountKind kind, String stored) {
        if (kind != AccountKind.RETIREMENT) {
            return null;
        }
        return stored == null ? PRE_TAX : stored;
    }
}
