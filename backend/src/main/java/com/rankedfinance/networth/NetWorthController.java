package com.rankedfinance.networth;

import com.rankedfinance.user.CurrentUser;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1/net-worth")
class NetWorthController {

    private final NetWorthService service;

    NetWorthController(NetWorthService service) {
        this.service = service;
    }

    @GetMapping
    NetWorthResponse netWorth(CurrentUser user) {
        return service.netWorth(user.id());
    }

    @GetMapping("/history")
    NetWorthHistoryResponse history(CurrentUser user, @RequestParam String range) {
        return service.history(user.id(), NetWorthRange.parse(range));
    }
}
