package com.rankedfinance.categories;

import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/** Turns a merchant name or bank description into a stable key that rules match against. */
public final class MerchantKey {

    private static final List<String> PREFIXES =
            List.of("SQ *", "TST*", "POS ", "PAYPAL *", "DEBIT CARD PURCHASE ");
    private static final Pattern STORE_NUMBER = Pattern.compile("#\\d+|\\d{3,}");
    private static final Pattern NOT_KEY_CHARACTER = Pattern.compile("[^\\p{L}\\p{Nd}&-]");
    private static final Pattern SPACES = Pattern.compile(" +");

    private MerchantKey() {}

    public static String of(String merchantOrNull, String description) {
        String source =
                merchantOrNull != null && !merchantOrNull.isBlank() ? merchantOrNull : description;
        if (source == null) {
            return "";
        }
        String key = source.strip().toUpperCase(Locale.ROOT);
        for (String prefix : PREFIXES) {
            if (key.startsWith(prefix)) {
                key = key.substring(prefix.length());
                break;
            }
        }
        key = STORE_NUMBER.matcher(key).replaceAll("");
        key = NOT_KEY_CHARACTER.matcher(key).replaceAll(" ");
        return SPACES.matcher(key).replaceAll(" ").strip();
    }
}
