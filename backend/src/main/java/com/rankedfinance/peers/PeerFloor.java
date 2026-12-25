package com.rankedfinance.peers;

import java.util.List;
import java.util.Optional;
import java.util.function.Function;

/**
 * The survey-size floor: a figure resting on fewer than {@link #MIN_HOUSEHOLDS} survey households
 * isn't shown, and the next wider group in the chain is tried instead. Pure: the chain and a lookup
 * go in, the first group with a supported figure comes out.
 */
final class PeerFloor {

    /** The fewest unweighted survey households a figure may rest on. */
    static final int MIN_HOUSEHOLDS = 5;

    private PeerFloor() {}

    /** True when the count is at least {@link #MIN_HOUSEHOLDS}; null (a legacy row) counts. */
    static boolean supported(Integer households) {
        return households == null || households >= MIN_HOUSEHOLDS;
    }

    /**
     * The first group in the chain whose lookup finds a supported figure; empty when none does.
     *
     * @param supportedIn the figure a group has, already limited to its supported part
     */
    static <T> Optional<Picked<T>> firstSupported(
            List<PeerGroup> chain, Function<PeerGroup, Optional<T>> supportedIn) {
        for (int i = 0; i < chain.size(); i++) {
            PeerGroup group = chain.get(i);
            Optional<T> found = supportedIn.apply(group);
            if (found.isPresent()) {
                return Optional.of(new Picked<>(group, found.get(), i > 0));
            }
        }
        return Optional.empty();
    }

    /**
     * A figure and the group it came from.
     *
     * @param fellBack true when the group isn't the first in the chain
     */
    record Picked<T>(PeerGroup group, T value, boolean fellBack) {}
}
