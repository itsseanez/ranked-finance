package com.rankedfinance.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.FixedClock;
import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.reports.ReportSetup.FilterSetup;
import com.rankedfinance.reports.ReportSetupApi.SavedDetail;
import com.rankedfinance.reports.ReportSetupApi.SavedSummary;
import com.rankedfinance.user.UserRepository;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.jdbc.test.autoconfigure.AutoConfigureTestDatabase;
import org.springframework.boot.jdbc.test.autoconfigure.JdbcTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.simple.JdbcClient;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/** The layout and saved report rules against real Postgres, with a fixed clock. */
@JdbcTest
@AutoConfigureTestDatabase(replace = AutoConfigureTestDatabase.Replace.NONE)
@Transactional(propagation = Propagation.NOT_SUPPORTED)
@Import({
    TestcontainersConfiguration.class,
    FixedClock.class,
    ReportSetupService.class,
    ReportSetupRepository.class,
    AccountRepository.class,
    UserRepository.class
})
class ReportSetupServiceTest {

    @Autowired ReportSetupService service;
    @Autowired AccountRepository accounts;
    @Autowired UserRepository users;
    @Autowired JdbcClient jdbc;
    @Autowired java.time.Clock clock;

    UUID owner;
    UUID other = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        TestDatabase.deleteAllRows(jdbc);
        owner = TestOwner.create(jdbc);
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private ReportSetup withAccounts(UUID... ids) {
        return new ReportSetup(
                ReportSetups.defaultLayout().sections(),
                null,
                new FilterSetup(List.of(ids), List.of(), List.of()));
    }

    private UUID account() {
        return accounts.insertManual(
                TestOwner.householdOf(jdbc, owner),
                owner,
                new NewManualAccount(
                        "Checking",
                        null,
                        null,
                        AccountKind.CASH,
                        "USD",
                        null,
                        null,
                        UpdateReminder.MONTHLY));
    }

    private static ApiException thrown(Runnable action) {
        return (ApiException)
                assertThatThrownBy(action::run).isInstanceOf(ApiException.class).actual();
    }

    @Test
    void layoutDefaultsToTheFourSectionsWhenNoneSaved() {
        var view = service.layout(owner);

        assertThat(view.setup().sections())
                .extracting(ReportSetup.SectionSetup::key)
                .containsExactly("cash_flow", "spending", "income_spending", "net_worth");
        assertThat(view.droppedFilters()).isZero();
    }

    @Test
    void layoutRefusesAPeriodOrFilters() {
        ReportSetup withPeriod =
                new ReportSetup(
                        ReportSetups.defaultLayout().sections(),
                        new ReportSetup.PeriodSetup("relative", "month", null),
                        null);

        assertThat(thrown(() -> service.saveLayout(owner, withPeriod)).code())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(thrown(() -> service.saveLayout(owner, withAccounts())).code())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void saveRefusesABlankOrTooLongName() {
        ReportSetup setup = ReportSetups.defaultLayout();

        assertThat(thrown(() -> service.create(owner, "   ", setup)).code())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(thrown(() -> service.create(owner, "x".repeat(61), setup)).code())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(service.create(owner, "  " + "x".repeat(60) + "  ", setup).name()).hasSize(60);
    }

    @Test
    void saveRefusesACaseOnlyClashWithTheMessage() {
        service.create(owner, "Monthly", ReportSetups.defaultLayout());

        ApiException e =
                thrown(() -> service.create(owner, "monthly", ReportSetups.defaultLayout()));

        assertThat(e.code()).isEqualTo(ErrorCode.CONFLICT);
        assertThat(e.getMessage()).isEqualTo("You already have a report called 'monthly'");
        // The brief's wording uses the name as typed in the clash.
        ApiException e2 =
                thrown(() -> service.create(owner, "MONTHLY", ReportSetups.defaultLayout()));
        assertThat(e2.getMessage()).isEqualTo("You already have a report called 'MONTHLY'");
    }

    @Test
    void renamingToItsOwnNameInANewCaseIsAllowed() {
        SavedSummary saved = service.create(owner, "Monthly", ReportSetups.defaultLayout());

        SavedSummary renamed = service.update(owner, saved.id(), "MONTHLY", null);

        assertThat(renamed.name()).isEqualTo("MONTHLY");
    }

    @Test
    void renamingOntoAnotherReportsNameIsRefused() {
        service.create(owner, "Monthly", ReportSetups.defaultLayout());
        SavedSummary b = service.create(owner, "Yearly", ReportSetups.defaultLayout());

        assertThat(thrown(() -> service.update(owner, b.id(), "monthly", null)).code())
                .isEqualTo(ErrorCode.CONFLICT);
    }

    @Test
    void updateNeedsANameOrASetup() {
        SavedSummary saved = service.create(owner, "Monthly", ReportSetups.defaultLayout());

        assertThat(thrown(() -> service.update(owner, saved.id(), null, null)).code())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void the51stSavedReportIsRefused() {
        for (int i = 0; i < 50; i++) {
            service.create(owner, "Report " + i, ReportSetups.defaultLayout());
        }

        ApiException e =
                thrown(() -> service.create(owner, "One more", ReportSetups.defaultLayout()));

        assertThat(e.code()).isEqualTo(ErrorCode.CONFLICT);
        assertThat(e.getMessage()).isEqualTo("You can save up to 50 reports");
    }

    @Test
    void getReconcilesAndCountsDroppedFilters() {
        UUID a1 = account();
        SavedSummary saved = service.create(owner, "Cash only", withAccounts(a1));
        assertThat(service.get(owner, saved.id()).setup().filters().accounts()).containsExactly(a1);

        accounts.delete(TestOwner.householdOf(jdbc, owner), a1);
        SavedDetail after = service.get(owner, saved.id());

        assertThat(after.setup().filters().accounts()).isEmpty();
        assertThat(after.droppedFilters()).isEqualTo(1);
    }

    @Test
    void anotherUsersReportIsNotFound() {
        SavedSummary saved = service.create(owner, "Mine", ReportSetups.defaultLayout());

        assertThat(thrown(() -> service.get(other, saved.id())).code())
                .isEqualTo(ErrorCode.NOT_FOUND);
        assertThat(thrown(() -> service.update(other, saved.id(), "x", null)).code())
                .isEqualTo(ErrorCode.NOT_FOUND);
        assertThat(thrown(() -> service.delete(other, saved.id())).code())
                .isEqualTo(ErrorCode.NOT_FOUND);
        assertThat(service.list(other)).isEmpty();
    }

    // A repository that never sees a clash in nameTaken, like two saves racing past the check.
    // Only the unique index can catch the second one, and Spring turns that into
    // DuplicateKeyException.
    private ReportSetupService racing() {
        ReportSetupRepository blind =
                new ReportSetupRepository(jdbc) {
                    @Override
                    public boolean nameTaken(UUID userId, String name, UUID exceptId) {
                        return false;
                    }
                };
        return new ReportSetupService(blind, accounts, users, clock);
    }

    @Test
    void aNameRaceOnCreateIsAConflictNotAServerError() {
        service.create(owner, "Monthly", ReportSetups.defaultLayout());

        ApiException e =
                thrown(() -> racing().create(owner, "MONTHLY", ReportSetups.defaultLayout()));

        assertThat(e.code()).isEqualTo(ErrorCode.CONFLICT);
        assertThat(e.getMessage()).isEqualTo("You already have a report called 'MONTHLY'");
    }

    @Test
    void aNameRaceOnRenameIsAConflictNotAServerError() {
        service.create(owner, "Monthly", ReportSetups.defaultLayout());
        SavedSummary b = service.create(owner, "Yearly", ReportSetups.defaultLayout());

        ApiException e = thrown(() -> racing().update(owner, b.id(), "monthly", null));

        assertThat(e.code()).isEqualTo(ErrorCode.CONFLICT);
    }
}
