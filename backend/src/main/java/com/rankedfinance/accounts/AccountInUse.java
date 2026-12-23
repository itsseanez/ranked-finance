package com.rankedfinance.accounts;

import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.springframework.stereotype.Component;

/**
 * Refuses (409 account_in_use) to make private, or to move to another household, an account the
 * household relies on, naming what holds it. Nothing is unlinked for the person: they unlink it
 * there first, so the household never loses its emergency fund or a goal's account by surprise.
 *
 * <p>A private account can't be the emergency fund, a goal's account, a loan with a payoff route,
 * or the loan on a shared home (the rules that refuse setting those on a private account), and the
 * primary residence is the household's. A moved account leaves all of those behind, and also any
 * link between a home and its loan, which can't cross households.
 */
@Component
public class AccountInUse {

    private final AccountRepository accounts;
    private final List<AccountUses> uses;

    // Spring passes every AccountUses bean (the plan's), or an empty list when there are none.
    AccountInUse(AccountRepository accounts, List<AccountUses> uses) {
        this.accounts = accounts;
        this.uses = uses;
    }

    void refuseMakingPrivate(UUID householdId, UUID viewerId, Account account) {
        List<String> holds = common(householdId, account);
        for (Account home : accounts.propertiesLinkingLoan(householdId, account.id())) {
            if (!home.isPrivate()) {
                holds.add("the loan on " + named(home, viewerId));
            }
        }
        refuse(holds, "made private");
    }

    /**
     * @param together accounts moving with this one in the same change: a home and its loan that
     *     both move keep their link, so neither holds the other
     */
    void refuseMoving(UUID householdId, UUID viewerId, Account account, Set<UUID> together) {
        List<String> holds = common(householdId, account);
        for (Account home : accounts.propertiesLinkingLoan(householdId, account.id())) {
            if (!together.contains(home.id())) {
                holds.add("the loan on " + named(home, viewerId));
            }
        }
        if (account.linkedLoanId() != null && !together.contains(account.linkedLoanId())) {
            holds.add("linked to its loan");
        }
        refuse(holds, "moved");
    }

    private List<String> common(UUID householdId, Account account) {
        List<String> holds = new ArrayList<>();
        if (account.emergencyFund()) {
            holds.add("the emergency fund");
        }
        if (account.primaryResidence()) {
            holds.add("the primary residence");
        }
        for (AccountUses use : uses) {
            holds.addAll(use.holding(householdId, account.id()));
        }
        return holds;
    }

    /** Someone else's private home is never named. */
    private static String named(Account home, UUID viewerId) {
        boolean seen = !home.isPrivate() || viewerId.equals(home.ownerUserId());
        return seen && home.name() != null ? "\"" + home.name() + "\"" : "another property";
    }

    private static void refuse(List<String> holds, String change) {
        if (holds.isEmpty()) {
            return;
        }
        throw new ApiException(
                ErrorCode.ACCOUNT_IN_USE,
                "It's "
                        + String.join(" and ", holds)
                        + ", so it can't be "
                        + change
                        + ". Change that first.");
    }
}
