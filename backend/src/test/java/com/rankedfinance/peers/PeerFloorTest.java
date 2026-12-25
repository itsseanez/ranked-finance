package com.rankedfinance.peers;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.List;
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
        assertThat(picked.fellBack()).isTrue();
    }

    @Test
    void theRequestedGroupIsNotAFallBack() {
        PeerFloor.Picked<String> picked =
                PeerFloor.firstSupported(CHAIN, g -> Optional.of("here")).orElseThrow();

        assertThat(picked.group()).isEqualTo(THIN);
        assertThat(picked.fellBack()).isFalse();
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
}
