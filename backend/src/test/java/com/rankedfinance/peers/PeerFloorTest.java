package com.rankedfinance.peers;

import static org.assertj.core.api.Assertions.assertThat;

import com.rankedfinance.peers.PeerRepository.DepthStep;
import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import org.junit.jupiter.api.Test;

/** The survey-size floor: pure, so no database. */
class PeerFloorTest {

    private static final PeerGroup THIN = new PeerGroup("under_35", "single_male", "household");
    private static final PeerGroup WIDER = new PeerGroup("under_35", "single", "household");
    private static final PeerGroup WIDEST = PeerGroup.ALL_HOUSEHOLDS;
    private static final List<PeerGroup> CHAIN = List.of(THIN, WIDER, WIDEST);

    private static Optional<Integer> households(PeerGroup g) {
        int count = g.equals(THIN) ? 1 : g.equals(WIDER) ? 5 : 900;
        return PeerFloor.supported(count) ? Optional.of(count) : Optional.empty();
    }

    @Test
    void theFirstSupportedGroupWins() {
        PeerFloor.Picked<Integer> picked =
                PeerFloor.firstSupported(CHAIN, PeerFloorTest::households).orElseThrow();

        // Five is enough, one is not; the widest group is never reached.
        assertThat(picked.group()).isEqualTo(WIDER);
        assertThat(picked.value()).isEqualTo(5);
    }

    @Test
    void theRequestedGroupIsUsedWhenItIsSupported() {
        PeerFloor.Picked<String> picked =
                PeerFloor.firstSupported(CHAIN, g -> Optional.of("here")).orElseThrow();

        assertThat(picked.group()).isEqualTo(THIN);
        assertThat(picked.value()).isEqualTo("here");
    }

    @Test
    void aNullCountIsSupported() {
        assertThat(PeerFloor.supported(null)).isTrue();
        assertThat(PeerFloor.supported(0)).isFalse();
        assertThat(PeerFloor.supported(4)).isFalse();
        assertThat(PeerFloor.supported(5)).isTrue();
    }

    @Test
    void aRankSupportedNowhereIsLeftOut() {
        assertThat(PeerFloor.firstSupported(CHAIN, g -> Optional.<Integer>empty())).isEmpty();
    }

    private static DepthStep step(int value, int households) {
        return new DepthStep(value, new BigDecimal("0.10000"), households);
    }

    // Each step comes from the first group with five households at that step, so one rank's steps
    // can come from several groups. They are ascending, one per value.
    @Test
    void stepsSplitAcrossGroups() {
        Map<PeerGroup, List<DepthStep>> curves =
                Map.of(
                        THIN, List.of(step(1, 5), step(2, 4), step(3, 0)),
                        WIDER, List.of(step(1, 40), step(2, 9), step(3, 4)),
                        WIDEST, List.of(step(1, 900), step(2, 700), step(3, 500)));

        assertThat(PeerFloor.supportedSteps(CHAIN, curves::get))
                .containsExactly(
                        new PeerFloor.Picked<>(THIN, step(1, 5)),
                        new PeerFloor.Picked<>(WIDER, step(2, 9)),
                        new PeerFloor.Picked<>(WIDEST, step(3, 500)));
    }

    @Test
    void aStepNoGroupSupportsIsLeftOut() {
        Map<PeerGroup, List<DepthStep>> curves =
                Map.of(
                        THIN, List.of(),
                        WIDER, List.of(step(1, 6), step(2, 1)),
                        WIDEST, List.of(step(1, 50), step(2, 4)));

        assertThat(PeerFloor.supportedSteps(CHAIN, curves::get))
                .containsExactly(new PeerFloor.Picked<>(WIDER, step(1, 6)));
        assertThat(PeerFloor.supportedSteps(CHAIN, g -> List.of())).isEmpty();
    }

    // Each group's steps are a database query: read once, and none after every step is supported.
    @Test
    void theWalkStopsOnceEveryStepIsSupported() {
        List<PeerGroup> read = new ArrayList<>();

        PeerFloor.supportedSteps(
                CHAIN,
                g -> {
                    read.add(g);
                    return g.equals(THIN)
                            ? List.of(step(1, 5), step(2, 4))
                            : List.of(step(1, 40), step(2, 9));
                });

        assertThat(read).containsExactly(THIN, WIDER);
    }
}
