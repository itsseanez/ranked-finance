package com.rankedfinance.households;

import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.user.CurrentHouseholdFilter;
import com.rankedfinance.user.CurrentUser;
import com.rankedfinance.user.MembershipRepository;
import com.rankedfinance.user.Role;
import com.rankedfinance.user.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpSession;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * Households: switching between and creating them ({@code /households}; anyone signed in, a guest
 * or a person with no household included), and the current one's settings and people ({@code
 * /household}; anyone in it reads them, an admin changes them, anyone may leave; SecurityConfig).
 */
@RestController
@RequestMapping("/api/v1")
class HouseholdController {

    /** US and Canada only in v1. */
    private static final Set<String> CURRENCIES = Set.of("USD", "CAD");

    private static final Set<String> COUNTRIES = Set.of("US", "CA");

    private static final int MAX_NAME_LENGTH = 100;

    private final HouseholdService households;
    private final PeopleService people;
    private final MembershipRepository memberships;
    private final UserRepository users;

    HouseholdController(
            HouseholdService households,
            PeopleService people,
            MembershipRepository memberships,
            UserRepository users) {
        this.households = households;
        this.people = people;
        this.memberships = memberships;
        this.users = users;
    }

    /**
     * Makes another of the person's households the current one, for this session and as their
     * last-used household. A household they aren't in gets 403.
     */
    @PostMapping("/households/current")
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
        CurrentHouseholdFilter.remember(request.getSession(), current.id(), householdId);
    }

    /**
     * Creates a household with the person as its admin and switches to it. It starts empty, with
     * the creator's browser time zone and the home currency they chose (set once).
     */
    @PostMapping("/households")
    @ResponseStatus(HttpStatus.CREATED)
    HouseholdResponse create(
            CurrentUser current,
            @RequestBody CreateHouseholdRequest body,
            HttpServletRequest request) {
        String name = parseName(body.name());
        if (body.homeCurrency() == null || !CURRENCIES.contains(body.homeCurrency())) {
            throw ApiException.invalidField("homeCurrency", "Choose USD or CAD.");
        }
        ZoneId zone = parseZone(body.timeZone());
        UUID id = households.create(current.id(), name, body.homeCurrency(), zone);
        CurrentHouseholdFilter.remember(request.getSession(), current.id(), id);
        return new HouseholdResponse(id, name);
    }

    /** The current household and its people. */
    @GetMapping("/household")
    HouseholdDetailsResponse details(CurrentUser current) {
        return people.details(current);
    }

    /**
     * Renames the household, sets its time zone, or its country. Admin only; the home currency is
     * fixed. The comparison's reference person is picked automatically (HouseholdComparison).
     */
    @PatchMapping("/household")
    HouseholdDetailsResponse update(CurrentUser current, @RequestBody UpdateHouseholdRequest body) {
        if (body.homeCurrency() != null) {
            throw ApiException.invalidField(
                    "homeCurrency", "The home currency is set when the household is created.");
        }
        String name = body.name() == null ? null : parseName(body.name());
        ZoneId zone = body.timeZone() == null ? null : parseZone(body.timeZone());
        if (body.country() != null && !COUNTRIES.contains(body.country())) {
            throw ApiException.invalidField("country", "Choose US or CA.");
        }
        return people.update(current, name, zone, body.country());
    }

    /**
     * Deletes the household with all its accounts and history. Only its only member, an admin,
     * after typing its name. The session moves to another of the person's households, or to none.
     */
    @DeleteMapping("/household")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void delete(
            CurrentUser current,
            @RequestBody DeleteHouseholdRequest body,
            HttpServletRequest request) {
        moveSession(request, current.id(), people.deleteHousehold(current, body.confirmName()));
    }

    /** Changes someone's role. Admin only. */
    @PatchMapping("/household/people/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setRole(CurrentUser current, @PathVariable UUID id, @RequestBody RoleRequest body) {
        people.changeRole(current, id, parseRole(body.role()));
    }

    /**
     * Removes someone from the household. Admin only. Removing yourself is leaving, with the same
     * rules (your private accounts here move to a new household of your own).
     */
    @DeleteMapping("/household/people/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void remove(CurrentUser current, @PathVariable UUID id, HttpServletRequest request) {
        if (id.equals(current.id())) {
            moveSession(request, current.id(), people.leave(current, null));
            return;
        }
        people.remove(current, id);
    }

    /**
     * Leaves the current household. Your private accounts move to another of your households
     * ({@code movePrivateTo}), or else to a new household of your own. The session moves there (or,
     * with no private accounts, to your oldest other household, or none). Anyone may leave, a guest
     * included, except the last admin.
     */
    @PostMapping("/household/leave")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void leave(
            CurrentUser current,
            // required = false: an empty body means "no move".
            @RequestBody(required = false) LeaveRequest body,
            HttpServletRequest request) {
        UUID moveTo = body == null ? null : body.movePrivateTo();
        moveSession(request, current.id(), people.leave(current, moveTo));
    }

    /**
     * After leaving or deleting: the session works in {@code next}, or in no household, so the next
     * request goes straight there instead of getting 403 household_access_ended first.
     */
    private static void moveSession(
            HttpServletRequest request, UUID personId, Optional<UUID> next) {
        if (next.isPresent()) {
            CurrentHouseholdFilter.remember(request.getSession(), personId, next.get());
            return;
        }
        HttpSession session = request.getSession(false);
        if (session != null) {
            session.removeAttribute(CurrentHouseholdFilter.SESSION_ATTRIBUTE);
        }
    }

    private static String parseName(String value) {
        String name = value == null ? "" : value.strip();
        if (name.isEmpty()) {
            throw ApiException.invalidField("name", "Name is required.");
        }
        if (name.length() > MAX_NAME_LENGTH) {
            throw ApiException.invalidField(
                    "name", "Name must be at most " + MAX_NAME_LENGTH + " characters.");
        }
        return name;
    }

    private static Role parseRole(String value) {
        if (value != null) {
            for (Role role : Role.values()) {
                if (role.db().equals(value.toLowerCase(Locale.ROOT))) {
                    return role;
                }
            }
        }
        throw ApiException.invalidField("role", "Use admin, member, or guest.");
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
