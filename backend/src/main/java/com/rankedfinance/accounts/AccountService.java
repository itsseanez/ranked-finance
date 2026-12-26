package com.rankedfinance.accounts;

import com.rankedfinance.common.HouseholdWriteLock;
import com.rankedfinance.common.Visibility;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.user.CurrentUser;
import com.rankedfinance.user.HouseholdRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class AccountService {

    private static final BigDecimal HUNDRED = new BigDecimal("100");

    private final AccountRepository accounts;
    private final AccountMerge merge;
    private final AccountMove move;
    private final AccountInUse inUse;
    private final HouseholdRepository households;
    private final HouseholdWriteLock writeLock;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public AccountService(
            AccountRepository accounts,
            AccountMerge merge,
            AccountMove move,
            AccountInUse inUse,
            HouseholdRepository households,
            HouseholdWriteLock writeLock,
            ApplicationEventPublisher events,
            Clock clock) {
        this.accounts = accounts;
        this.merge = merge;
        this.move = move;
        this.inUse = inUse;
        this.households = households;
        this.writeLock = writeLock;
        this.events = events;
        this.clock = clock;
    }

    /**
     * Starts a write: takes the household's write lock (see HouseholdWriteLock) and announces the
     * change. The announcement reaches its after-commit listeners only if this transaction commits.
     */
    private void startWrite(UUID householdId) {
        writeLock.lock(householdId);
        events.publishEvent(new AccountsChanged(householdId));
    }

    /** Today in the household's time zone, never the server's. */
    private LocalDate today(UUID householdId) {
        return LocalDate.now(clock.withZone(households.timeZone(householdId)));
    }

    public List<AccountResponse> list(UUID householdId, UUID viewerId) {
        LocalDate today = today(householdId);
        String home = households.homeCurrency(householdId);
        // Open accounts first (false sorts before true), then institution and name.
        return accounts.findAll(householdId, viewerId).stream()
                .sorted(
                        Comparator.comparing((Account a) -> a.closedOn() != null)
                                .thenComparing(
                                        a -> a.institutionName() == null ? "" : a.institutionName(),
                                        String.CASE_INSENSITIVE_ORDER)
                                .thenComparing(Account::name, String.CASE_INSENSITIVE_ORDER))
                .map(a -> toResponse(a, today, home, viewerId))
                .toList();
    }

    /** The accounts on one connection, oldest first, for the screen straight after linking. */
    public List<AccountResponse> listByConnection(
            UUID householdId, UUID viewerId, UUID connectionId) {
        LocalDate today = today(householdId);
        String home = households.homeCurrency(householdId);
        return accounts.findByConnection(householdId, viewerId, connectionId).stream()
                .map(a -> toResponse(a, today, home, viewerId))
                .toList();
    }

    public AccountHealthResponse health(UUID householdId, UUID viewerId) {
        AccountHealth health =
                AccountHealth.summarize(
                        accounts.findAll(householdId, viewerId),
                        accounts.connectionFlags(householdId),
                        today(householdId));
        return new AccountHealthResponse(health.upToDate(), health.needsAttention());
    }

    public List<AccountMatch> matches(
            UUID householdId, UUID viewerId, CreateManualAccountRequest request) {
        Account candidate =
                new Account(
                        null,
                        AccountSource.MANUAL,
                        request.name(),
                        request.institutionName(),
                        parseMask(request.mask()),
                        parseKind(request.kind()),
                        households.homeCurrency(householdId),
                        null,
                        null,
                        UpdateReminder.MONTHLY,
                        false,
                        null,
                        null,
                        null,
                        0,
                        null,
                        null,
                        null,
                        true,
                        false,
                        false,
                        null,
                        null);
        return DuplicateAccountMatcher.matches(candidate, accounts.findAll(householdId, viewerId))
                .stream()
                .map(a -> new AccountMatch(a.id(), a.name()))
                .toList();
    }

    // @Transactional makes both writes commit together or not at all, like a DB transaction
    // wrapped around this method: an exception rolls everything back. Every write method takes the
    // household's write lock first (see HouseholdWriteLock), so it never interleaves with a sync or
    // refresh.
    @Transactional
    public AccountResponse createManual(CurrentUser user, CreateManualAccountRequest request) {
        UUID householdId = user.householdId();
        UUID viewerId = user.id();
        String visibility = parseVisibility(request.visibility());
        startWrite(householdId);
        checkName("name", request.name());
        checkName("institutionName", request.institutionName());
        String home = households.homeCurrency(householdId);
        if (request.currency() != null && !request.currency().equals(home)) {
            throw ApiException.invalidField(
                    "currency",
                    "Hand-entered accounts use your home currency until currency support arrives.");
        }
        String mask = parseMask(request.mask());
        AccountKind kind = parseKind(request.kind());
        BigDecimal balance = parseMoney("balance", request.balance());
        if (kind != AccountKind.CASH && balance.signum() < 0) {
            throw ApiException.invalidField("balance", "Only cash can be negative.");
        }
        BigDecimal apr = parseApr(request.apr());
        if (kind == AccountKind.DEBT && apr == null) {
            throw ApiException.invalidField("apr", "A debt needs an interest rate.");
        }
        DebtType debtType = parseNewDebtType(kind, request.debtType());
        BigDecimal minimumPayment = parseOptionalMoney("minimumPayment", request.minimumPayment());
        UpdateReminder reminder =
                request.updateReminder() == null
                        ? UpdateReminder.MONTHLY
                        : parseReminder(request.updateReminder());
        UUID id =
                accounts.insertManual(
                        householdId,
                        viewerId,
                        new NewManualAccount(
                                request.name().strip(),
                                blankToNull(request.institutionName()),
                                mask,
                                kind,
                                home,
                                apr,
                                minimumPayment,
                                reminder,
                                debtType,
                                visibility));
        accounts.upsertSnapshot(householdId, id, today(householdId), balance);
        return respond(householdId, viewerId, id);
    }

    @Transactional
    public AccountResponse setBalance(
            UUID householdId, UUID viewerId, UUID id, BalanceRequest request) {
        startWrite(householdId);
        Account account = find(householdId, viewerId, id);
        requireOpenManual(account);
        BigDecimal balance = parseMoney("balance", request.balance());
        if (account.kind() != AccountKind.CASH && balance.signum() < 0) {
            throw ApiException.invalidField("balance", "Only cash can be negative.");
        }
        accounts.upsertSnapshot(householdId, id, today(householdId), balance);
        if (account.kind() == AccountKind.PROPERTY) {
            // A typed value overrides the estimate until the owner asks for the estimate again.
            accounts.setValuation(
                    householdId,
                    id,
                    ValuationSource.MANUAL,
                    null,
                    null,
                    today(householdId),
                    UpdateReminders.defaultFor(AccountKind.PROPERTY, ValuationSource.MANUAL));
        }
        return respond(householdId, viewerId, id);
    }

    public AccountResponse get(UUID householdId, UUID viewerId, UUID id) {
        return respond(householdId, viewerId, id);
    }

    /**
     * A loan against a home must be one of the viewer's open debt accounts, and no other property
     * may already link it. {@code propertyId} is the property being edited (null when creating), so
     * linking its own loan again is fine.
     */
    void requireLinkableLoan(
            UUID householdId,
            UUID viewerId,
            UUID loanId,
            UUID propertyId,
            String propertyVisibility) {
        Account loan = accounts.findById(householdId, viewerId, loanId).orElse(null);
        if (loan == null || loan.kind() != AccountKind.DEBT || loan.closedOn() != null) {
            throw ApiException.invalidField(
                    "linkedLoanId", "Choose one of your open debt accounts.");
        }
        // A shared home's equity is the household's, so it can't subtract a balance only one
        // person may see.
        if (loan.isPrivate() && Visibility.SHARED.equals(propertyVisibility)) {
            throw ApiException.invalidField(
                    "linkedLoanId", "A shared home can't be linked to a private loan.");
        }
        // Re-saving a property with the loan it already has is never a conflict, even in old data
        // where another property shares it.
        if (propertyId != null
                && accounts.findById(householdId, viewerId, propertyId)
                        .map(p -> loanId.equals(p.linkedLoanId()))
                        .orElse(false)) {
            return;
        }
        accounts.findPropertyLinkedTo(householdId, viewerId, loanId, propertyId)
                .ifPresent(
                        other -> {
                            // Someone else's private home is never named.
                            boolean seen =
                                    !other.isPrivate() || viewerId.equals(other.ownerUserId());
                            String name =
                                    other.name() == null || !seen
                                            ? "another property"
                                            : other.name();
                            throw ApiException.invalidField(
                                    "linkedLoanId", "This loan is already linked to " + name + ".");
                        });
    }

    @Transactional
    public AccountResponse update(
            UUID householdId, UUID viewerId, UUID id, UpdateAccountRequest request) {
        startWrite(householdId);
        Account account = find(householdId, viewerId, id);
        if (account.closedOn() != null) {
            throw new ApiException(ErrorCode.CONFLICT, "Closed accounts can't be changed.");
        }
        if (account.source() == AccountSource.PROVIDER) {
            return updateLinked(householdId, viewerId, account, request);
        }
        if (request.kind() != null) {
            throw new ApiException(
                    ErrorCode.CONFLICT, "Only a linked account's type can be changed.");
        }
        if (request.linkedLoanId() != null) {
            if (account.kind() != AccountKind.PROPERTY) {
                throw ApiException.invalidField(
                        "linkedLoanId", "Only a property can have a linked loan.");
            }
            requireLinkableLoan(
                    householdId, viewerId, request.linkedLoanId(), id, account.visibility());
            accounts.setLinkedLoan(householdId, id, request.linkedLoanId());
        }
        String name = account.name();
        if (request.name() != null) {
            if (request.name().isBlank()) {
                throw ApiException.invalidField("name", "Name can't be blank.");
            }
            checkName("name", request.name());
            name = request.name().strip();
        }
        checkName("institutionName", request.institutionName());
        String mask = request.mask() == null ? account.mask() : parseMask(request.mask());
        BigDecimal apr = request.apr() == null ? account.apr() : parseApr(request.apr());
        if (account.kind() == AccountKind.DEBT
                && account.source() == AccountSource.MANUAL
                && apr == null) {
            throw ApiException.invalidField("apr", "A debt needs an interest rate.");
        }
        accounts.update(
                householdId,
                id,
                name,
                request.institutionName() == null
                        ? account.institutionName()
                        : blankToNull(request.institutionName()),
                mask,
                apr,
                request.minimumPayment() == null
                        ? account.minimumPayment()
                        : parseOptionalMoney("minimumPayment", request.minimumPayment()),
                request.updateReminder() == null
                        ? account.updateReminder()
                        : parseReminder(request.updateReminder()),
                request.hidden() == null ? account.hidden() : request.hidden());
        applyFacts(householdId, viewerId, id, request);
        return respond(householdId, viewerId, id);
    }

    /** A linked account's other fields come from the bank, so only these four can change. */
    private AccountResponse updateLinked(
            UUID householdId, UUID viewerId, Account account, UpdateAccountRequest r) {
        if (r.institutionName() != null
                || r.mask() != null
                || r.minimumPayment() != null
                || r.updateReminder() != null) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "A linked account's details come from the bank and can't be changed.");
        }
        String name = account.name();
        if (r.name() != null) {
            if (r.name().isBlank()) {
                throw ApiException.invalidField("name", "Name can't be blank.");
            }
            checkName("name", r.name());
            name = r.name().strip();
        }
        AccountKind kind = r.kind() == null ? null : parseKind(r.kind());
        accounts.update(
                householdId,
                account.id(),
                name,
                account.institutionName(),
                account.mask(),
                r.apr() == null ? account.apr() : parseApr(r.apr()),
                account.minimumPayment(),
                account.updateReminder(),
                r.hidden() == null ? account.hidden() : r.hidden());
        if (kind != null) {
            // Marks the kind as the owner's, so the next sync keeps it.
            accounts.setKindByOwner(householdId, account.id(), kind);
        }
        applyFacts(householdId, viewerId, account.id(), r);
        return respond(householdId, viewerId, account.id());
    }

    /**
     * Sets the four rank facts the request carries (a null field is unchanged), checking each
     * against the account as it is now so a wrong one is a 400 on its own field rather than a
     * database error. Runs after any kind change, so it sees the new kind.
     */
    private void applyFacts(UUID householdId, UUID viewerId, UUID id, UpdateAccountRequest r) {
        if (r.debtType() == null
                && r.paysInFull() == null
                && r.emergencyFund() == null
                && r.primaryResidence() == null
                && r.monthlyContribution() == null
                && r.taxTreatment() == null) {
            return;
        }
        Account a = find(householdId, viewerId, id);
        DebtType debtType = a.debtType();
        if (r.debtType() != null) {
            if (a.kind() != AccountKind.DEBT) {
                throw ApiException.invalidField("debtType", "Only a debt has a debt type.");
            }
            debtType = parseDebtType(r.debtType());
        }
        boolean paysInFull = r.paysInFull() == null ? a.paysInFull() : r.paysInFull();
        if (r.paysInFull() == null && debtType != DebtType.CARD) {
            // The card became something else, so "paid in full each month" no longer applies.
            paysInFull = false;
        }
        if (paysInFull && debtType != DebtType.CARD) {
            throw ApiException.invalidField(
                    "paysInFull", "Only a credit card can be marked as paid in full.");
        }
        boolean emergencyFund = r.emergencyFund() == null ? a.emergencyFund() : r.emergencyFund();
        if (emergencyFund && a.kind() != AccountKind.CASH) {
            throw ApiException.invalidField(
                    "emergencyFund", "Only a cash account can be your emergency fund.");
        }
        if (Boolean.TRUE.equals(r.emergencyFund()) && a.isPrivate()) {
            // The emergency fund is the household's, and a private account counts toward none of
            // its totals or its rank.
            throw ApiException.invalidField(
                    "emergencyFund",
                    "A private account can't be the emergency fund. Share it first.");
        }
        if (Boolean.TRUE.equals(r.primaryResidence()) && a.kind() != AccountKind.PROPERTY) {
            throw ApiException.invalidField(
                    "primaryResidence", "Only a property can be your primary residence.");
        }
        if (Boolean.TRUE.equals(r.primaryResidence()) && a.isPrivate()) {
            throw ApiException.invalidField("primaryResidence", PRIVATE_RESIDENCE);
        }
        BigDecimal contribution = a.monthlyContribution();
        if (r.monthlyContribution() != null) {
            if (!INVESTING_KINDS.contains(a.kind())) {
                throw ApiException.invalidField(
                        "monthlyContribution",
                        "Only an investment, retirement, or HSA account has contributions.");
            }
            contribution = parseOptionalMoney("monthlyContribution", r.monthlyContribution());
            // Zero means "none", not a figure to add to the detected transfers.
            if (contribution != null && contribution.signum() == 0) {
                contribution = null;
            }
        }
        if (r.taxTreatment() != null) {
            if (a.kind() != AccountKind.RETIREMENT) {
                throw ApiException.invalidField(
                        "taxTreatment", "Only a retirement account has a tax treatment.");
            }
            if (!Set.of(TaxTreatment.PRE_TAX, TaxTreatment.ROTH).contains(r.taxTreatment())) {
                throw ApiException.invalidField(
                        "taxTreatment", "Tax treatment is pre_tax or roth.");
            }
        }
        accounts.setFacts(householdId, id, debtType, paysInFull, emergencyFund, contribution);
        if (r.taxTreatment() != null) {
            accounts.setTaxTreatment(householdId, id, r.taxTreatment());
        }
        if (r.primaryResidence() != null) {
            accounts.setPrimaryResidence(householdId, id, r.primaryResidence());
            if (r.primaryResidence()) {
                households.setOwnsNoHome(householdId, false);
            }
        }
    }

    // The residence is the household's, and a private account counts toward none of its totals.
    private static final String PRIVATE_RESIDENCE =
            "A private property can't be the household's primary residence. Share it first.";

    /**
     * Answers "which property do you live in?". An open property the viewer sees becomes the
     * primary residence; ownsNoHome true means "I don't own my home", which clears the flag.
     * Exactly one of the two must be given. Each answer clears the other.
     */
    @Transactional
    public void setResidence(UUID householdId, UUID viewerId, ResidenceRequest request) {
        UUID id = request.accountId();
        boolean noHome = Boolean.TRUE.equals(request.ownsNoHome());
        if ((id != null) == noHome) {
            throw ApiException.invalidField(
                    "accountId", "Choose a property or say you don't own your home.");
        }
        startWrite(householdId);
        if (id == null) {
            accounts.clearPrimaryResidence(householdId);
            households.setOwnsNoHome(householdId, true);
            return;
        }
        Account a = accounts.findById(householdId, viewerId, id).orElse(null);
        if (a == null || a.kind() != AccountKind.PROPERTY || a.closedOn() != null) {
            throw ApiException.invalidField("accountId", "Choose one of your open properties.");
        }
        if (a.isPrivate()) {
            throw ApiException.invalidField("accountId", PRIVATE_RESIDENCE);
        }
        accounts.setPrimaryResidence(householdId, id, true);
        households.setOwnsNoHome(householdId, false);
    }

    /**
     * Answers "is this the same as …?". Null clears the question so the account counts; a manual
     * account's id folds the linked account into it, and the manual account is what's left.
     */
    @Transactional
    public AccountResponse sameAs(UUID householdId, UUID viewerId, UUID id, SameAsRequest request) {
        startWrite(householdId);
        Account linked = find(householdId, viewerId, id);
        if (request.manualAccountId() == null) {
            accounts.setPossibleDuplicateOf(householdId, id, null);
            return respond(householdId, viewerId, id);
        }
        Account manual = find(householdId, viewerId, request.manualAccountId());
        if (linked.kind() != manual.kind()) {
            throw new ApiException(
                    ErrorCode.CONFLICT, "Only accounts of the same type can be merged.");
        }
        if (!linked.currency().equals(manual.currency())) {
            throw new ApiException(
                    ErrorCode.CONFLICT, "Only accounts in the same currency can be merged.");
        }
        if (linked.closedOn() != null || manual.closedOn() != null) {
            throw new ApiException(ErrorCode.CONFLICT, "Closed accounts can't be merged.");
        }
        // A merge keeps the manual account's visibility, so folding a shared account into a
        // private one would take it out of the household; only its owner may do that, by making it
        // private first.
        if (!linked.visibility().equals(manual.visibility())) {
            throw new ApiException(
                    ErrorCode.CONFLICT,
                    "Only accounts that are both shared or both private can be merged.");
        }
        // The two may have different owners: sync finds a connection's accounts and rows by
        // household and connection, not by person. The merged account takes the linked one's
        // owner (who linked the bank), so the feed stays theirs (AccountMerge).
        // Throws conflict unless id is linked and the other is manual.
        merge.mergeLinkedIntoManual(householdId, id, manual.id());
        return respond(householdId, viewerId, manual.id());
    }

    /**
     * Makes the viewer's own account private or shares it again; anyone else gets 404, as for an
     * account that doesn't exist. The account's whole history moves out of or into the household
     * totals: the months it touches are recomputed before commit (AccountVisibilityChanged), and
     * today's rank is re-evaluated after it (AccountsChanged). Stored rank days and rank history
     * are never rewritten. An account the household relies on can't be made private (409
     * account_in_use, naming what holds it); nothing is unlinked for the person.
     */
    @Transactional
    public AccountResponse setVisibility(
            UUID householdId, UUID viewerId, UUID id, VisibilityRequest request) {
        String visibility = parseVisibility(request.visibility());
        startWrite(householdId);
        Account account = find(householdId, viewerId, id);
        if (!account.ownerUserId().equals(viewerId)) {
            throw new ApiException(ErrorCode.NOT_FOUND, "Account not found.");
        }
        if (account.visibility().equals(visibility)) {
            return respond(householdId, viewerId, id);
        }
        if (Visibility.PRIVATE.equals(visibility)) {
            inUse.refuseMakingPrivate(householdId, viewerId, account);
        }
        Set<YearMonth> months = accounts.transactionMonths(householdId, id);
        accounts.setVisibility(householdId, id, visibility);
        accounts.clearSharedQuestionsAboutPrivate(householdId, id);
        events.publishEvent(new AccountVisibilityChanged(householdId, months));
        return respond(householdId, viewerId, id);
    }

    @Transactional
    public AccountResponse close(UUID householdId, UUID viewerId, UUID id, LocalDate closedOn) {
        startWrite(householdId);
        find(householdId, viewerId, id);
        if (closedOn.isAfter(today(householdId))) {
            throw ApiException.invalidField("closedOn", "The close date can't be in the future.");
        }
        accounts.setClosedOn(householdId, id, closedOn);
        return respond(householdId, viewerId, id);
    }

    @Transactional
    public AccountResponse reopen(UUID householdId, UUID viewerId, UUID id) {
        startWrite(householdId);
        Account account = find(householdId, viewerId, id);
        if (account.closedByProvider()) {
            // The bank no longer sends it, so it carries on as hand-entered with its last balance.
            accounts.convertToManual(householdId, id);
        } else {
            accounts.setClosedOn(householdId, id, null);
        }
        return respond(householdId, viewerId, id);
    }

    /**
     * Deletes any account permanently: open or closed, hand-entered or linked, with all its
     * transactions and balance history. A linked account is remembered (tombstoned) so its bank's
     * next sync doesn't bring it back. Not one the viewer sees (another household's, or someone
     * else's private account): 404.
     *
     * <p>Locks in the order a sync takes them, so the two never deadlock: the connection's row
     * first (a sync of it finishes before the delete, and the next one sees the tombstone), then
     * the household's write lock. If the account moved to another connection while the delete
     * waited (a merge committed meanwhile), it answers 409 rather than lock that connection after
     * the household's lock, which a sync never does.
     */
    @Transactional
    public void delete(UUID householdId, UUID viewerId, UUID id) {
        Account account = find(householdId, viewerId, id);
        UUID connectionId = account.connectionId();
        // In the connection's household, which a moved account has left (AccountMove).
        move.lockConnection(account);
        writeLock.lock(householdId);
        // Read again under the locks; a merge that committed meanwhile may have changed it.
        UUID lockedConnection = find(householdId, viewerId, id).connectionId();
        if (lockedConnection != null && !lockedConnection.equals(connectionId)) {
            throw new ApiException(ErrorCode.CONFLICT, "This account just changed. Try again.");
        }
        deleteHoldingConnectionLock(householdId, viewerId, id);
    }

    /**
     * The delete steps, for a caller that already holds the locks, such as a disconnect that
     * deletes its accounts. Contract: it joins the caller's transaction (MANDATORY throws when
     * there is none), and the caller has already locked the account's connection row the way a sync
     * does (lockForSync) when the account is linked. It takes the household's HouseholdWriteLock
     * itself (re-entrant, and after the connection lock, as a sync does). Not one the viewer sees:
     * 404.
     *
     * <p>Recomputes the months the account's transactions were in (AccountDeleted, before commit)
     * and, for a shared account, the ranks since the day it was added (the same event), then
     * re-evaluates today's rank after commit (AccountsChanged).
     */
    // Propagation.MANDATORY: join the caller's open transaction, never start one.
    @Transactional(propagation = Propagation.MANDATORY)
    public void deleteHoldingConnectionLock(UUID householdId, UUID viewerId, UUID id) {
        startWrite(householdId);
        Account account = find(householdId, viewerId, id);
        Set<YearMonth> months = accounts.transactionMonths(householdId, id);
        if (account.source() == AccountSource.PROVIDER) {
            // Recorded where a sync of the connection looks: the connection's household.
            move.tombstone(account);
        }
        Optional<LocalDate> rankedFrom =
                account.isPrivate()
                        ? Optional.empty()
                        : Optional.of(
                                accounts.addedOn(
                                        householdId, id, households.timeZone(householdId)));
        accounts.delete(householdId, id);
        events.publishEvent(new AccountDeleted(householdId, months, rankedFrom));
    }

    private Account find(UUID householdId, UUID viewerId, UUID id) {
        return accounts.findById(householdId, viewerId, id)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Account not found."));
    }

    private AccountResponse respond(UUID householdId, UUID viewerId, UUID id) {
        return toResponse(
                find(householdId, viewerId, id),
                today(householdId),
                households.homeCurrency(householdId),
                viewerId);
    }

    private static void requireOpenManual(Account account) {
        if (account.closedOn() != null) {
            throw new ApiException(ErrorCode.CONFLICT, "Closed accounts can't be changed.");
        }
        if (account.source() != AccountSource.MANUAL) {
            throw new ApiException(
                    ErrorCode.CONFLICT, "Only manual accounts have balances you can set.");
        }
    }

    static AccountResponse toResponse(
            Account a, LocalDate today, String homeCurrency, UUID viewerId) {
        return new AccountResponse(
                a.id(),
                lower(a.source()),
                a.name(),
                a.institutionName(),
                a.mask(),
                lower(a.kind()),
                a.currency(),
                money(a.balance()),
                a.balanceAsOf(),
                a.apr() == null ? null : a.apr().toPlainString(),
                money(a.minimumPayment()),
                lower(a.updateReminder()),
                a.hidden(),
                a.closedOn(),
                UpdateReminders.needsUpdate(a, today),
                true, // canDelete: every account can be deleted (see AccountResponse)
                a.connectionId(),
                a.connectionStatus(),
                a.kindConfirmed(),
                a.possibleDuplicateOf() == null
                        ? null
                        : new AccountMatch(a.possibleDuplicateOf(), a.possibleDuplicateName()),
                a.closedByProvider(),
                AccountHealth.needsApr(a),
                a.address(),
                a.valuationSource() == null ? null : lower(a.valuationSource()),
                money(a.valueLow()),
                money(a.valueHigh()),
                a.valuedOn(),
                a.linkedLoanId(),
                AccountGroups.of(a.kind(), a.debtType()),
                NetWorthCounting.counted(a, homeCurrency, today),
                NetWorthCounting.open(a, today)
                        ? NetWorthCounting.notCountedReason(a, homeCurrency)
                        : null,
                a.debtType() == null ? null : lower(a.debtType()),
                a.paysInFull(),
                a.emergencyFund(),
                a.primaryResidence(),
                money(a.monthlyContribution()),
                a.effectiveTaxTreatment(),
                a.visibility(),
                AccountResponse.Owner.of(a.ownerUserId(), a.ownerName(), a.ownerPhotoVersion()),
                a.ownerUserId().equals(viewerId),
                AccountResponse.Owner.of(
                        a.addedByUserId(), a.addedByName(), a.addedByPhotoVersion()));
    }

    /** "shared" when absent; otherwise "shared" or "private", or a 400 on visibility. */
    static String parseVisibility(String value) {
        if (value == null) {
            return Visibility.SHARED;
        }
        if (!Visibility.isValid(value)) {
            throw ApiException.invalidField("visibility", "Use shared or private.");
        }
        return value;
    }

    static String lower(Enum<?> value) {
        return value.name().toLowerCase(Locale.ROOT);
    }

    static String money(BigDecimal value) {
        return value == null ? null : value.setScale(2).toPlainString();
    }

    static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.strip();
    }

    private static final Set<AccountKind> INVESTING_KINDS =
            EnumSet.of(AccountKind.INVESTMENT, AccountKind.RETIREMENT, AccountKind.HSA);

    private static DebtType parseDebtType(String value) {
        try {
            return DebtType.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw ApiException.invalidField("debtType", "Unknown debt type.");
        }
    }

    /** A new debt must say what kind it is; any other kind must not. */
    private static DebtType parseNewDebtType(AccountKind kind, String value) {
        if (kind != AccountKind.DEBT) {
            if (value != null) {
                throw ApiException.invalidField("debtType", "Only a debt has a debt type.");
            }
            return null;
        }
        if (value == null || value.isBlank()) {
            throw ApiException.invalidField("debtType", "Choose what kind of debt this is.");
        }
        return parseDebtType(value);
    }

    private static final int MAX_NAME_LENGTH = 100;

    /**
     * Names are at most 100 characters (after trimming) with no control characters. Postgres
     * rejects a NUL byte in text, so without this a NUL would be a 500 instead of a 400.
     */
    static void checkName(String field, String value) {
        if (value == null) {
            return;
        }
        if (value.strip().length() > MAX_NAME_LENGTH) {
            throw ApiException.invalidField(
                    field, "Use " + MAX_NAME_LENGTH + " characters or fewer.");
        }
        if (value.chars().anyMatch(Character::isISOControl)) {
            throw ApiException.invalidField(field, "Remove the control characters.");
        }
    }

    private static final Pattern MANUAL_MASK = Pattern.compile("\\d{4}");

    /** A manual account's mask is the last 4 digits the user typed; blank means none. */
    private static String parseMask(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String stripped = text.strip();
        if (!MANUAL_MASK.matcher(stripped).matches()) {
            throw ApiException.invalidField("mask", "Enter exactly 4 digits.");
        }
        return stripped;
    }

    private static AccountKind parseKind(String value) {
        try {
            return AccountKind.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw ApiException.invalidField("kind", "Unknown account kind.");
        }
    }

    private static UpdateReminder parseReminder(String value) {
        try {
            return UpdateReminder.valueOf(value.toUpperCase(Locale.ROOT));
        } catch (IllegalArgumentException e) {
            throw ApiException.invalidField("updateReminder", "Unknown reminder.");
        }
    }

    // Checked before new BigDecimal(...): "1e99999999" would otherwise make setScale build a
    // huge number and exhaust memory. At most 12 integer digits fits numeric(14,2).
    private static final Pattern MONEY = Pattern.compile("[+-]?\\d{1,12}(\\.\\d{1,2})?");
    private static final Pattern APR = Pattern.compile("\\d{1,3}(\\.\\d{1,3})?");

    /** Parses a plain decimal string: no exponent, at most 2 decimals, fits numeric(14,2). */
    static BigDecimal parseMoney(String field, String text) {
        String stripped = text.strip();
        if (!MONEY.matcher(stripped).matches()) {
            throw ApiException.invalidField(
                    field, "Enter an amount like 1234.56 (up to 12 digits, 2 decimals).");
        }
        return new BigDecimal(stripped).setScale(2);
    }

    private static BigDecimal parseOptionalMoney(String field, String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        BigDecimal value = parseMoney(field, text);
        if (value.signum() < 0) {
            throw ApiException.invalidField(field, "Can't be negative.");
        }
        return value;
    }

    /** APR is a percentage, 0 to 100, stored with up to 3 decimals (numeric(6,3)). */
    private static BigDecimal parseApr(String text) {
        if (text == null || text.isBlank()) {
            return null;
        }
        String stripped = text.strip();
        if (!APR.matcher(stripped).matches()) {
            throw ApiException.invalidField("apr", "Enter a rate like 19.99 (up to 3 decimals).");
        }
        BigDecimal value = new BigDecimal(stripped);
        if (value.compareTo(HUNDRED) > 0) {
            throw ApiException.invalidField("apr", "The rate must be between 0 and 100.");
        }
        return value;
    }
}
