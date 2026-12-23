package com.rankedfinance.accounts;

import com.rankedfinance.common.HouseholdWriteLock;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.user.UserRepository;
import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.YearMonth;
import java.util.Comparator;
import java.util.EnumSet;
import java.util.List;
import java.util.Locale;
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
    private final UserRepository users;
    private final HouseholdWriteLock writeLock;
    private final ApplicationEventPublisher events;
    private final Clock clock;

    public AccountService(
            AccountRepository accounts,
            AccountMerge merge,
            UserRepository users,
            HouseholdWriteLock writeLock,
            ApplicationEventPublisher events,
            Clock clock) {
        this.accounts = accounts;
        this.merge = merge;
        this.users = users;
        this.writeLock = writeLock;
        this.events = events;
        this.clock = clock;
    }

    /**
     * Starts a write: takes the owner's write lock (see HouseholdWriteLock) and announces the
     * change. The announcement reaches its after-commit listeners only if this transaction commits.
     */
    private void startWrite(UUID userId) {
        writeLock.lockForUser(userId);
        events.publishEvent(new AccountsChanged(userId));
    }

    /** Today in the user's time zone, never the server's. */
    private LocalDate today(UUID userId) {
        return LocalDate.now(clock.withZone(users.timeZone(userId)));
    }

    public List<AccountResponse> list(UUID userId) {
        LocalDate today = today(userId);
        String home = users.homeCurrency(userId);
        // Open accounts first (false sorts before true), then institution and name.
        return accounts.findAll(userId).stream()
                .sorted(
                        Comparator.comparing((Account a) -> a.closedOn() != null)
                                .thenComparing(
                                        a -> a.institutionName() == null ? "" : a.institutionName(),
                                        String.CASE_INSENSITIVE_ORDER)
                                .thenComparing(Account::name, String.CASE_INSENSITIVE_ORDER))
                .map(a -> toResponse(a, today, home))
                .toList();
    }

    /** The accounts on one connection, oldest first, for the screen straight after linking. */
    public List<AccountResponse> listByConnection(UUID userId, UUID connectionId) {
        LocalDate today = today(userId);
        String home = users.homeCurrency(userId);
        return accounts.findByConnection(userId, connectionId).stream()
                .map(a -> toResponse(a, today, home))
                .toList();
    }

    public AccountHealthResponse health(UUID userId) {
        AccountHealth health =
                AccountHealth.summarize(
                        accounts.findAll(userId), accounts.connectionFlags(userId), today(userId));
        return new AccountHealthResponse(health.upToDate(), health.needsAttention());
    }

    public List<AccountMatch> matches(UUID userId, CreateManualAccountRequest request) {
        Account candidate =
                new Account(
                        null,
                        AccountSource.MANUAL,
                        request.name(),
                        request.institutionName(),
                        parseMask(request.mask()),
                        parseKind(request.kind()),
                        users.homeCurrency(userId),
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
        return DuplicateAccountMatcher.matches(candidate, accounts.findAll(userId)).stream()
                .map(a -> new AccountMatch(a.id(), a.name()))
                .toList();
    }

    // @Transactional makes both writes commit together or not at all, like a DB transaction
    // wrapped around this method: an exception rolls everything back. Every write method takes the
    // owner's write lock first (see HouseholdWriteLock), so it never interleaves with a sync or
    // refresh.
    @Transactional
    public AccountResponse createManual(UUID userId, CreateManualAccountRequest request) {
        startWrite(userId);
        checkName("name", request.name());
        checkName("institutionName", request.institutionName());
        String home = users.homeCurrency(userId);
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
                        userId,
                        new NewManualAccount(
                                request.name().strip(),
                                blankToNull(request.institutionName()),
                                mask,
                                kind,
                                home,
                                apr,
                                minimumPayment,
                                reminder,
                                debtType));
        accounts.upsertSnapshot(userId, id, today(userId), balance);
        return respond(userId, id);
    }

    @Transactional
    public AccountResponse setBalance(UUID userId, UUID id, BalanceRequest request) {
        startWrite(userId);
        Account account = find(userId, id);
        requireOpenManual(account);
        BigDecimal balance = parseMoney("balance", request.balance());
        if (account.kind() != AccountKind.CASH && balance.signum() < 0) {
            throw ApiException.invalidField("balance", "Only cash can be negative.");
        }
        accounts.upsertSnapshot(userId, id, today(userId), balance);
        if (account.kind() == AccountKind.PROPERTY) {
            // A typed value overrides the estimate until the owner asks for the estimate again.
            accounts.setValuation(
                    userId,
                    id,
                    ValuationSource.MANUAL,
                    null,
                    null,
                    today(userId),
                    UpdateReminders.defaultFor(AccountKind.PROPERTY, ValuationSource.MANUAL));
        }
        return respond(userId, id);
    }

    public AccountResponse get(UUID userId, UUID id) {
        return respond(userId, id);
    }

    /**
     * A loan against a home must be one of the owner's open debt accounts, and no other property
     * may already link it. {@code propertyId} is the property being edited (null when creating), so
     * linking its own loan again is fine.
     */
    void requireLinkableLoan(UUID userId, UUID loanId, UUID propertyId) {
        Account loan = accounts.findById(userId, loanId).orElse(null);
        if (loan == null || loan.kind() != AccountKind.DEBT || loan.closedOn() != null) {
            throw ApiException.invalidField(
                    "linkedLoanId", "Choose one of your open debt accounts.");
        }
        // Re-saving a property with the loan it already has is never a conflict, even in old data
        // where another property shares it.
        if (propertyId != null
                && accounts.findById(userId, propertyId)
                        .map(p -> loanId.equals(p.linkedLoanId()))
                        .orElse(false)) {
            return;
        }
        accounts.findPropertyLinkedTo(userId, loanId, propertyId)
                .ifPresent(
                        other -> {
                            String name = other.name() == null ? "another property" : other.name();
                            throw ApiException.invalidField(
                                    "linkedLoanId", "This loan is already linked to " + name + ".");
                        });
    }

    @Transactional
    public AccountResponse update(UUID userId, UUID id, UpdateAccountRequest request) {
        startWrite(userId);
        Account account = find(userId, id);
        if (account.closedOn() != null) {
            throw new ApiException(ErrorCode.CONFLICT, "Closed accounts can't be changed.");
        }
        if (account.source() == AccountSource.PROVIDER) {
            return updateLinked(userId, account, request);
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
            requireLinkableLoan(userId, request.linkedLoanId(), id);
            accounts.setLinkedLoan(userId, id, request.linkedLoanId());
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
                userId,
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
        applyFacts(userId, id, request);
        return respond(userId, id);
    }

    /** A linked account's other fields come from the bank, so only these four can change. */
    private AccountResponse updateLinked(UUID userId, Account account, UpdateAccountRequest r) {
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
                userId,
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
            accounts.setKindByOwner(userId, account.id(), kind);
        }
        applyFacts(userId, account.id(), r);
        return respond(userId, account.id());
    }

    /**
     * Sets the four rank facts the request carries (a null field is unchanged), checking each
     * against the account as it is now so a wrong one is a 400 on its own field rather than a
     * database error. Runs after any kind change, so it sees the new kind.
     */
    private void applyFacts(UUID userId, UUID id, UpdateAccountRequest r) {
        if (r.debtType() == null
                && r.paysInFull() == null
                && r.emergencyFund() == null
                && r.primaryResidence() == null
                && r.monthlyContribution() == null
                && r.taxTreatment() == null) {
            return;
        }
        Account a = find(userId, id);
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
        if (Boolean.TRUE.equals(r.primaryResidence()) && a.kind() != AccountKind.PROPERTY) {
            throw ApiException.invalidField(
                    "primaryResidence", "Only a property can be your primary residence.");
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
        accounts.setFacts(userId, id, debtType, paysInFull, emergencyFund, contribution);
        if (r.taxTreatment() != null) {
            accounts.setTaxTreatment(userId, id, r.taxTreatment());
        }
        if (r.primaryResidence() != null) {
            accounts.setPrimaryResidence(userId, id, r.primaryResidence());
            if (r.primaryResidence()) {
                users.setOwnsNoHome(userId, false);
            }
        }
    }

    /**
     * Answers "which property do you live in?". An open property of the owner's becomes the primary
     * residence; ownsNoHome true means "I don't own my home", which clears the flag. Exactly one of
     * the two must be given. Each answer clears the other.
     */
    @Transactional
    public void setResidence(UUID userId, ResidenceRequest request) {
        UUID id = request.accountId();
        boolean noHome = Boolean.TRUE.equals(request.ownsNoHome());
        if ((id != null) == noHome) {
            throw ApiException.invalidField(
                    "accountId", "Choose a property or say you don't own your home.");
        }
        startWrite(userId);
        if (id == null) {
            accounts.clearPrimaryResidence(userId);
            users.setOwnsNoHome(userId, true);
            return;
        }
        Account a = accounts.findById(userId, id).orElse(null);
        if (a == null || a.kind() != AccountKind.PROPERTY || a.closedOn() != null) {
            throw ApiException.invalidField("accountId", "Choose one of your open properties.");
        }
        accounts.setPrimaryResidence(userId, id, true);
        users.setOwnsNoHome(userId, false);
    }

    /**
     * Answers "is this the same as …?". Null clears the question so the account counts; a manual
     * account's id folds the linked account into it, and the manual account is what's left.
     */
    @Transactional
    public AccountResponse sameAs(UUID userId, UUID id, SameAsRequest request) {
        startWrite(userId);
        Account linked = find(userId, id);
        if (request.manualAccountId() == null) {
            accounts.setPossibleDuplicateOf(userId, id, null);
            return respond(userId, id);
        }
        Account manual = find(userId, request.manualAccountId());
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
        // Throws conflict unless id is linked and the other is manual.
        merge.mergeLinkedIntoManual(userId, id, manual.id());
        return respond(userId, manual.id());
    }

    @Transactional
    public AccountResponse close(UUID userId, UUID id, LocalDate closedOn) {
        startWrite(userId);
        find(userId, id);
        if (closedOn.isAfter(today(userId))) {
            throw ApiException.invalidField("closedOn", "The close date can't be in the future.");
        }
        accounts.setClosedOn(userId, id, closedOn);
        return respond(userId, id);
    }

    @Transactional
    public AccountResponse reopen(UUID userId, UUID id) {
        startWrite(userId);
        Account account = find(userId, id);
        if (account.closedByProvider()) {
            // The bank no longer sends it, so it carries on as hand-entered with its last balance.
            accounts.convertToManual(userId, id);
        } else {
            accounts.setClosedOn(userId, id, null);
        }
        return respond(userId, id);
    }

    /**
     * Deletes any account permanently: open or closed, hand-entered or linked, with all its
     * transactions and balance history. A linked account is remembered (tombstoned) so its bank's
     * next sync doesn't bring it back. Not the owner's: 404.
     *
     * <p>Locks in the order a sync takes them, so the two never deadlock: the connection's row
     * first (a sync of it finishes before the delete, and the next one sees the tombstone), then
     * the owner's write lock. If the account moved to another connection while the delete waited (a
     * merge committed meanwhile), it answers 409 rather than lock that connection after the owner's
     * lock, which a sync never does.
     */
    @Transactional
    public void delete(UUID userId, UUID id) {
        UUID connectionId = find(userId, id).connectionId();
        if (connectionId != null) {
            accounts.lockConnection(userId, connectionId);
        }
        writeLock.lockForUser(userId);
        // Read again under the locks; a merge that committed meanwhile may have changed it.
        UUID lockedConnection = find(userId, id).connectionId();
        if (lockedConnection != null && !lockedConnection.equals(connectionId)) {
            throw new ApiException(ErrorCode.CONFLICT, "This account just changed. Try again.");
        }
        deleteHoldingConnectionLock(userId, id);
    }

    /**
     * The delete steps, for a caller that already holds the locks, such as a disconnect that
     * deletes its accounts. Contract: it joins the caller's transaction (MANDATORY throws when
     * there is none), and the caller has already locked the account's connection row the way a sync
     * does (lockForSync) when the account is linked. It takes the owner's HouseholdWriteLock itself
     * (re-entrant, and after the connection lock, as a sync does). Not the owner's: 404.
     *
     * <p>Recomputes the months the account's transactions were in (AccountDeleted, before commit)
     * and re-evaluates the rank after commit (AccountsChanged). Past rank history is never touched.
     */
    // Propagation.MANDATORY: join the caller's open transaction, never start one.
    @Transactional(propagation = Propagation.MANDATORY)
    public void deleteHoldingConnectionLock(UUID userId, UUID id) {
        startWrite(userId);
        Account account = find(userId, id);
        Set<YearMonth> months = accounts.transactionMonths(userId, id);
        if (account.source() == AccountSource.PROVIDER) {
            accounts.tombstone(userId, account.connectionId(), account.providerAccountId());
        }
        accounts.delete(userId, id);
        events.publishEvent(new AccountDeleted(userId, months));
    }

    private Account find(UUID userId, UUID id) {
        return accounts.findById(userId, id)
                .orElseThrow(() -> new ApiException(ErrorCode.NOT_FOUND, "Account not found."));
    }

    private AccountResponse respond(UUID userId, UUID id) {
        return toResponse(find(userId, id), today(userId), users.homeCurrency(userId));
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

    static AccountResponse toResponse(Account a, LocalDate today, String homeCurrency) {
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
                a.effectiveTaxTreatment());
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
