package com.rankedfinance.sync.plaid;

import java.util.regex.Pattern;

final class PlaidMasks {

    private static final Pattern VALID = Pattern.compile("^[A-Za-z0-9]{1,4}$");

    private PlaidMasks() {}

    /** The mask if it is 1 to 4 letters or digits, otherwise null (never fail a sync over it). */
    static String normalize(String mask) {
        return mask != null && VALID.matcher(mask).matches() ? mask : null;
    }
}
