package com.rankedfinance.peers;

import com.rankedfinance.peers.PeerRepository.DepthStep;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeMap;
import java.util.function.Function;

/**
 * The survey-size floor: a figure resting on fewer than {@link #MIN_HOUSEHOLDS} survey households
 * isn't shown, and the next wider group in the chain is tried instead. Pure: the chain and a lookup
 * go in, the first group with a supported figure comes out (per step for a depth curve).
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
        for (PeerGroup group : chain) {
            Optional<T> found = supportedIn.apply(group);
            if (found.isPresent()) {
                return Optional.of(new Picked<>(group, found.get()));
            }
        }
        return Optional.empty();
    }

    /**
     * A rank's depth steps, each from the first group in the chain with enough households at that
     * step, ascending with one per value. A step no group supports is left out. The walk stops once
     * every step is supported: the pipeline writes every step for each group it covers, so the
     * first group with any lists them all.
     *
     * @param stepsIn every step a group has, thin ones included; asked at most once per group
     */
    static List<Picked<DepthStep>> supportedSteps(
            List<PeerGroup> chain, Function<PeerGroup, List<DepthStep>> stepsIn) {
        Set<Integer> known = new HashSet<>();
        // A TreeMap keeps its keys sorted, so the steps come out ascending.
        Map<Integer, Picked<DepthStep>> supported = new TreeMap<>();
        for (PeerGroup group : chain) {
            for (DepthStep step : stepsIn.apply(group)) {
                known.add(step.value());
                if (supported(step.households())) {
                    supported.putIfAbsent(step.value(), new Picked<>(group, step));
                }
            }
            if (!known.isEmpty() && supported.size() == known.size()) {
                break;
            }
        }
        return List.copyOf(supported.values());
    }

    /** A figure and the group it came from. */
    record Picked<T>(PeerGroup group, T value) {}
}
