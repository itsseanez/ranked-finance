package com.rankedfinance.households;

import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.user.CurrentUser;
import com.rankedfinance.user.Role;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

/**
 * An admin's invites to the current household: create one (the link is shown once), list the open
 * ones, give one a fresh link, revoke one. Admins only (SecurityConfig). Accepting is auth's
 * InviteAcceptController.
 */
@RestController
@RequestMapping("/api/v1/household/invites")
class InviteController {

    private static final int MAX_NAME_LENGTH = 100;

    /** {@code name} is an optional note for the admin's list, such as who the link is for. */
    record CreateInviteRequest(String role, String name) {}

    /** The new invite and its link, which holds the token and is never shown again. */
    record CreatedInviteResponse(UUID id, String url) {
        @Override
        public String toString() {
            return "CreatedInviteResponse[id=" + id + ", url=<redacted>]";
        }
    }

    /** A pending invite's new link, which holds the token and is never shown again. */
    record InviteLinkResponse(String url) {
        @Override
        public String toString() {
            return "InviteLinkResponse[url=<redacted>]";
        }
    }

    record PendingInviteResponse(
            UUID id, Role role, String name, Instant createdAt, Instant expiresAt) {}

    private final InviteService invites;

    InviteController(InviteService invites) {
        this.invites = invites;
    }

    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    CreatedInviteResponse create(
            CurrentUser current,
            @RequestBody CreateInviteRequest body,
            HttpServletRequest request) {
        Role role = parseRole(body.role());
        String name = body.name() == null ? null : body.name().strip();
        if (name != null && name.isEmpty()) {
            name = null;
        }
        if (name != null && name.length() > MAX_NAME_LENGTH) {
            throw ApiException.invalidField(
                    "name", "Name must be at most " + MAX_NAME_LENGTH + " characters.");
        }
        InviteService.CreatedInvite created =
                invites.create(current.householdId(), current.id(), role, name);
        return new CreatedInviteResponse(
                created.id(), invites.url(created.token(), request.getHeader(HttpHeaders.ORIGIN)));
    }

    @GetMapping
    List<PendingInviteResponse> pending(CurrentUser current) {
        return invites.pending(current.householdId()).stream()
                .map(
                        invite ->
                                new PendingInviteResponse(
                                        invite.id(),
                                        invite.role(),
                                        invite.name(),
                                        invite.createdAt(),
                                        invite.expiresAt()))
                .toList();
    }

    /**
     * A fresh link for a pending invite (plan Decisions): links are stored only as a hash, so "copy
     * link" issues a new token, the old link stops working, and the 3 days restart.
     */
    @PostMapping("/{id}/link")
    InviteLinkResponse freshLink(
            CurrentUser current, @PathVariable UUID id, HttpServletRequest request) {
        String token =
                invites.refreshToken(current.householdId(), id)
                        .orElseThrow(
                                () ->
                                        new ApiException(
                                                ErrorCode.NOT_FOUND, "That invite isn't open."));
        return new InviteLinkResponse(invites.url(token, request.getHeader(HttpHeaders.ORIGIN)));
    }

    @DeleteMapping("/{id}")
    @ResponseStatus(HttpStatus.NO_CONTENT)
    void revoke(CurrentUser current, @PathVariable UUID id) {
        if (!invites.revoke(current.householdId(), id)) {
            throw new ApiException(ErrorCode.NOT_FOUND, "That invite isn't open.");
        }
    }

    private static Role parseRole(String value) {
        if (value != null) {
            for (Role role : Role.values()) {
                if (role.db().equals(value)) {
                    return role;
                }
            }
        }
        throw ApiException.invalidField("role", "Choose admin, member or guest.");
    }
}
