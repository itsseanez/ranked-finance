package com.rankedfinance.households;

import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.user.CurrentHouseholdFilter;
import com.rankedfinance.user.CurrentUser;
import com.rankedfinance.user.MembershipRepository;
import com.rankedfinance.user.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Switching between and creating households. Anyone signed in may do both, a guest or a person with
 * no household included (SecurityConfig).
 */
@RestController
@RequestMapping("/api/v1/households")
class HouseholdController {

    /** US and Canada only in v1. */
    private static final Set<String> CURRENCIES = Set.of("USD", "CAD");

    private static final int MAX_NAME_LENGTH = 100;

    private final HouseholdService households;
    private final MembershipRepository memberships;
    private final UserRepository users;

    HouseholdController(
            HouseholdService households, MembershipRepository memberships, UserRepository users) {
        this.households = households;
        this.memberships = memberships;
        this.users = users;
    }

    /**
     * Makes another of the person's households the current one, for this session and as their
     * last-used household. A household they aren't in gets 403.
     */
    @PostMapping("/current")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void switchTo(
            CurrentUser current,
            @RequestBody SwitchHouseholdRequest body,
            HttpServletRequest request) {
        UUID householdId = body.householdId();
        if (householdId == null || memberships.role(householdId, current.id()).isEmpty()) {
            throw new ApiException(ErrorCode.FORBIDDEN, "You aren't a member of that household.");
        }
        users.setCurrentHousehold(current.id(), householdId);
        request.getSession().setAttribute(CurrentHouseholdFilter.SESSION_ATTRIBUTE, householdId);
    }

    /**
     * Creates a household with the person as its admin and switches to it. It starts empty, with
     * the creator's browser time zone and the home currency they chose (set once).
     */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    HouseholdResponse create(
            CurrentUser current,
            @RequestBody CreateHouseholdRequest body,
            HttpServletRequest request) {
        String name = body.name() == null ? "" : body.name().strip();
        if (name.isEmpty()) {
            throw ApiException.invalidField("name", "Name is required.");
        }
        if (name.length() > MAX_NAME_LENGTH) {
            throw ApiException.invalidField(
                    "name", "Name must be at most " + MAX_NAME_LENGTH + " characters.");
        }
        if (body.homeCurrency() == null || !CURRENCIES.contains(body.homeCurrency())) {
            throw ApiException.invalidField("homeCurrency", "Choose USD or CAD.");
        }
        ZoneId zone = parseZone(body.timeZone());
        UUID id = households.create(current.id(), name, body.homeCurrency(), zone);
        request.getSession().setAttribute(CurrentHouseholdFilter.SESSION_ATTRIBUTE, id);
        return new HouseholdResponse(id, name);
    }

    private static ZoneId parseZone(String value) {
        if (value == null || value.isBlank()) {
            throw ApiException.invalidField("timeZone", "Time zone is required.");
        }
        try {
            return ZoneId.of(value);
        } catch (DateTimeException e) {
            throw ApiException.invalidField("timeZone", "Unknown time zone.");
        }
    }
}
