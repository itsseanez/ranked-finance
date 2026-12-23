package com.rankedfinance.sync;

import java.util.List;
import java.util.UUID;

/**
 * Published after a sync saved transactions whose provider supplied a merchant logo, so another
 * feature can fetch the images for the household whose rows they came with. Carries one entry per
 * saved row, so a merchant can repeat.
 */
public record MerchantLogosOffered(UUID householdId, List<OfferedLogo> logos) {

    public MerchantLogosOffered {
        logos = List.copyOf(logos);
    }

    /** A logo URL with the names of the transaction it came with (either name may be null). */
    public record OfferedLogo(String merchant, String description, String url) {}
}
