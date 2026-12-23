package com.rankedfinance.ranks;

import com.rankedfinance.user.CurrentUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/ranks")
class RankController {

    private final RankService service;

    RankController(RankService service) {
        this.service = service;
    }

    @GetMapping
    RanksResponse ranks(CurrentUser user) {
        return service.ranks(user.householdId());
    }
}
