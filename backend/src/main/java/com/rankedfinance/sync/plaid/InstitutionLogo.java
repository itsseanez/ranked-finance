package com.rankedfinance.sync.plaid;

import java.util.Base64;

/** Turns Plaid's base64 logo into PNG bytes, or nothing when it isn't a usable PNG. */
final class InstitutionLogo {

    /** The same cap as the column: a logo is a small image, never a large upload. */
    static final int MAX_BYTES = 262_144;

    private static final byte[] PNG_SIGNATURE = {
        (byte) 0x89, 'P', 'N', 'G', '\r', '\n', 0x1A, '\n'
    };

    private InstitutionLogo() {}

    /**
     * Null for a missing, malformed, oversized, or non-PNG logo: the app shows a letter instead.
     */
    static byte[] decode(String base64) {
        if (base64 == null || base64.isBlank()) {
            return null;
        }
        byte[] bytes;
        try {
            bytes = Base64.getDecoder().decode(base64.strip());
        } catch (IllegalArgumentException e) {
            return null;
        }
        if (bytes.length < PNG_SIGNATURE.length || bytes.length > MAX_BYTES) {
            return null;
        }
        for (int i = 0; i < PNG_SIGNATURE.length; i++) {
            if (bytes[i] != PNG_SIGNATURE[i]) {
                return null;
            }
        }
        return bytes;
    }
}
