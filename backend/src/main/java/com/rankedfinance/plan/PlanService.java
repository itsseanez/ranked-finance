package com.rankedfinance.plan;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.common.UserWriteLock;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.ranks.Rank;
import com.rankedfinance.ranks.RankDefinitions;
import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** Validates and applies the user's plan choices. Every write takes the user's write lock. */
@Service
public class PlanService {

    private static final int MAX_NAME_LENGTH = 80;
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("999999999999.99");

    private final PlanRepository repository;
    private final AccountRepository accounts;
    private final RankDefinitions rankDefinitions;
    private final UserWriteLock userWriteLock;

    public PlanService(
            PlanRepository repository,
            AccountRepository accounts,
            RankDefinitions rankDefinitions,
            UserWriteLock userWriteLock) {
        this.repository = repository;
        this.accounts = accounts;
        this.rankDefinitions = rankDefinitions;
        this.userWriteLock = userWriteLock;
    }

    @Transactional
    public UUID createGoal(UUID userId, GoalRequest request) {
        userWriteLock.lock(userId);
        String name = parseName(request.name());
        BigDecimal amount = parseAmount(request.targetAmount());
        checkGoalAccount(userId, request.accountId());
        return repository.insertGoal(
                userId,
                name,
                amount,
                request.targetDate(),
                request.accountId(),
                parseRank(request.afterRank()));
    }

    @Transactional
    public void updateGoal(UUID userId, UUID id, GoalUpdateRequest request) {
        userWriteLock.lock(userId);
        PlanGoal goal = find(userId, id);
        String name = request.name() == null ? goal.name() : parseName(request.name());
        BigDecimal amount =
                request.targetAmount() == null
                        ? goal.targetAmount()
                        : parseAmount(request.targetAmount());
        LocalDate date =
                Boolean.TRUE.equals(request.clearTargetDate())
                        ? null
                        : request.targetDate() != null ? request.targetDate() : goal.targetDate();
        UUID accountId = goal.accountId();
        if (Boolean.TRUE.equals(request.clearAccount())) {
            accountId = null;
        } else if (request.accountId() != null) {
            checkGoalAccount(userId, request.accountId());
            accountId = request.accountId();
        }
        Rank afterRank = request.afterRank() == null ? null : parseRank(request.afterRank());
        repository.updateGoal(userId, id, name, amount, date, accountId);
        if (afterRank != null && afterRank != goal.afterRank()) {
            repository.moveGoal(userId, id, afterRank, Integer.MAX_VALUE);
        }
    }

    @Transactional
    public void deleteGoal(UUID userId, UUID id) {
        userWriteLock.lock(userId);
        if (!repository.deleteGoal(userId, id)) {
            throw notFound();
        }
    }

    @Transactional
    public void moveGoal(UUID userId, UUID id, GoalMoveRequest request) {
        userWriteLock.lock(userId);
        Rank afterRank = parseRank(request.afterRank());
        if (!repository.moveGoal(userId, id, afterRank, request.index())) {
            throw notFound();
        }
    }

    @Transactional
    public void setPayoffOrder(UUID userId, PayoffOrderRequest request) {
        userWriteLock.lock(userId);
        PayoffOrder order;
        try {
            order = PayoffOrder.of(request.payoffOrder());
        } catch (RuntimeException e) {
            throw ApiException.invalidField("payoffOrder", "Unknown payoff order.");
        }
        repository.setPayoffOrder(userId, order);
    }

    @Transactional
    public void setRoute(UUID userId, UUID accountId, LoanRouteRequest request) {
        userWriteLock.lock(userId);
        if (request.route() == null) {
            repository.clearRoute(userId, accountId);
            return;
        }
        LoanRoute route;
        try {
            route = LoanRoute.of(request.route());
        } catch (IllegalArgumentException e) {
            throw ApiException.invalidField("route", "Unknown route.");
        }
        BigDecimal coverBelowApr = rankDefinitions.rules().coverBelowApr();
        Account loan = accounts.findById(userId, accountId).orElseThrow(PlanService::notFound);
        if (loan.closedOn() != null
                || loan.kind() != AccountKind.DEBT
                || loan.apr() == null
                || loan.apr().compareTo(coverBelowApr) >= 0) {
            throw ApiException.invalidField(
                    "route",
                    "Only a loan under "
                            + coverBelowApr.stripTrailingZeros().toPlainString()
                            + "% can be covered.");
        }
        repository.setRoute(userId, accountId, route);
    }

    private PlanGoal find(UUID userId, UUID id) {
        return repository.goal(userId, id).orElseThrow(PlanService::notFound);
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.NOT_FOUND, "Not found.");
    }

    private static String parseName(String value) {
        String name = value == null ? "" : value.strip();
        if (name.isEmpty()) {
            throw ApiException.invalidField("name", "Name can't be blank.");
        }
        if (name.length() > MAX_NAME_LENGTH) {
            throw ApiException.invalidField(
                    "name", "Use " + MAX_NAME_LENGTH + " characters or fewer.");
        }
        if (name.chars().anyMatch(Character::isISOControl)) {
            throw ApiException.invalidField("name", "Remove the control characters.");
        }
        return name;
    }

    private static BigDecimal parseAmount(String value) {
        BigDecimal amount;
        try {
            amount = new BigDecimal(value.strip());
        } catch (RuntimeException e) {
            throw ApiException.invalidField("targetAmount", "Enter an amount.");
        }
        if (amount.signum() <= 0) {
            throw ApiException.invalidField("targetAmount", "Enter an amount above zero.");
        }
        if (amount.stripTrailingZeros().scale() > 2 || amount.compareTo(MAX_AMOUNT) > 0) {
            throw ApiException.invalidField(
                    "targetAmount", "Enter an amount in dollars and cents.");
        }
        return amount.setScale(2);
    }

    private static Rank parseRank(String key) {
        if (key == null) {
            return null;
        }
        try {
            return Rank.of(key);
        } catch (IllegalArgumentException e) {
            throw ApiException.invalidField("afterRank", "Unknown rank.");
        }
    }

    private void checkGoalAccount(UUID userId, UUID accountId) {
        if (accountId == null) {
            return;
        }
        Account account = accounts.findById(userId, accountId).orElse(null);
        if (account == null || account.closedOn() != null) {
            throw ApiException.invalidField("accountId", "Choose one of your open accounts.");
        }
        if (account.kind() == AccountKind.DEBT || account.emergencyFund()) {
            throw ApiException.invalidField(
                    "accountId", "A goal can't use your emergency fund or a debt.");
        }
    }
}
