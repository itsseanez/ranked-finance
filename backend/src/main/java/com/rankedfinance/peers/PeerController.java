package com.rankedfinance.peers;

import com.rankedfinance.user.CurrentUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * How the household compares with other households. Anyone in the household may read it, guests
 * included (SecurityConfig's last rule), and everyone gets the same answer.
 */
@RestController
@RequestMapping("/api/v1/peers")
class PeerController {

    private final PeerService service;

    PeerController(PeerService service) {
        this.service = service;
    }

    @GetMapping
    PeersResponse peers(CurrentUser user) {
        return service.peers(user.householdId(), user.id());
    }
}
