package com.rankedfinance.accounts;

import com.rankedfinance.common.HouseholdSwitch;
import com.rankedfinance.common.HouseholdWriteLock;
import com.rankedfinance.common.Visibility;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.user.HouseholdRepository;
import com.rankedfinance.user.MembershipRepository;
import com.rankedfinance.user.Role;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * Moves an account to another household its owner belongs to: the account, its transactions,
 * snapshots, and transfer suggestions go together (the definer function move_account, V39). Both
 * households' monthly totals are recomputed for the months the account touches (AccountMoved,
 * before commit) and both re-evaluate today's rank (AccountsChanged, after commit); neither
 * household's stored rank history changes.
 *
 * <p>A linked account keeps syncing through its connection, which stays in the household it was
 * linked in: a sync finds the connection's accounts in every household and writes each one's rows
 * in its own household (ConnectionSyncer).
 */
@Service
public class AccountMove {

    private static final String SAME_PROVIDER_TRANSACTION =
            "transactions_household_provider_transaction_id_key";

    private final AccountRepository accounts;
    private final AccountInUse inUse;
    private final MembershipRepository memberships;
    private final HouseholdRepository households;
    private final HouseholdWriteLock writeLock;
    private final HouseholdSwitch householdSwitch;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public AccountMove(
            AccountRepository accounts,
            AccountInUse inUse,
            MembershipRepository memberships,
            HouseholdRepository households,
            HouseholdWriteLock writeLock,
            HouseholdSwitch householdSwitch,
            ApplicationEventPublisher events,
            Clock clock) {
        this.accounts = accounts;
        this.inUse = inUse;
        this.memberships = memberships;
        this.households = households;
        this.writeLock = writeLock;
        this.householdSwitch = householdSwitch;
        this.events = events;
        this.clock = clock;
    }

    /**
     * Moves the viewer's own account from {@code householdId} (their current household) to {@code
     * toHouseholdId}. Not their own account, or not a household they belong to: 404, as for one
     * that doesn't exist. A guest in either household: 403. The household relying on the account
     * (emergency fund, a goal, ...): 409 account_in_use. The same bank's transactions already in
     * the target household: 409 conflict. Returns the account as it now is in its new household.
     *
     * <p>Locks in the order a sync takes them, so the two never deadlock: the account's connection
     * row first (wherever the connection lives), then both households' write locks in id order.
     */
    @Transactional
    public AccountResponse move(UUID householdId, UUID viewerId, UUID id, UUID toHouseholdId) {
        return move(householdId, viewerId, id, toHouseholdId, null, false);
    }

    /**
     * Moves a person's own private accounts, together, out of a household they are leaving, being
     * removed from, or being made a guest in (PeopleService), each as {@link #move} does, with the
     * same locks, recomputes, and refusals, except:
     *
     * <ul>
     *   <li>Being a guest in the household they leave is allowed: a guest made so before Dec 23,
     *       2026 kept their private accounts, and must still be able to leave with them. A guest in
     *       the target is still refused.
     *   <li>A home and its loan that both move stay linked, so neither holds the other back. A home
     *       whose loan stays behind (a shared loan) is unlinked from it as it goes.
     *   <li>With {@code shareThere}, each arrives shared: the target is a new household of the
     *       owner's alone, where a private account would only hide from its totals and rank. The
     *       target's totals are recomputed with it shared (AccountMoved, before commit).
     * </ul>
     */
    @Transactional
    public void moveAllWithOwner(
            UUID householdId,
            UUID ownerId,
            Collection<UUID> ids,
            UUID toHouseholdId,
            boolean shareThere) {
        Set<UUID> together = Set.copyOf(ids);
        for (UUID id : ids) {
            move(householdId, ownerId, id, toHouseholdId, together, shareThere);
        }
    }

    /**
     * @param together the accounts moving with this one as their owner leaves (see {@link
     *     #moveAllWithOwner}); null for a single move, which keeps every refusal
     * @param shareThere make the account shared in the target household (see {@link
     *     #moveAllWithOwner})
     */
    private AccountResponse move(
            UUID householdId,
            UUID viewerId,
            UUID id,
            UUID toHouseholdId,
            Set<UUID> together,
            boolean shareThere) {
        boolean ownerLeaving = together != null;
        Account account = ownAccount(householdId, viewerId, id);
        if (toHouseholdId.equals(householdId)) {
            throw ApiException.invalidField(
                    "householdId", "The account is already in this household.");
        }
        Role to =
                memberships
                        .role(toHouseholdId, viewerId)
                        .orElseThrow(
                                () ->
                                        new ApiException(
                                                ErrorCode.NOT_FOUND, "Household not found."));
        Role from = memberships.role(householdId, viewerId).orElse(Role.GUEST);
        if (to == Role.GUEST || (from == Role.GUEST && !ownerLeaving)) {
            throw new ApiException(
                    ErrorCode.FORBIDDEN, "A guest can't move accounts between households.");
        }
        lockConnection(account);
        writeLock.lockAll(List.of(householdId, toHouseholdId));
        // Read again under the locks: a change that committed meanwhile may have changed it.
        account = ownAccount(householdId, viewerId, id);
        if (ownerLeaving
                && account.linkedLoanId() != null
                && !together.contains(account.linkedLoanId())) {
            // The loan stays (it's shared, so not the owner's to take), and a link can't cross
            // households, so the home goes without it.
            accounts.setLinkedLoan(householdId, id, null);
            account = ownAccount(householdId, viewerId, id);
        }
        inUse.refuseMoving(householdId, viewerId, account, ownerLeaving ? together : Set.of());
        Set<YearMonth> months = accounts.transactionMonths(householdId, id);
        try {
            accounts.move(id, toHouseholdId);
        } catch (DuplicateKeyException e) {
            // A provider transaction id is unique per household, so the target already holds
            // these transactions: the same bank is linked there too.
            if (String.valueOf(e.getMostSpecificCause().getMessage())
                    .contains(SAME_PROVIDER_TRANSACTION)) {
                throw new ApiException(
                        ErrorCode.CONFLICT,
                        "This account's bank is also linked in that household.");
            }
            throw e;
        }
        if (shareThere) {
            householdSwitch.run(
                    toHouseholdId,
                    () -> {
                        accounts.setVisibility(toHouseholdId, id, Visibility.SHARED);
                        accounts.clearSharedQuestionsAboutPrivate(toHouseholdId, id);
                    });
        }
        events.publishEvent(new AccountsChanged(householdId));
        events.publishEvent(new AccountsChanged(toHouseholdId));
        events.publishEvent(new AccountMoved(householdId, toHouseholdId, months));
        return householdSwitch.call(
                toHouseholdId,
                () ->
                        AccountService.toResponse(
                                accounts.findById(toHouseholdId, viewerId, id).orElseThrow(),
                                LocalDate.now(clock.withZone(households.timeZone(toHouseholdId))),
                                households.homeCurrency(toHouseholdId),
                                viewerId));
    }

    /** The viewer's own account (the owner, not just someone who sees it), or 404. */
    private Account ownAccount(UUID householdId, UUID viewerId, UUID id) {
        return accounts.findById(householdId, viewerId, id)
                .filter(a -> a.ownerUserId().equals(viewerId))
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Account not found."));
    }

    /**
     * Locks a linked account's connection row the way a sync of it does, in the connection's own
     * household: a moved account's connection stays where it was linked, and row-level security
     * shows it only there. Nothing to lock for a hand-entered account. Call it before any
     * household's write lock, as a sync does.
     */
    void lockConnection(Account account) {
        if (account.connectionId() == null) {
            return;
        }
        accounts.connectionHousehold(account.id())
                .ifPresent(
                        home ->
                                householdSwitch.run(
                                        home,
                                        () ->
                                                accounts.lockConnection(
                                                        home, account.connectionId())));
    }

    /**
     * Remembers a deleted linked account on its connection, in the connection's household, where a
     * sync of it looks (see AccountRepository.tombstone).
     */
    void tombstone(Account account) {
        accounts.connectionHousehold(account.id())
                .ifPresent(
                        home ->
                                householdSwitch.run(
                                        home,
                                        () ->
                                                accounts.tombstone(
                                                        home,
                                                        account.connectionId(),
                                                        account.providerAccountId())));
    }
}
