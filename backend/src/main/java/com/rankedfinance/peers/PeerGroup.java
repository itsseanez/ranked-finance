package com.rankedfinance.peers;

/**
 * One survey group, as {@code peer_benchmarks} keys it.
 *
 * @param ageBand {@code under_35}, {@code 35_44}, {@code 45_54}, {@code 55_64}, {@code 65_74},
 *     {@code 75_plus}, or {@code all}
 * @param householdType {@code couple}, {@code single_male}, {@code single_female}, {@code single}
 *     (both sexes), or {@code all}
 * @param unit {@code household}, or {@code person} for an adult living with their parents
 */
public record PeerGroup(String ageBand, String householdType, String unit) {

    public static final String ALL = "all";
    public static final String HOUSEHOLD = "household";
    public static final String PERSON = "person";

    /** All U.S. households: the last fallback, and the group of an empty About you. */
    public static final PeerGroup ALL_HOUSEHOLDS = new PeerGroup(ALL, ALL, HOUSEHOLD);
}
