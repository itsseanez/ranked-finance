package com.rankedfinance.reports;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.reports.ReportSetupApi.SavedDetail;
import com.rankedfinance.reports.ReportSetupApi.SavedSummary;
import com.rankedfinance.reports.ReportSetupApi.SetupView;
import com.rankedfinance.reports.ReportSetupRepository.SavedReportRow;
import com.rankedfinance.user.UserRepository;
import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;

/**
 * The Reports layout and saved reports. Validates on write and reconciles on read (see {@link
 * ReportSetups}); the repository only stores.
 */
@Service
public class ReportSetupService {

    static final int MAX_SAVED = 50;
    static final int MAX_NAME = 60;

    private final ReportSetupRepository repo;
    private final AccountRepository accounts;
    private final UserRepository users;
    private final Clock clock;

    public ReportSetupService(
            ReportSetupRepository repo,
            AccountRepository accounts,
            UserRepository users,
            Clock clock) {
        this.repo = repo;
        this.accounts = accounts;
        this.users = users;
        this.clock = clock;
    }

    public SetupView layout(UUID userId) {
        ReportSetup stored = repo.layout(userId).orElseGet(ReportSetups::defaultLayout);
        return view(stored, userId);
    }

    /** A layout is only section order, visibility and views: a period or filters are refused. */
    public void saveLayout(UUID userId, ReportSetup setup) {
        if (setup != null && (setup.period() != null || setup.filters() != null)) {
            throw ApiException.invalidField(
                    "setup", "Your layout can't include a period or filters.");
        }
        repo.saveLayout(userId, validated(userId, setup));
    }

    public List<SavedSummary> list(UUID userId) {
        return repo.list(userId).stream().map(ReportSetupService::summary).toList();
    }

    public SavedSummary create(UUID userId, String rawName, ReportSetup setup) {
        String name = cleanName(rawName);
        ReportSetup valid = validated(userId, setup);
        if (repo.count(userId) >= MAX_SAVED) {
            throw new ApiException(ErrorCode.CONFLICT, "You can save up to 50 reports");
        }
        if (repo.nameTaken(userId, name, null)) {
            throw nameClash(name);
        }
        UUID id;
        try {
            id = repo.create(userId, name, valid);
        } catch (DuplicateKeyException race) {
            // Two saves at once got past nameTaken; the unique index caught the second.
            throw nameClash(name);
        }
        return summary(repo.find(userId, id).orElseThrow());
    }

    public SavedDetail get(UUID userId, UUID id) {
        SavedReportRow row = find(userId, id);
        SetupView view = view(row.setup(), userId);
        return new SavedDetail(row.id(), row.name(), view.setup(), view.droppedFilters());
    }

    public SavedSummary update(UUID userId, UUID id, String rawName, ReportSetup setup) {
        if (rawName == null && setup == null) {
            throw ApiException.invalidField("name", "Send a new name, a new setup, or both.");
        }
        SavedReportRow current = find(userId, id);
        String name = rawName == null ? current.name() : cleanName(rawName);
        ReportSetup next = setup == null ? current.setup() : validated(userId, setup);
        // The report's own id is left out, so changing only the case of its name is allowed.
        if (repo.nameTaken(userId, name, id)) {
            throw nameClash(name);
        }
        try {
            repo.update(userId, id, name, next);
        } catch (DuplicateKeyException race) {
            throw nameClash(name);
        }
        return summary(find(userId, id));
    }

    public void delete(UUID userId, UUID id) {
        if (!repo.delete(userId, id)) {
            throw notFound();
        }
    }

    private SavedReportRow find(UUID userId, UUID id) {
        return repo.find(userId, id).orElseThrow(ReportSetupService::notFound);
    }

    private SetupView view(ReportSetup stored, UUID userId) {
        ReportSetups.Reconciled r = ReportSetups.reconcile(stored, accountIds(userId));
        return new SetupView(r.setup(), r.droppedFilters());
    }

    private ReportSetup validated(UUID userId, ReportSetup setup) {
        // Same today as ReportService: the owner's time zone, never the server's.
        LocalDate today = LocalDate.now(clock.withZone(users.timeZone(userId)));
        return ReportSetups.validate(setup, accountIds(userId), today);
    }

    private Set<UUID> accountIds(UUID userId) {
        return accounts.findAll(householdOf(userId), userId).stream()
                .map(Account::id)
                .collect(Collectors.toSet());
    }

    private static String cleanName(String raw) {
        String name = raw == null ? "" : raw.trim();
        if (name.isEmpty() || name.length() > MAX_NAME) {
            throw ApiException.invalidField("name", "A name must be 1 to 60 characters.");
        }
        return name;
    }

    private static ApiException nameClash(String name) {
        return new ApiException(
                ErrorCode.CONFLICT, "You already have a report called '" + name + "'");
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.NOT_FOUND, "There's no saved report with that id.");
    }

    private static SavedSummary summary(SavedReportRow row) {
        return new SavedSummary(row.id(), row.name(), row.updatedAt());
    }

    /**
     * The person's current household, the one their rows are written to (V35's fill trigger).
     * Temporary: this feature still works per person until its own household task.
     */
    private UUID householdOf(UUID userId) {
        return users.currentHouseholdId(userId).orElseThrow();
    }
}
