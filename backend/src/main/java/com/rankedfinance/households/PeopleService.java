package com.rankedfinance.households;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountMove;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.common.HouseholdSwitch;
import com.rankedfinance.common.HouseholdWriteLock;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.sync.Connection;
import com.rankedfinance.sync.ConnectionRepository;
import com.rankedfinance.sync.ConnectionService;
import com.rankedfinance.sync.DisconnectAccounts;
import com.rankedfinance.user.AboutYou;
import com.rankedfinance.user.CurrentUser;
import com.rankedfinance.user.Household;
import com.rankedfinance.user.HouseholdRepository;
import com.rankedfinance.user.MembershipRepository;
import com.rankedfinance.user.MembershipRepository.Member;
import com.rankedfinance.user.Role;
import com.rankedfinance.user.UserRepository;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * The people in a household (spec, Roles and Leaving and removal): its settings, roles, removing
 * someone, leaving, and deleting the household. Every household always keeps an admin (409
 * last_admin otherwise).
 *
 * <p>When a person leaves or is removed, their shared accounts, and the banks they linked that have
 * a shared account here, stay with the household under an admin. Nobody loses their own private
 * accounts (Dec 23, 2026): on leaving, removal, or being made a guest, their private accounts there
 * move to a new household of their own (or, when leaving, to another of their households they
 * choose), as an account move does. A bank whose accounts all moved with them stays theirs, keeps
 * syncing them, and brings no new accounts into the household (ConnectionSyncer). The household's
 * net worth history and rank history don't change.
 *
 * <p>Membership changes take the household's write lock first, so two admins changing roles at once
 * run one after the other and can't both step down.
 */
@Service
class PeopleService {

    private static final String REMOVED = "removed";

    private final HouseholdRepository households;
    private final MembershipRepository memberships;
    private final UserRepository users;
    private final AccountRepository accounts;
    private final AccountMove accountMove;
    private final ConnectionRepository connections;
    private final ConnectionService connectionService;
    private final HouseholdDataRepository householdData;
    private final HouseholdWriteLock writeLock;
    private final HouseholdSwitch householdSwitch;
    private final HouseholdService householdService;
    private final TransactionTemplate transaction;

    PeopleService(
            HouseholdRepository households,
            MembershipRepository memberships,
            UserRepository users,
            AccountRepository accounts,
            AccountMove accountMove,
            ConnectionRepository connections,
            ConnectionService connectionService,
            HouseholdDataRepository householdData,
            HouseholdWriteLock writeLock,
            HouseholdSwitch householdSwitch,
            HouseholdService householdService,
            PlatformTransactionManager transactionManager) {
        this.households = households;
        this.memberships = memberships;
        this.users = users;
        this.accounts = accounts;
        this.accountMove = accountMove;
        this.connections = connections;
        this.connectionService = connectionService;
        this.householdData = householdData;
        this.writeLock = writeLock;
        this.householdSwitch = householdSwitch;
        this.householdService = householdService;
        // TransactionTemplate runs a block in one transaction, for methods that also make provider
        // calls, which must stay outside any transaction (ConnectionService.disconnect).
        this.transaction = new TransactionTemplate(transactionManager);
    }

    /** The household and its people, oldest membership first. Anyone in it may read it. */
    HouseholdDetailsResponse details(CurrentUser current) {
        Household household =
                households
                        .find(current.householdId())
                        .orElseThrow(
                                () ->
                                        new ApiException(
                                                ErrorCode.NOT_FOUND, "Household not found."));
        List<Member> members = memberships.members(household.id());
        // One query for everyone's About you, which the household may see (yours is in Profile).
        Map<UUID, AboutYou> about =
                users.aboutYouFor(members.stream().map(Member::userId).toList());
        List<PersonResponse> people =
                members.stream()
                        .map(
                                m -> {
                                    boolean you = m.userId().equals(current.id());
                                    AboutYou theirs =
                                            about.getOrDefault(m.userId(), AboutYou.EMPTY);
                                    return new PersonResponse(
                                            m.userId(),
                                            m.displayName(),
                                            m.role(),
                                            you,
                                            m.hasPhoto(),
                                            m.photoVersion(),
                                            you || theirs.equals(AboutYou.EMPTY) ? null : theirs);
                                })
                        .toList();
        return new HouseholdDetailsResponse(
                household.id(),
                household.name(),
                household.timeZone() == null ? null : household.timeZone().getId(),
                household.homeCurrency(),
                people,
                household.referenceUserId(),
                households.effectiveReferenceUserId(household.id()).orElse(null),
                household.country());
    }

    /**
     * Renames the household and/or sets its time zone, country, or reference person (null leaves
     * each as it is). Admin only. The reference person must be an admin or member here (400 naming
     * {@code referenceUserId}): checked under the household's write lock, so a role change can't
     * slip in between.
     */
    HouseholdDetailsResponse update(
            CurrentUser current,
            String name,
            ZoneId timeZone,
            String country,
            UUID referenceUserId) {
        requireAdmin(current);
        UUID household = current.householdId();
        transaction.executeWithoutResult(
                tx -> {
                    if (referenceUserId != null) {
                        writeLock.lock(household);
                        Role role = memberships.role(household, referenceUserId).orElse(null);
                        if (role != Role.ADMIN && role != Role.MEMBER) {
                            throw ApiException.invalidField(
                                    "referenceUserId",
                                    "Choose an admin or member of this household.");
                        }
                        households.setReferenceUser(household, referenceUserId);
                    }
                    if (name != null) {
                        households.rename(household, name);
                    }
                    if (timeZone != null) {
                        households.setTimeZone(household, timeZone.getId());
                    }
                    if (country != null) {
                        households.setCountry(household, country);
                    }
                });
        return details(current);
    }

    /**
     * Admin only. Someone not in the household: 404. Demoting the last admin: 409 last_admin. Made
     * a guest, the person keeps their private accounts: they move to a new household of their own,
     * while the person stays here as a guest.
     */
    void changeRole(CurrentUser current, UUID personId, Role role) {
        requireAdmin(current);
        UUID household = current.householdId();
        transaction.executeWithoutResult(
                tx -> {
                    if (role == Role.GUEST) {
                        lockPrivateConnections(household, personId);
                    }
                    writeLock.lock(household);
                    // Again under the lock: the caller may have been demoted meanwhile.
                    requireStillAdmin(household, current.id());
                    Role now = roleOf(household, personId);
                    if (now == Role.ADMIN
                            && role != Role.ADMIN
                            && memberships.adminCount(household) == 1) {
                        throw lastAdmin("Make someone else an admin first.");
                    }
                    if (role == Role.GUEST && now != Role.GUEST) {
                        // Before the role changes: a guest can't move accounts.
                        movePrivateAccounts(household, personId, null);
                        // A guest owns no money here, so can't be the reference person.
                        households.clearReferenceUser(household, personId);
                    }
                    memberships.setRole(household, personId, role);
                });
    }

    /**
     * Removes someone else from the household (removing yourself is leaving: {@link #leave}). Their
     * shared accounts (and the banks holding one) go to the admin removing them; their private
     * accounts here move to a new household of their own, which becomes their current one if this
     * was. Their access ends on their next request (CurrentHouseholdFilter).
     */
    void remove(CurrentUser current, UUID personId) {
        requireAdmin(current);
        UUID household = current.householdId();
        roleOf(household, personId);
        refuseLastAdmin(household, personId);
        endMembership(household, personId, current.id(), null);
    }

    /**
     * The person leaves their current household. The admin who joined first takes their shared
     * accounts and banks. Their private accounts there move to {@code movePrivateTo}, another
     * household of theirs, or else to a new household of their own (only when they have any). A
     * refused move (409 account_in_use) fails the whole leave. The last admin can't leave (409
     * last_admin): they make someone else admin first, or, alone, delete the household.
     *
     * @return the household the person moves on to (also their last-used one now), if any
     */
    Optional<UUID> leave(CurrentUser current, UUID movePrivateTo) {
        UUID household = current.householdId();
        UUID person = current.id();
        if (movePrivateTo != null) {
            if (movePrivateTo.equals(household)) {
                throw ApiException.invalidField(
                        "movePrivateTo", "Choose another of your households.");
            }
            if (memberships.role(movePrivateTo, person).isEmpty()) {
                throw new ApiException(ErrorCode.NOT_FOUND, "Household not found.");
            }
        }
        refuseLastAdmin(household, person);
        UUID heir = firstAdminOtherThan(household, person);
        Optional<UUID> own = endMembership(household, person, heir, movePrivateTo);
        UUID next =
                movePrivateTo != null
                        ? movePrivateTo
                        : own.orElseGet(
                                () ->
                                        memberships.householdsOf(person).stream()
                                                .map(MembershipRepository.Membership::householdId)
                                                .findFirst()
                                                .orElse(null));
        users.setCurrentHousehold(person, next);
        return Optional.ofNullable(next);
    }

    /**
     * Deletes the household with all its accounts and history. Only its only member, an admin, may
     * (409 while anyone else is in it), after typing its name exactly ({@code confirmName},
     * trimmed, case-sensitive; else 400). Its banks are removed at the provider first, each as a
     * disconnect does; accounts moved to other households from them become manual there.
     *
     * @return the household the person moves on to (also their last-used one now), if any
     */
    Optional<UUID> deleteHousehold(CurrentUser current, String confirmName) {
        requireAdmin(current);
        UUID household = current.householdId();
        UUID me = current.id();
        Household found =
                households
                        .find(household)
                        .orElseThrow(
                                () ->
                                        new ApiException(
                                                ErrorCode.NOT_FOUND, "Household not found."));
        if (confirmName == null || !confirmName.strip().equals(found.name().strip())) {
            throw ApiException.invalidField(
                    "confirmName", "Type the household's name exactly to confirm.");
        }
        refuseOthersPresent(household, me);
        // Every bank becomes the admin's (someone removed outside these steps may still be its
        // linker), so the disconnect below sees each one.
        for (Connection c : connections.findAll(household)) {
            if (!me.equals(c.linkedByUserId())) {
                connections.reassignLinker(household, c.linkedByUserId(), me);
            }
        }
        // Provider calls, outside any transaction; a bank already removed is skipped.
        for (Connection c : connections.findAll(household)) {
            if (!REMOVED.equals(c.status())) {
                connectionService.disconnect(
                        household, me, true, c.id(), DisconnectAccounts.DELETE);
            }
        }
        transaction.executeWithoutResult(tx -> deleteRows(household, me));
        UUID next =
                memberships.householdsOf(me).stream()
                        .map(MembershipRepository.Membership::householdId)
                        .findFirst()
                        .orElse(null);
        users.setCurrentHousehold(me, next);
        return Optional.ofNullable(next);
    }

    /** The household's rows, in one transaction, once its banks are removed. */
    private void deleteRows(UUID household, UUID me) {
        // Locks in the order a sync takes them: the connections of accounts moved in from a bank
        // linked elsewhere (in that bank's household), then every household involved, in id order.
        List<HouseholdDataRepository.LinkedRow> movedIn = new ArrayList<>();
        Set<UUID> involved = new LinkedHashSet<>();
        involved.add(household);
        for (HouseholdDataRepository.LinkedRow row : householdData.linkedAccounts(household)) {
            Optional<UUID> home = accounts.connectionHousehold(row.accountId());
            if (home.isPresent() && !home.get().equals(household)) {
                householdSwitch.run(
                        home.get(), () -> accounts.lockConnection(home.get(), row.connectionId()));
                movedIn.add(row);
                // Its tombstone is written in the bank's household.
                involved.add(home.get());
            }
        }
        List<Connection> own = connections.findAll(household);
        for (Connection c : own) {
            involved.addAll(accounts.connectionAccountHouseholds(c.id()));
        }
        writeLock.lockAll(involved);
        refuseOthersPresent(household, me);
        if (own.stream().anyMatch(c -> !REMOVED.equals(c.status()))) {
            throw new ApiException(
                    ErrorCode.CONFLICT, "A bank was just linked to this household. Try again.");
        }
        // Remembered on their bank, so its next sync doesn't bring them back there.
        for (HouseholdDataRepository.LinkedRow row : movedIn) {
            accounts.connectionHousehold(row.accountId())
                    .ifPresent(
                            home ->
                                    householdSwitch.run(
                                            home,
                                            () ->
                                                    accounts.tombstone(
                                                            home,
                                                            row.connectionId(),
                                                            row.providerAccountId())));
        }
        for (Connection c : own) {
            connectionService.keepMovedAccountsAsManual(household, c.id());
        }
        householdData.deleteAll(household);
    }

    /**
     * Ends a person's membership in one transaction: their private accounts move (see {@link
     * #movePrivateAccounts}), their shared accounts (and the banks they linked that still have one
     * here) go to {@code heir}, and their membership row is deleted. No provider calls: every bank
     * stays linked where it was.
     *
     * @return the household of their own created for their private accounts, if one was
     */
    private Optional<UUID> endMembership(
            UUID household, UUID person, UUID heir, UUID movePrivateTo) {
        return transaction.execute(
                tx -> {
                    lockPrivateConnections(household, person);
                    List<UUID> locked = new ArrayList<>(List.of(household));
                    if (movePrivateTo != null) {
                        locked.add(movePrivateTo);
                    }
                    writeLock.lockAll(locked);
                    // Again under the lock: a change that committed meanwhile may have changed it.
                    roleOf(household, person);
                    refuseLastAdmin(household, person);
                    // The heir (the removing admin, or on leave the first admin) must still be
                    // an admin: the remover may have been demoted, the first admin may have left.
                    requireStillAdmin(household, heir);
                    Optional<UUID> own = movePrivateAccounts(household, person, movePrivateTo);
                    accounts.reassignShared(household, person, heir);
                    // Only banks with a shared account left here; the rest stay the person's
                    // (ConnectionSyncer brings in no new accounts for a linker who left).
                    connections.reassignLinkerOfShared(household, person, heir);
                    memberships.remove(household, person);
                    // The household falls back to its longest-standing admin; coming back later
                    // doesn't make them the reference person again.
                    households.clearReferenceUser(household, person);
                    // Removed while working here: they land in their new household.
                    own.ifPresent(
                            h -> {
                                Optional<UUID> working = users.currentHouseholdId(person);
                                if (working.isEmpty() || working.get().equals(household)) {
                                    users.setCurrentHousehold(person, h);
                                }
                            });
                    return own;
                });
    }

    /**
     * Moves the person's own private accounts out of the household, as an account move does (same
     * locks, recomputes, and refusals; rank history untouched): to {@code movePrivateTo}, or, when
     * that is null, to a new household of their own, named as first-run setup names one, with this
     * household's home currency and time zone and the person as its admin, where they become shared
     * (the person is alone there). Nothing to move: no household is created. A refused move throws,
     * so the caller's transaction undoes everything. Call it under the household's write lock,
     * while the person is still a member here.
     *
     * @return the household created, if one was
     */
    private Optional<UUID> movePrivateAccounts(UUID household, UUID person, UUID movePrivateTo) {
        List<Account> own = privateAccounts(household, person);
        if (own.isEmpty()) {
            return Optional.empty();
        }
        UUID target = movePrivateTo;
        if (target == null) {
            Household from =
                    households
                            .find(household)
                            .orElseThrow(
                                    () ->
                                            new ApiException(
                                                    ErrorCode.NOT_FOUND, "Household not found."));
            String displayName = users.findById(person).orElseThrow().displayName();
            target =
                    householdService.createWithAdmin(
                            person,
                            HouseholdService.defaultName(displayName),
                            from.homeCurrency(),
                            from.timeZone());
        }
        // Together, so a home and its loan move as one (AccountMove.moveAllWithOwner). In a new
        // household of their own they arrive shared: the person is alone there, and private
        // accounts would leave its net worth at zero and its rank unranked. An existing household
        // (movePrivateTo) may have others in it, so there they stay private.
        accountMove.moveAllWithOwner(
                household,
                person,
                own.stream().map(Account::id).toList(),
                target,
                movePrivateTo == null);
        return movePrivateTo == null ? Optional.of(target) : Optional.empty();
    }

    /** The person's own private accounts in the household. */
    private List<Account> privateAccounts(UUID household, UUID person) {
        return accounts.findAll(household, person).stream()
                .filter(a -> a.isPrivate() && person.equals(a.ownerUserId()))
                .toList();
    }

    /**
     * Locks the connection rows of the person's linked private accounts, in the order a sync locks
     * in: before any household's write lock, each in its connection's own household, by id.
     */
    private void lockPrivateConnections(UUID household, UUID person) {
        privateAccounts(household, person).stream()
                .filter(a -> a.connectionId() != null)
                .sorted(Comparator.comparing(a -> a.connectionId().toString()))
                .forEach(this::lockConnection);
    }

    /** Locks a linked account's connection row as a sync does, in the connection's household. */
    private void lockConnection(Account account) {
        accounts.connectionHousehold(account.id())
                .ifPresent(
                        home ->
                                householdSwitch.run(
                                        home,
                                        () ->
                                                accounts.lockConnection(
                                                        home, account.connectionId())));
    }

    /** Under the household lock: this person is still an admin here, or 409 to try again. */
    private void requireStillAdmin(UUID household, UUID personId) {
        if (memberships.role(household, personId).orElse(null) != Role.ADMIN) {
            throw new ApiException(ErrorCode.CONFLICT, "The household just changed. Try again.");
        }
    }

    private Role roleOf(UUID household, UUID personId) {
        return memberships
                .role(household, personId)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Person not found."));
    }

    /** The household's last admin can't go while anyone else (or no one else) is left in it. */
    private void refuseLastAdmin(UUID household, UUID person) {
        if (memberships.role(household, person).orElse(null) == Role.ADMIN
                && memberships.adminCount(household) == 1) {
            throw lastAdmin(
                    memberships.members(household).size() == 1
                            ? "You're the only one here: delete the household instead."
                            : "Make someone else an admin first.");
        }
    }

    private void refuseOthersPresent(UUID household, UUID me) {
        List<Member> members = memberships.members(household);
        if (members.size() != 1 || !members.getFirst().userId().equals(me)) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "Remove everyone else first: only a household's only member can delete it.");
        }
    }

    /** The admin who joined first, other than {@code person}. */
    private UUID firstAdminOtherThan(UUID household, UUID person) {
        return memberships.members(household).stream()
                .filter(m -> m.role() == Role.ADMIN && !m.userId().equals(person))
                .map(Member::userId)
                .findFirst()
                .orElseThrow(() -> lastAdmin("Make someone else an admin first."));
    }

    /**
     * SecurityConfig already limits these endpoints to admins; checked again here, from the role
     * read from the database for this request.
     */
    private static void requireAdmin(CurrentUser current) {
        if (current.role() != Role.ADMIN) {
            throw new ApiException(ErrorCode.FORBIDDEN, "Only an admin can do that.");
        }
    }

    private static ApiException lastAdmin(String detail) {
        return new ApiException(ErrorCode.LAST_ADMIN, detail);
    }
}
