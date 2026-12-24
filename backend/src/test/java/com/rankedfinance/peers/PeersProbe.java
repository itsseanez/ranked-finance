package com.rankedfinance.peers;

import java.util.UUID;
import org.springframework.context.ApplicationContext;

/**
 * Lets the full-size check in the demo package time {@code GET /api/v1/peers}, whose service is
 * package-private here. It lives in the test sources only.
 */
public final class PeersProbe {

    private final PeerService service;

    public PeersProbe(ApplicationContext context) {
        this.service = context.getBean(PeerService.class);
    }

    /** The household's comparison, as the endpoint builds it. */
    public PeersResponse peers(UUID householdId, UUID viewerId) {
        return service.peers(householdId, viewerId);
    }
}
