package com.rankedfinance.networth;

import com.rankedfinance.accounts.AccountGroups;
import com.rankedfinance.errors.ApiException;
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
        return service.netWorth(user.householdId(), user.id());
    }

    @GetMapping("/history")
    NetWorthHistoryResponse history(
            CurrentUser user,
            @RequestParam String range,
            @RequestParam(required = false) String group) {
        if (group != null && !AccountGroups.KEYS.contains(group)) {
            throw ApiException.invalidField("group", "Group isn't one of the account groups.");
        }
        return service.history(user.householdId(), NetWorthRange.parse(range), group);
    }

    @GetMapping("/sparklines")
    SparklinesResponse sparklines(CurrentUser user) {
        return service.sparklines(user.householdId(), user.id());
    }
}
