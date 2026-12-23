package com.rankedfinance.user;

import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import java.time.DateTimeException;
import java.time.ZoneId;
import java.util.List;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PatchMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v1")
class MeController {

    private static final int MAX_DISPLAY_NAME_LENGTH = 60;

    /** A change to your own profile; today only your name. */
    record UpdateMeRequest(String displayName) {}

    private final UserRepository users;
    private final MembershipRepository memberships;
    private final HouseholdRepository households;
    private final PhotoRepository photos;

    MeController(
            UserRepository users,
            MembershipRepository memberships,
            HouseholdRepository households,
            PhotoRepository photos) {
        this.users = users;
        this.memberships = memberships;
        this.households = households;
        this.photos = photos;
    }

    /** The signed-in user, their current household and role, and every household they're in. */
    @GetMapping("/me")
    MeResponse me(CurrentUser current) {
        User user =
                users.findById(current.id())
                        .orElseThrow(
                                () ->
                                        new ApiException(
                                                ErrorCode.NOT_FOUND, "Your account wasn't found."));
        List<MembershipRepository.Membership> all = memberships.householdsOf(user.id());
        MeResponse.HouseholdSummary household =
                all.stream()
                        .filter(m -> m.householdId().equals(current.householdId()))
                        .findFirst()
                        .map(m -> new MeResponse.HouseholdSummary(m.householdId(), m.name()))
                        .orElse(null);
        // The current household's zone decides "today"; null until its first admin's browser sets
        // it.
        String timeZone =
                current.householdId() == null
                        ? null
                        : households
                                .find(current.householdId())
                                .map(Household::timeZone)
                                .map(ZoneId::getId)
                                .orElse(null);
        String photoVersion = PhotoVersion.of(photos.updatedAt(user.id()).orElse(null));
        return new MeResponse(
                user.id(),
                user.displayName(),
                user.email(),
                timeZone,
                household,
                current.role(),
                all.stream()
                        .map(
                                m ->
                                        new MeResponse.HouseholdMembership(
                                                m.householdId(), m.name(), m.role()))
                        .toList(),
                photoVersion != null,
                photoVersion);
    }

    /**
     * Renames the signed-in person (trimmed, 1 to 60 characters) and returns the updated /me.
     * Anyone signed in may, guests and people with no household included.
     */
    @PatchMapping("/me")
    MeResponse update(CurrentUser current, @RequestBody UpdateMeRequest request) {
        String name = request.displayName() == null ? "" : request.displayName().strip();
        if (name.isEmpty()) {
            throw ApiException.invalidField("displayName", "Name is required.");
        }
        if (name.codePointCount(0, name.length()) > MAX_DISPLAY_NAME_LENGTH) {
            throw ApiException.invalidField(
                    "displayName",
                    "Name must be at most " + MAX_DISPLAY_NAME_LENGTH + " characters.");
        }
        users.setDisplayName(current.id(), name);
        return me(current);
    }

    /**
     * The browser's time zone, sent after sign-in when it differs from {@code timeZone}. It sets
     * the household's zone only when an admin sends it and the household has none yet; for everyone
     * else (members, guests, people with no household) it's a successful no-op, so the automatic
     * sync never fails. Admins change a set zone in household settings.
     */
    @PutMapping("/me/time-zone")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void setTimeZone(CurrentUser current, @RequestBody TimeZoneRequest request) {
        ZoneId zone = parseZone(request.timeZone());
        if (current.role() == Role.ADMIN) {
            users.setTimeZoneIfUnset(current.householdId(), zone.getId());
        }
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
