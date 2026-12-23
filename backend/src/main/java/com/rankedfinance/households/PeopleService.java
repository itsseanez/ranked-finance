package com.rankedfinance.households;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountMove;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.AccountService;
import com.rankedfinance.common.HouseholdSwitch;
import com.rankedfinance.common.HouseholdWriteLock;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.sync.Connection;
import com.rankedfinance.sync.ConnectionRepository;
import com.rankedfinance.sync.ConnectionService;
import com.rankedfinance.sync.DisconnectAccounts;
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
 * a shared account here, stay with the household under an admin; their private accounts there are
 * deleted permanently (a bank with only those on it is removed at Plaid too) or, when leaving,
 * moved to another of their households. A bank whose accounts all moved with them stays theirs, and
 * brings no new accounts into the household (ConnectionSyncer). The household's net worth history
 * and rank history don't change.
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
    private final AccountService accountService;
    private final AccountMove accountMove;
    private final ConnectionRepository connections;
    private final ConnectionService connectionService;
    private final HouseholdDataRepository householdData;
    private final HouseholdWriteLock writeLock;
    private final HouseholdSwitch householdSwitch;
    private final TransactionTemplate transaction;

    PeopleService(
            HouseholdRepository households,
            MembershipRepository memberships,
            UserRepository users,
            AccountRepository accounts,
            AccountService accountService,
            AccountMove accountMove,
            ConnectionRepository connections,
            ConnectionService connectionService,
            HouseholdDataRepository householdData,
            HouseholdWriteLock writeLock,
            HouseholdSwitch householdSwitch,
            PlatformTransactionManager transactionManager) {
        this.households = households;
        this.memberships = memberships;
        this.users = users;
        this.accounts = accounts;
        this.accountService = accountService;
        this.accountMove = accountMove;
        this.connections = connections;
        this.connectionService = connectionService;
        this.householdData = householdData;
        this.writeLock = writeLock;
        this.householdSwitch = householdSwitch;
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
        List<PersonResponse> people =
                memberships.members(household.id()).stream()
                        .map(
                                m ->
                                        new PersonResponse(
                                                m.userId(),
                                                m.displayName(),
                                                m.role(),
                                                m.userId().equals(current.id())))
                        .toList();
        return new HouseholdDetailsResponse(
                household.id(),
                household.name(),
                household.timeZone() == null ? null : household.timeZone().getId(),
                household.homeCurrency(),
                people);
    }

    /** Renames the household and/or sets its time zone (null leaves one as it is). Admin only. */
    HouseholdDetailsResponse update(CurrentUser current, String name, ZoneId timeZone) {
        requireAdmin(current);
        transaction.executeWithoutResult(
                tx -> {
                    if (name != null) {
                        households.rename(current.householdId(), name);
                    }
                    if (timeZone != null) {
                        households.setTimeZone(current.householdId(), timeZone.getId());
                    }
                });
        return details(current);
    }

    /** Admin only. Someone not in the household: 404. Demoting the last admin: 409 last_admin. */
    void changeRole(CurrentUser current, UUID personId, Role role) {
        requireAdmin(current);
        UUID household = current.householdId();
        transaction.executeWithoutResult(
                tx -> {
                    writeLock.lock(household);
                    // Again under the lock: the caller may have been demoted meanwhile.
                    requireStillAdmin(household, current.id());
                    Role now = roleOf(household, personId);
                    if (now == Role.ADMIN
                            && role != Role.ADMIN
                            && memberships.adminCount(household) == 1) {
                        throw lastAdmin("Make someone else an admin first.");
                    }
                    memberships.setRole(household, personId, role);
                });
    }

    /**
     * Removes someone else from the household (removing yourself is leaving: {@link #leave}). Their
     * shared accounts (and the banks holding one) go to the admin removing them; their private
     * accounts here are deleted. Their access ends on their next request (CurrentHouseholdFilter).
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
     * accounts and banks. Their private accounts there are deleted, or moved to {@code
     * movePrivateTo}, another household of theirs. The last admin can't leave (409 last_admin):
     * they make someone else admin first, or, alone, delete the household.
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
        endMembership(household, person, heir, movePrivateTo);
        UUID next =
                movePrivateTo != null
                        ? movePrivateTo
                        : memberships.householdsOf(person).stream()
                                .map(MembershipRepository.Membership::householdId)
                                .findFirst()
                                .orElse(null);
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
     * Ends a person's membership: their banks with only their private accounts on them are removed
     * at the provider first (when the accounts aren't moving), then, in one transaction, their
     * private accounts are moved or deleted, their shared accounts (and the banks they linked that
     * still have one here) go to {@code heir}, and their membership row is deleted.
     */
    private void endMembership(UUID household, UUID person, UUID heir, UUID movePrivateTo) {
        if (movePrivateTo == null) {
            for (Connection c : privateOnlyBanks(household, person)) {
                connectionService.disconnect(
                        household, person, false, c.id(), DisconnectAccounts.DELETE);
            }
        }
        transaction.executeWithoutResult(
                tx -> {
                    List<Account> privateAccounts = privateAccounts(household, person);
                    // The order a sync locks in: the accounts' connections (each in its own
                    // household), then the households, in id order.
                    privateAccounts.stream()
                            .filter(a -> a.connectionId() != null)
                            .sorted(Comparator.comparing(a -> a.connectionId().toString()))
                            .forEach(this::lockConnection);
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
                    for (Account account : privateAccounts(household, person)) {
                        if (movePrivateTo != null) {
                            accountMove.move(household, person, account.id(), movePrivateTo);
                        } else {
                            accountService.delete(household, person, account.id());
                        }
                    }
                    accounts.reassignShared(household, person, heir);
                    // Only banks with a shared account left here; the rest stay the person's
                    // (ConnectionSyncer brings in no new accounts for a linker who left).
                    connections.reassignLinkerOfShared(household, person, heir);
                    memberships.remove(household, person);
                });
    }

    /** The person's own private accounts in the household. */
    private List<Account> privateAccounts(UUID household, UUID person) {
        return accounts.findAll(household, person).stream()
                .filter(a -> a.isPrivate() && person.equals(a.ownerUserId()))
                .toList();
    }

    /**
     * The live banks the person linked here whose every account is one of their private accounts in
     * this household: deleting those accounts leaves the bank with nothing, so it is removed at the
     * provider too. A bank with a shared account, or an account moved to another household, stays
     * with the household.
     */
    private List<Connection> privateOnlyBanks(UUID household, UUID person) {
        List<Connection> banks = new ArrayList<>();
        for (Connection c : connections.findAll(household)) {
            if (REMOVED.equals(c.status()) || !person.equals(c.linkedByUserId())) {
                continue;
            }
            if (!accounts.connectionAccountHouseholds(c.id()).equals(List.of(household))) {
                continue;
            }
            List<Account> on = accounts.findOnConnectionForJob(household, c.id());
            if (!on.isEmpty()
                    && on.stream().allMatch(a -> a.isPrivate() && person.equals(a.ownerUserId()))) {
                banks.add(c);
            }
        }
        return banks;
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
