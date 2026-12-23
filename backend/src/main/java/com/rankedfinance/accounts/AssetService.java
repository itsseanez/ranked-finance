package com.rankedfinance.accounts;

import com.rankedfinance.common.HouseholdWriteLock;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.user.CurrentUser;
import com.rankedfinance.user.HouseholdRepository;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Clock;
import java.time.LocalDate;
import java.util.Optional;
import java.util.UUID;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

/**
 * Homes (valued by address or by hand), cars, and other assets. The outside lookup runs before the
 * database transaction opens, so a slow provider never holds the household's write lock.
 */
@Service
public class AssetService {

    static final String NO_ESTIMATE =
            "We couldn't find an estimate for that address. Enter a value instead.";

    private final AccountRepository accounts;
    private final AccountService accountService;
    private final UserRepository users;
    private final HouseholdRepository households;
    private final HouseholdWriteLock writeLock;
    private final TransactionTemplate transaction;
    private final ApplicationEventPublisher events;
    private final Clock clock;
    // Spring supplies Optional.empty() when no bean exists, like an optional dependency in JS.
    private final Optional<PropertyValuer> valuer;

    public AssetService(
            AccountRepository accounts,
            AccountService accountService,
            UserRepository users,
            HouseholdRepository households,
            HouseholdWriteLock writeLock,
            PlatformTransactionManager transactionManager,
            ApplicationEventPublisher events,
            Clock clock,
            Optional<PropertyValuer> valuer) {
        this.accounts = accounts;
        this.accountService = accountService;
        this.users = users;
        this.households = households;
        this.writeLock = writeLock;
        this.transaction = new TransactionTemplate(transactionManager);
        this.events = events;
        this.clock = clock;
        this.valuer = valuer;
    }

    /** Today in the household's time zone, never the server's. */
    LocalDate today(UUID householdId) {
        return LocalDate.now(clock.withZone(households.timeZone(householdId)));
    }

    /** The lookup is US-only (design.md): off without a key, and off in a Canadian household. */
    boolean canLookUp(UUID householdId) {
        return valuer.isPresent() && "USD".equals(households.homeCurrency(householdId));
    }

    /** True when any lookup is configured, whatever the owner's currency. */
    boolean hasValuer() {
        return valuer.isPresent();
    }

    public AssetOptionsResponse options(UUID householdId) {
        return new AssetOptionsResponse(canLookUp(householdId));
    }

    public PropertyEstimateResponse estimate(UUID householdId, String address) {
        PropertyEstimate e = lookup(householdId, address);
        return new PropertyEstimateResponse(
                money(e.value()),
                e.low() == null ? null : money(e.low()),
                e.high() == null ? null : money(e.high()));
    }

    public AccountResponse create(CurrentUser user, CreateAssetRequest request) {
        UUID householdId = user.householdId();
        UUID viewerId = user.id();
        AccountKind kind = parseKind(request.kind());
        String visibility = AccountService.parseVisibility(request.visibility());
        AccountService.checkName("name", request.name());
        AccountService.checkName("address", request.address());
        if (request.name().isBlank()) {
            throw ApiException.invalidField("name", "Name can't be blank.");
        }
        String address = AccountService.blankToNull(request.address());
        BigDecimal typed = parseValue(request.value());
        if (kind == AccountKind.OTHER_ASSET) {
            if (address != null) {
                throw ApiException.invalidField("address", "Only a home has an address.");
            }
            if (request.linkedLoanId() != null) {
                throw ApiException.invalidField(
                        "linkedLoanId", "Only a home can have a linked loan.");
            }
            if (typed == null) {
                throw ApiException.invalidField("value", "Enter a value.");
            }
        }
        if (request.linkedLoanId() != null) {
            accountService.requireLinkableLoan(
                    householdId, viewerId, request.linkedLoanId(), null, visibility);
        }
        PropertyEstimate estimate = null;
        if (kind == AccountKind.PROPERTY && typed == null) {
            if (address == null) {
                throw ApiException.invalidField("address", "Enter an address or a value.");
            }
            estimate = lookup(householdId, address);
        }
        PropertyEstimate looked = estimate;
        LocalDate today = today(householdId);
        BigDecimal balance = looked == null ? typed : scale(looked.value());
        ValuationSource source =
                kind == AccountKind.OTHER_ASSET
                        ? null
                        : looked == null ? ValuationSource.MANUAL : ValuationSource.ESTIMATE;
        UUID id =
                transaction.execute(
                        status -> {
                            writeLock.lock(householdId);
                            // Heard after the commit (the rank evaluation), never on a rollback.
                            events.publishEvent(new AccountsChanged(householdId));
                            UUID created =
                                    accounts.insertAsset(
                                            householdId,
                                            viewerId,
                                            new NewAsset(
                                                    request.name().strip(),
                                                    kind,
                                                    households.homeCurrency(householdId),
                                                    UpdateReminders.defaultFor(kind, source),
                                                    address,
                                                    source,
                                                    looked == null ? null : scale(looked.low()),
                                                    looked == null ? null : scale(looked.high()),
                                                    source == null ? null : today,
                                                    request.linkedLoanId(),
                                                    visibility));
                            accounts.upsertSnapshot(householdId, created, today, balance);
                            // A new home ends "I don't own my home", so Legend asks again.
                            if (kind == AccountKind.PROPERTY) {
                                users.setOwnsNoHome(viewerId, false);
                            }
                            return created;
                        });
        return accountService.get(householdId, viewerId, id);
    }

    /** Looks the home up again and returns it to the estimate (to undo a typed value). */
    public AccountResponse revalue(UUID householdId, UUID viewerId, UUID id) {
        Account account =
                accounts.findById(householdId, viewerId, id)
                        .orElseThrow(
                                () -> new ApiException(ErrorCode.NOT_FOUND, "Account not found."));
        if (account.kind() != AccountKind.PROPERTY
                || account.address() == null
                || account.closedOn() != null) {
            throw new ApiException(
                    ErrorCode.CONFLICT, "Only an open home with an address can be revalued.");
        }
        applyEstimate(householdId, id, lookup(householdId, account.address()), false);
        return accountService.get(householdId, viewerId, id);
    }

    /**
     * Revalues one estimated home of the household for the monthly refresh, private or shared.
     * Returns false (and changes nothing) when the provider has no estimate; an outage throws.
     */
    boolean refresh(UUID householdId, UUID id) {
        Account account = accounts.findForJob(householdId, id).orElse(null);
        if (account == null
                || account.valuationSource() != ValuationSource.ESTIMATE
                || account.address() == null
                || !canLookUp(householdId)) {
            return false;
        }
        // Recorded before the call, so a failure or an empty answer waits until tomorrow.
        LocalDate today = today(householdId);
        transaction.executeWithoutResult(
                status -> {
                    writeLock.lock(householdId);
                    accounts.setValuationAttempt(householdId, id, today);
                });
        Optional<PropertyEstimate> estimate = valuer.get().estimate(account.address());
        estimate.ifPresent(e -> applyEstimate(householdId, id, e, true));
        return estimate.isPresent();
    }

    /**
     * Writes the estimate as today's value. For the refresh ({@code onlyIfStillEstimate}), the
     * source is read again under the lock: the lookup ran outside it, and a value the owner typed
     * meanwhile wins.
     */
    private void applyEstimate(
            UUID householdId, UUID id, PropertyEstimate e, boolean onlyIfStillEstimate) {
        LocalDate today = today(householdId);
        transaction.executeWithoutResult(
                status -> {
                    writeLock.lock(householdId);
                    if (onlyIfStillEstimate
                            && accounts.valuationSource(householdId, id)
                                    != ValuationSource.ESTIMATE) {
                        return;
                    }
                    accounts.setValuation(
                            householdId,
                            id,
                            ValuationSource.ESTIMATE,
                            scale(e.low()),
                            scale(e.high()),
                            today,
                            UpdateReminders.defaultFor(
                                    AccountKind.PROPERTY, ValuationSource.ESTIMATE));
                    accounts.upsertSnapshot(householdId, id, today, scale(e.value()));
                    events.publishEvent(new AccountsChanged(householdId));
                });
    }

    private PropertyEstimate lookup(UUID householdId, String address) {
        if (!canLookUp(householdId)) {
            throw new ApiException(
                    ErrorCode.PROVIDER_NOT_CONFIGURED,
                    "Home lookup by address isn't available. Enter a value instead.");
        }
        PropertyValuer v =
                valuer.orElseThrow(
                        () ->
                                new ApiException(
                                        ErrorCode.PROVIDER_NOT_CONFIGURED,
                                        "Home lookup by address isn't set up. Enter a value instead."));
        return v.estimate(address)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, NO_ESTIMATE));
    }

    private static AccountKind parseKind(String value) {
        if ("property".equals(value)) {
            return AccountKind.PROPERTY;
        }
        if ("other_asset".equals(value)) {
            return AccountKind.OTHER_ASSET;
        }
        throw ApiException.invalidField("kind", "Use property or other_asset.");
    }

    private static BigDecimal parseValue(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        BigDecimal value = AccountService.parseMoney("value", text);
        if (value.signum() < 0) {
            throw ApiException.invalidField("value", "Can't be negative.");
        }
        return value;
    }

    private static BigDecimal scale(BigDecimal value) {
        return value == null ? null : value.setScale(2, RoundingMode.HALF_UP);
    }

    private static String money(BigDecimal value) {
        return scale(value).toPlainString();
    }
}
