package com.rankedfinance.user;

/**
 * A person's About you (spec, About you): what decides the household's comparison group when they
 * are its reference person. Visible only to its owner. Each field is null when not given.
 *
 * @param birthYear 1900 to this year
 * @param sex {@code male} or {@code female}; null is "prefer not to say"
 * @param livingSituation {@code alone}, {@code partner}, {@code parents}, or {@code other} (with
 *     roommates)
 */
public record AboutYou(Integer birthYear, String sex, String livingSituation) {

    /** Nothing filled in yet. */
    public static final AboutYou EMPTY = new AboutYou(null, null, null);
}
