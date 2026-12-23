package com.rankedfinance.networth;

import com.rankedfinance.accounts.AccountGroups;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.user.CurrentUser;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;

/**
 * Home's net worth. Every endpoint takes {@code scope}: {@code household} (the default, shared
 * accounts only) or {@code me} (the accounts the viewer owns, private ones included; not for
 * guests).
 */
@RestController
@RequestMapping("/api/v1/net-worth")
class NetWorthController {

    private final NetWorthService service;

    NetWorthController(NetWorthService service) {
        this.service = service;
    }

    @GetMapping
    NetWorthResponse netWorth(CurrentUser user, @RequestParam(required = false) String scope) {
        return service.netWorth(user.householdId(), user.id(), user.ownerFor(scope));
    }

    @GetMapping("/history")
    NetWorthHistoryResponse history(
            CurrentUser user,
            @RequestParam String range,
            @RequestParam(required = false) String group,
            @RequestParam(required = false) String scope) {
        UUID ownerId = user.ownerFor(scope);
        if (group != null && !AccountGroups.KEYS.contains(group)) {
            throw ApiException.invalidField("group", "Group isn't one of the account groups.");
        }
        return service.history(user.householdId(), ownerId, NetWorthRange.parse(range), group);
    }

    @GetMapping("/sparklines")
    SparklinesResponse sparklines(CurrentUser user, @RequestParam(required = false) String scope) {
        return service.sparklines(user.householdId(), user.id(), user.ownerFor(scope));
    }
}
