package com.rankedfinance.plan;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.common.HouseholdWriteLock;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.plan.SteadyPay.ShiftPay;
import com.rankedfinance.user.HouseholdRepository;
import com.rankedfinance.user.MembershipRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/**
 * The household's income sources: lists them with what recent deposits suggest, and validates and
 * saves changes. Every write takes the household's write lock.
 */
@Service
public class IncomeSourceService {

    private static final int MAX_MATCH_KEY_LENGTH = 200;
    private static final BigDecimal MAX_AMOUNT = new BigDecimal("999999999999.99");

    private final IncomeSourceRepository sources;
    private final IncomeDepositRepository deposits;
    private final AccountRepository accounts;
    private final MembershipRepository memberships;
    private final HouseholdRepository households;
    private final HouseholdWriteLock writeLock;
    private final Clock clock;

    public IncomeSourceService(
            IncomeSourceRepository sources,
            IncomeDepositRepository deposits,
            AccountRepository accounts,
            MembershipRepository memberships,
            HouseholdRepository households,
            HouseholdWriteLock writeLock,
            Clock clock) {
        this.sources = sources;
        this.deposits = deposits;
        this.accounts = accounts;
        this.memberships = memberships;
        this.households = households;
        this.writeLock = writeLock;
        this.clock = clock;
    }

    /** As of today, by the household's clock. */
    public IncomeSourcesResponse list(UUID householdId) {
        return list(householdId, LocalDate.now(clock.withZone(households.timeZone(householdId))));
    }

    public IncomeSourcesResponse list(UUID householdId, LocalDate today) {
        List<IncomeSource> all = sources.list(householdId);
        // Shared accounts only, as everywhere in the plan.
        Map<UUID, Account> shared = new HashMap<>();
        accounts.findShared(householdId).forEach(a -> shared.put(a.id(), a));
        Map<UUID, String> earners = earnerNames(householdId, all);
        // A pattern on an account a source can't use couldn't be confirmed, so it isn't proposed.
        List<IncomeDeposit> recent =
                deposits
                        .recentDeposits(
                                householdId,
                                today.minusDays(IncomeDetector.WINDOW_DAYS - 1L),
                                today)
                        .stream()
                        .filter(d -> canBePaidInto(shared.get(d.accountId())))
                        .toList();
        return new IncomeSourcesResponse(
                households.homeCurrency(householdId),
                SteadyPay.totalMonthly(all).toPlainString(),
                all.stream().map(s -> view(s, shared, earners)).toList(),
                IncomeDetector.detect(recent, all, sources.dismissedMatchKeys(householdId)).stream()
                        .map(IncomeSourceService::view)
                        .toList());
    }

    /**
     * The display names of the sources' earners who are still in the household, by user id. Reads
     * the members only when some source names an earner.
     */
    Map<UUID, String> earnerNames(UUID householdId, List<IncomeSource> all) {
        Map<UUID, String> names = new HashMap<>();
        if (all.stream().anyMatch(s -> s.earnerUserId() != null)) {
            memberships.members(householdId).forEach(m -> names.put(m.userId(), m.displayName()));
        }
        return names;
    }

    /** {@code viewerId} is who is asking: the source's account must be one they see. */
    @Transactional
    public UUID create(UUID householdId, UUID viewerId, IncomeSourceRequest request) {
        writeLock.lock(householdId);
        BigDecimal low = optionalAmount("rangeLow", request.rangeLow(), true);
        BigDecimal high = optionalAmount("rangeHigh", request.rangeHigh(), true);
        checkRange(low, high);
        checkAccount(householdId, viewerId, request.accountId());
        checkEarner(householdId, request.earnerUserId());
        IncomeType type = parseKey("type", request.type(), IncomeType::of, "Unknown income type.");
        IncomeSource.Details details =
                new IncomeSource.Details(
                        parseName(request.name()),
                        type,
                        parseKey(
                                "schedule",
                                request.schedule(),
                                PaySchedule::of,
                                "Unknown pay schedule."),
                        amount("plannedAmount", request.plannedAmount(), false),
                        low,
                        high,
                        type.allowsExtraWork()
                                ? optionalAmount(
                                        "extraShiftAmount", request.extraShiftAmount(), false)
                                : null,
                        request.accountId(),
                        request.earnerUserId(),
                        parseMerchantKey(request.matchMerchantKey()),
                        true);
        UUID id = sources.insert(householdId, details);
        if (details.accountId() != null && details.matchMerchantKey() != null) {
            // It is income after all: if the source goes, its deposits may be proposed again.
            sources.clearDismissal(
                    householdId,
                    IncomeDetector.matchKeyOf(details.accountId(), details.matchMerchantKey()));
        }
        return id;
    }

    @Transactional
    public void update(
            UUID householdId, UUID viewerId, UUID id, IncomeSourceUpdateRequest request) {
        writeLock.lock(householdId);
        IncomeSource.Details old =
                sources.find(householdId, id).orElseThrow(IncomeSourceService::notFound).details();

        boolean clearRange = Boolean.TRUE.equals(request.clearRange());
        BigDecimal low =
                clearRange
                        ? null
                        : request.rangeLow() == null
                                ? old.rangeLow()
                                : optionalAmount("rangeLow", request.rangeLow(), true);
        BigDecimal high =
                clearRange
                        ? null
                        : request.rangeHigh() == null
                                ? old.rangeHigh()
                                : optionalAmount("rangeHigh", request.rangeHigh(), true);
        checkRange(low, high);

        UUID accountId = old.accountId();
        if (Boolean.TRUE.equals(request.clearAccount())) {
            accountId = null;
        } else if (request.accountId() != null && !request.accountId().equals(accountId)) {
            // The one it already has was allowed when it was linked; that it closed since mustn't
            // block a rename. The same goes for an earner who left.
            checkAccount(householdId, viewerId, request.accountId());
            accountId = request.accountId();
        }
        UUID earner = old.earnerUserId();
        if (Boolean.TRUE.equals(request.clearEarner())) {
            earner = null;
        } else if (request.earnerUserId() != null && !request.earnerUserId().equals(earner)) {
            checkEarner(householdId, request.earnerUserId());
            earner = request.earnerUserId();
        }

        IncomeType type =
                request.type() == null
                        ? old.type()
                        : parseKey("type", request.type(), IncomeType::of, "Unknown income type.");
        BigDecimal extraShiftAmount =
                !type.allowsExtraWork() || Boolean.TRUE.equals(request.clearExtraShiftAmount())
                        ? null
                        : request.extraShiftAmount() == null
                                ? old.extraShiftAmount()
                                : optionalAmount(
                                        "extraShiftAmount", request.extraShiftAmount(), false);
        sources.update(
                householdId,
                id,
                new IncomeSource.Details(
                        request.name() == null ? old.name() : parseName(request.name()),
                        type,
                        request.schedule() == null
                                ? old.schedule()
                                : parseKey(
                                        "schedule",
                                        request.schedule(),
                                        PaySchedule::of,
                                        "Unknown pay schedule."),
                        request.plannedAmount() == null
                                ? old.plannedAmount()
                                : amount("plannedAmount", request.plannedAmount(), false),
                        low,
                        high,
                        extraShiftAmount,
                        accountId,
                        earner,
                        request.matchMerchantKey() == null
                                ? old.matchMerchantKey()
                                : parseMerchantKey(request.matchMerchantKey()),
                        request.active() == null ? old.active() : request.active()));
    }

    @Transactional
    public void delete(UUID householdId, UUID id) {
        writeLock.lock(householdId);
        if (!sources.delete(householdId, id)) {
            throw notFound();
        }
    }

    /** Stops proposing the deposits {@code matchKey} names. Doing it twice is harmless. */
    @Transactional
    public void dismissProposal(UUID householdId, String matchKey) {
        writeLock.lock(householdId);
        String key = matchKey == null ? "" : matchKey.strip();
        if (key.isEmpty()
                || key.length() > MAX_MATCH_KEY_LENGTH
                || key.chars().anyMatch(Character::isISOControl)) {
            throw ApiException.invalidField("matchKey", "Unknown proposal.");
        }
        sources.dismiss(householdId, key);
    }

    private static IncomeSourceView view(
            IncomeSource source, Map<UUID, Account> shared, Map<UUID, String> earners) {
        IncomeSource.Details d = source.details();
        Account account = d.accountId() == null ? null : shared.get(d.accountId());
        Optional<ShiftPay> shift = SteadyPay.effectiveShiftPay(source);
        return new IncomeSourceView(
                source.id(),
                d.name(),
                d.type().key(),
                d.schedule().key(),
                money(d.plannedAmount()),
                money(SteadyPay.monthlyAmount(source)),
                money(d.rangeLow()),
                money(d.rangeHigh()),
                money(d.extraShiftAmount()),
                shift.map(s -> money(s.amount())).orElse(null),
                shift.map(ShiftPay::estimated).orElse(false),
                d.accountId(),
                account == null ? null : account.name(),
                d.earnerUserId(),
                d.earnerUserId() == null ? null : earners.get(d.earnerUserId()),
                d.matchMerchantKey(),
                d.active());
    }

    private static IncomeProposalView view(IncomeProposal p) {
        return new IncomeProposalView(
                p.matchKey(),
                p.merchantKey(),
                p.suggestedName(),
                p.accountId(),
                p.accountName(),
                p.type().key(),
                p.schedule().key(),
                money(p.suggestedPlannedAmount()),
                money(p.averageAmount()),
                money(p.rangeLow()),
                money(p.rangeHigh()),
                p.depositCount(),
                p.lastDepositDate());
    }

    /** Every amount here already has two decimals. */
    private static String money(BigDecimal amount) {
        return amount == null ? null : amount.toPlainString();
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.NOT_FOUND, "Not found.");
    }

    private static String parseName(String value) {
        String name = value == null ? "" : value.strip();
        if (name.isEmpty()) {
            throw ApiException.invalidField("name", "Name can't be blank.");
        }
        if (name.length() > IncomeDetector.MAX_NAME_LENGTH) {
            throw ApiException.invalidField(
                    "name", "Use " + IncomeDetector.MAX_NAME_LENGTH + " characters or fewer.");
        }
        if (name.chars().anyMatch(Character::isISOControl)) {
            throw ApiException.invalidField("name", "Remove the control characters.");
        }
        return name;
    }

    private static <T> T parseKey(
            String field, String value, Function<String, T> parse, String message) {
        try {
            return parse.apply(value);
        } catch (IllegalArgumentException e) {
            throw ApiException.invalidField(field, message);
        }
    }

    private static BigDecimal optionalAmount(String field, String value, boolean zeroAllowed) {
        return value == null ? null : amount(field, value, zeroAllowed);
    }

    private static BigDecimal amount(String field, String value, boolean zeroAllowed) {
        BigDecimal amount;
        try {
            amount = new BigDecimal(value.strip());
        } catch (RuntimeException e) {
            throw ApiException.invalidField(field, "Enter an amount.");
        }
        if (zeroAllowed ? amount.signum() < 0 : amount.signum() <= 0) {
            throw ApiException.invalidField(
                    field,
                    zeroAllowed
                            ? "Enter an amount of zero or more."
                            : "Enter an amount above zero.");
        }
        if (amount.stripTrailingZeros().scale() > 2 || amount.compareTo(MAX_AMOUNT) > 0) {
            throw ApiException.invalidField(field, "Enter an amount in dollars and cents.");
        }
        return amount.setScale(2);
    }

    private static void checkRange(BigDecimal low, BigDecimal high) {
        if (low != null && high != null && low.compareTo(high) > 0) {
            throw ApiException.invalidField("rangeLow", "The low end can't be above the high end.");
        }
    }

    /**
     * As the detector writes keys (upper case), so a proposal's key comes back unchanged; not run
     * through MerchantKey again, which could change one that is already a key.
     */
    private static String parseMerchantKey(String value) {
        String key = value == null ? "" : value.strip().toUpperCase(Locale.ROOT);
        if (key.isEmpty()) {
            return null;
        }
        if (key.length() > IncomeDetector.MAX_KEY_LENGTH) {
            throw ApiException.invalidField(
                    "matchMerchantKey",
                    "Use " + IncomeDetector.MAX_KEY_LENGTH + " characters or fewer.");
        }
        if (key.chars().anyMatch(Character::isISOControl)) {
            throw ApiException.invalidField("matchMerchantKey", "Remove the control characters.");
        }
        return key;
    }

    private static boolean canBePaidInto(Account account) {
        return account != null && account.closedOn() == null && account.kind() != AccountKind.DEBT;
    }

    private void checkAccount(UUID householdId, UUID viewerId, UUID accountId) {
        if (accountId == null) {
            return;
        }
        Account account = accounts.findById(householdId, viewerId, accountId).orElse(null);
        if (account == null || account.closedOn() != null) {
            throw ApiException.invalidField("accountId", "Choose one of your open accounts.");
        }
        if (account.isPrivate()) {
            // Income sources are the household's, and a private account counts toward none of it.
            throw ApiException.invalidField(
                    "accountId", "An income source can't use a private account. Share it first.");
        }
        if (!canBePaidInto(account)) {
            throw ApiException.invalidField("accountId", "Pay can't be deposited into a debt.");
        }
    }

    private void checkEarner(UUID householdId, UUID earnerUserId) {
        if (earnerUserId != null && memberships.role(householdId, earnerUserId).isEmpty()) {
            throw ApiException.invalidField("earnerUserId", "Choose someone in the household.");
        }
    }
}
