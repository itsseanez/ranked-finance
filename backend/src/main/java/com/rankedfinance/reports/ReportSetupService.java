package com.rankedfinance.reports;

import com.rankedfinance.accounts.Account;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.categories.TagRepository;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.reports.ReportSetupApi.SavedDetail;
import com.rankedfinance.reports.ReportSetupApi.SavedSummary;
import com.rankedfinance.reports.ReportSetupApi.SetupView;
import com.rankedfinance.reports.ReportSetupRepository.SavedReportRow;
import com.rankedfinance.reports.ReportSetups.FilterChoices;
import com.rankedfinance.user.CurrentUser;
import com.rankedfinance.user.HouseholdRepository;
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
 * ReportSetups}); the repository only stores. The layout is each person's own; saved reports are
 * the household's, and each viewer sees one through their own accounts.
 */
@Service
public class ReportSetupService {

    static final int MAX_SAVED = 50;
    static final int MAX_NAME = 60;

    private final ReportSetupRepository repo;
    private final AccountRepository accounts;
    private final HouseholdRepository households;
    private final TagRepository tags;
    private final Clock clock;

    public ReportSetupService(
            ReportSetupRepository repo,
            AccountRepository accounts,
            HouseholdRepository households,
            TagRepository tags,
            Clock clock) {
        this.repo = repo;
        this.accounts = accounts;
        this.households = households;
        this.tags = tags;
        this.clock = clock;
    }

    public SetupView layout(CurrentUser viewer) {
        ReportSetup stored = repo.layout(viewer.id()).orElseGet(ReportSetups::defaultLayout);
        SetupView view = view(stored, viewer);
        // The view (household or me) and the tab are remembered by the browser, not by the layout.
        ReportSetup s = view.setup();
        return new SetupView(
                new ReportSetup(s.sections(), s.period(), s.filters(), null, null),
                view.droppedFilters());
    }

    /**
     * A layout is only section order, visibility and views: a period, filters or a scope are
     * refused, and so are cards (yours are per device, in {@code card_layouts}). A tab is dropped
     * silently, so the browser's own memory of the last tab is the only one.
     */
    public void saveLayout(CurrentUser viewer, ReportSetup setup) {
        if (setup != null
                && (setup.period() != null || setup.filters() != null || setup.scope() != null)) {
            throw ApiException.invalidField(
                    "setup", "Your layout can't include a period, filters, or a view.");
        }
        if (setup != null && setup.cards() != null && !setup.cards().isEmpty()) {
            throw ApiException.invalidField(
                    "setup", "Your layout can't include cards. Save them as card layouts.");
        }
        ReportSetup valid = validated(viewer, setup);
        repo.saveLayout(
                viewer.id(), new ReportSetup(valid.sections(), valid.period(), null, null, null));
    }

    public List<SavedSummary> list(UUID householdId) {
        return repo.list(householdId).stream().map(ReportSetupService::summary).toList();
    }

    public SavedSummary create(CurrentUser viewer, String rawName, ReportSetup setup) {
        UUID householdId = viewer.householdId();
        String name = cleanName(rawName);
        ReportSetup valid = validated(viewer, setup);
        if (repo.count(householdId) >= MAX_SAVED) {
            throw new ApiException(ErrorCode.CONFLICT, "You can save up to 50 reports");
        }
        if (repo.nameTaken(householdId, name, null)) {
            throw nameClash(name);
        }
        UUID id;
        try {
            id = repo.create(householdId, name, valid);
        } catch (DuplicateKeyException race) {
            // Two saves at once got past nameTaken; the unique index caught the second.
            throw nameClash(name);
        }
        return summary(repo.find(householdId, id).orElseThrow());
    }

    public SavedDetail get(CurrentUser viewer, UUID id) {
        SavedReportRow row = find(viewer.householdId(), id);
        SetupView view = view(row.setup(), viewer);
        return new SavedDetail(row.id(), row.name(), view.setup(), view.droppedFilters());
    }

    public SavedSummary update(CurrentUser viewer, UUID id, String rawName, ReportSetup setup) {
        if (rawName == null && setup == null) {
            throw ApiException.invalidField("name", "Send a new name, a new setup, or both.");
        }
        UUID householdId = viewer.householdId();
        SavedReportRow current = find(householdId, id);
        String name = rawName == null ? current.name() : cleanName(rawName);
        ReportSetup next = setup == null ? current.setup() : validated(viewer, setup);
        // The report's own id is left out, so changing only the case of its name is allowed.
        if (repo.nameTaken(householdId, name, id)) {
            throw nameClash(name);
        }
        try {
            repo.update(householdId, id, name, next);
        } catch (DuplicateKeyException race) {
            throw nameClash(name);
        }
        return summary(find(householdId, id));
    }

    public void delete(UUID householdId, UUID id) {
        if (!repo.delete(householdId, id)) {
            throw notFound();
        }
    }

    private SavedReportRow find(UUID householdId, UUID id) {
        return repo.find(householdId, id).orElseThrow(ReportSetupService::notFound);
    }

    private SetupView view(ReportSetup stored, CurrentUser viewer) {
        ReportSetups.Reconciled r = ReportSetups.reconcile(stored, choices(viewer));
        return new SetupView(r.setup(), r.droppedFilters());
    }

    private ReportSetup validated(CurrentUser viewer, ReportSetup setup) {
        // Same today as ReportService: the household's time zone, never the server's.
        LocalDate today = LocalDate.now(clock.withZone(households.timeZone(viewer.householdId())));
        return ReportSetups.validate(setup, choices(viewer), today);
    }

    /** The viewer's visible accounts, the ones among them they own, and the household's tags. */
    private FilterChoices choices(CurrentUser viewer) {
        List<Account> visible = accounts.findAll(viewer.householdId(), viewer.id());
        Set<UUID> all = visible.stream().map(Account::id).collect(Collectors.toSet());
        Set<UUID> owned =
                visible.stream()
                        .filter(a -> viewer.id().equals(a.ownerUserId()))
                        .map(Account::id)
                        .collect(Collectors.toSet());
        return new FilterChoices(all, owned, tags.findAllIds(viewer.householdId()));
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
                ErrorCode.CONFLICT, "This household already has a report called '" + name + "'");
    }

    private static ApiException notFound() {
        return new ApiException(ErrorCode.NOT_FOUND, "There's no saved report with that id.");
    }

    private static SavedSummary summary(SavedReportRow row) {
        return new SavedSummary(row.id(), row.name(), row.updatedAt());
    }
}
