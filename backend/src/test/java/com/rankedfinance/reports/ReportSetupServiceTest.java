package com.rankedfinance.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.FixedClock;
import com.rankedfinance.TestDatabase;
import com.rankedfinance.TestHousehold;
import com.rankedfinance.TestOwner;
import com.rankedfinance.TestcontainersConfiguration;
import com.rankedfinance.accounts.AccountKind;
import com.rankedfinance.accounts.AccountRepository;
import com.rankedfinance.accounts.NewManualAccount;
import com.rankedfinance.accounts.UpdateReminder;
import com.rankedfinance.cards.CardItem;
import com.rankedfinance.categories.TagRepository;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.reports.ReportSetup.FilterSetup;
import com.rankedfinance.reports.ReportSetupApi.SavedDetail;
import com.rankedfinance.reports.ReportSetupApi.SavedSummary;
import com.rankedfinance.user.CurrentUser;
import com.rankedfinance.user.HouseholdRepository;
import com.rankedfinance.user.Role;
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
    TagRepository.class,
    HouseholdRepository.class
})
class ReportSetupServiceTest {

    @Autowired ReportSetupService service;
    @Autowired AccountRepository accounts;
    @Autowired TagRepository tags;
    @Autowired HouseholdRepository households;
    @Autowired JdbcClient jdbc;
    @Autowired java.time.Clock clock;

    UUID owner;
    CurrentUser me;
    // Someone in another household, which has no reports.
    final CurrentUser other = new CurrentUser(UUID.randomUUID(), UUID.randomUUID(), Role.ADMIN);

    @BeforeEach
    void setUp() {
        TestDatabase.deleteAllRows(jdbc);
        owner = TestOwner.create(jdbc);
        TestHousehold.enter(TestOwner.householdOf(jdbc, owner));
        me = new CurrentUser(owner, TestOwner.householdOf(jdbc, owner), Role.ADMIN);
    }

    @AfterEach
    void cleanUp() {
        TestDatabase.deleteAllRows(jdbc);
    }

    private ReportSetup withAccounts(UUID... ids) {
        return new ReportSetup(
                ReportSetups.defaultLayout().sections(),
                null,
                new FilterSetup(List.of(ids), List.of(), List.of()),
                null,
                null);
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
    void layoutDefaultsToAllEightSectionsWhenNoneSaved() {
        var view = service.layout(me);

        assertThat(view.setup().sections())
                .extracting(ReportSetup.SectionSetup::key)
                .containsExactly(
                        "compare",
                        "cash_flow",
                        "spending",
                        "income",
                        "income_spending",
                        "net_worth",
                        "debt",
                        "assets");
        assertThat(view.droppedFilters()).isZero();
    }

    @Test
    void layoutRefusesAPeriodFiltersOrAScope() {
        ReportSetup withPeriod =
                new ReportSetup(
                        ReportSetups.defaultLayout().sections(),
                        new ReportSetup.PeriodSetup("relative", "month", null),
                        null,
                        null,
                        null);

        assertThat(thrown(() -> service.saveLayout(me, withPeriod)).code())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(thrown(() -> service.saveLayout(me, withAccounts())).code())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
        // The view is the browser's to remember, not the layout's.
        ReportSetup withScope =
                new ReportSetup(ReportSetups.defaultLayout().sections(), null, null, "me", null);
        assertThat(thrown(() -> service.saveLayout(me, withScope)).code())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(service.layout(me).setup().scope()).isNull();
    }

    @Test
    void saveRefusesABlankOrTooLongName() {
        ReportSetup setup = ReportSetups.defaultLayout();

        assertThat(thrown(() -> service.create(me, "   ", setup)).code())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(thrown(() -> service.create(me, "x".repeat(61), setup)).code())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(service.create(me, "  " + "x".repeat(60) + "  ", setup).name()).hasSize(60);
    }

    @Test
    void saveRefusesACaseOnlyClashWithTheMessage() {
        service.create(me, "Monthly", ReportSetups.defaultLayout());

        ApiException e = thrown(() -> service.create(me, "monthly", ReportSetups.defaultLayout()));

        assertThat(e.code()).isEqualTo(ErrorCode.CONFLICT);
        assertThat(e.getMessage())
                .isEqualTo("This household already has a report called 'monthly'");
        // The brief's wording uses the name as typed in the clash.
        ApiException e2 = thrown(() -> service.create(me, "MONTHLY", ReportSetups.defaultLayout()));
        assertThat(e2.getMessage())
                .isEqualTo("This household already has a report called 'MONTHLY'");
    }

    @Test
    void renamingToItsOwnNameInANewCaseIsAllowed() {
        SavedSummary saved = service.create(me, "Monthly", ReportSetups.defaultLayout());

        SavedSummary renamed = service.update(me, saved.id(), "MONTHLY", null);

        assertThat(renamed.name()).isEqualTo("MONTHLY");
    }

    @Test
    void renamingOntoAnotherReportsNameIsRefused() {
        service.create(me, "Monthly", ReportSetups.defaultLayout());
        SavedSummary b = service.create(me, "Yearly", ReportSetups.defaultLayout());

        assertThat(thrown(() -> service.update(me, b.id(), "monthly", null)).code())
                .isEqualTo(ErrorCode.CONFLICT);
    }

    @Test
    void updateNeedsANameOrASetup() {
        SavedSummary saved = service.create(me, "Monthly", ReportSetups.defaultLayout());

        assertThat(thrown(() -> service.update(me, saved.id(), null, null)).code())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
    }

    @Test
    void the51stSavedReportIsRefused() {
        for (int i = 0; i < 50; i++) {
            service.create(me, "Report " + i, ReportSetups.defaultLayout());
        }

        ApiException e = thrown(() -> service.create(me, "One more", ReportSetups.defaultLayout()));

        assertThat(e.code()).isEqualTo(ErrorCode.CONFLICT);
        assertThat(e.getMessage()).isEqualTo("You can save up to 50 reports");
    }

    @Test
    void getReconcilesAndCountsDroppedFilters() {
        UUID a1 = account();
        SavedSummary saved = service.create(me, "Cash only", withAccounts(a1));
        assertThat(service.get(me, saved.id()).setup().filters().accounts()).containsExactly(a1);

        accounts.delete(TestOwner.householdOf(jdbc, owner), a1);
        SavedDetail after = service.get(me, saved.id());

        assertThat(after.setup().filters().accounts()).isEmpty();
        assertThat(after.droppedFilters()).isEqualTo(1);
    }

    @Test
    void anotherHouseholdsReportIsNotFound() {
        SavedSummary saved = service.create(me, "Mine", ReportSetups.defaultLayout());

        assertThat(thrown(() -> service.get(other, saved.id())).code())
                .isEqualTo(ErrorCode.NOT_FOUND);
        assertThat(thrown(() -> service.update(other, saved.id(), "x", null)).code())
                .isEqualTo(ErrorCode.NOT_FOUND);
        assertThat(thrown(() -> service.delete(other.householdId(), saved.id())).code())
                .isEqualTo(ErrorCode.NOT_FOUND);
        assertThat(service.list(other.householdId())).isEmpty();
    }

    // A repository that never sees a clash in nameTaken, like two saves racing past the check.
    // Only the unique index can catch the second one, and Spring turns that into
    // DuplicateKeyException.
    private ReportSetupService racing() {
        ReportSetupRepository blind =
                new ReportSetupRepository(jdbc) {
                    @Override
                    public boolean nameTaken(UUID householdId, String name, UUID exceptId) {
                        return false;
                    }
                };
        return new ReportSetupService(blind, accounts, households, tags, clock);
    }

    @Test
    void aNameRaceOnCreateIsAConflictNotAServerError() {
        service.create(me, "Monthly", ReportSetups.defaultLayout());

        ApiException e = thrown(() -> racing().create(me, "MONTHLY", ReportSetups.defaultLayout()));

        assertThat(e.code()).isEqualTo(ErrorCode.CONFLICT);
        assertThat(e.getMessage())
                .isEqualTo("This household already has a report called 'MONTHLY'");
    }

    @Test
    void aNameRaceOnRenameIsAConflictNotAServerError() {
        service.create(me, "Monthly", ReportSetups.defaultLayout());
        SavedSummary b = service.create(me, "Yearly", ReportSetups.defaultLayout());

        ApiException e = thrown(() -> racing().update(me, b.id(), "monthly", null));

        assertThat(e.code()).isEqualTo(ErrorCode.CONFLICT);
    }

    @Test
    void layoutNeverStoresOrReturnsATab() {
        service.saveLayout(
                me,
                new ReportSetup(
                        ReportSetups.defaultLayout().sections(), null, null, null, "spending"));

        assertThat(service.layout(me).setup().tab()).isNull();
    }

    @Test
    void aSavedReportKeepsItsTab() {
        var saved =
                service.create(
                        me,
                        "Net worth",
                        new ReportSetup(
                                ReportSetups.defaultLayout().sections(),
                                null,
                                null,
                                null,
                                "net_worth"));

        assertThat(service.get(me, saved.id()).setup().tab()).isEqualTo("net_worth");
    }

    @Test
    void aSavedReportKeepsIncomeTabAndByPayerCardView() {
        List<ReportSetup.SectionSetup> sections =
                ReportSetups.defaultLayout().sections().stream()
                        .map(
                                s ->
                                        s.key().equals("income")
                                                ? new ReportSetup.SectionSetup(
                                                        "income",
                                                        false,
                                                        "donut",
                                                        java.util.Map.of("by", "payer"))
                                                : s)
                        .toList();
        var saved =
                service.create(me, "Income", new ReportSetup(sections, null, null, null, "income"));

        SavedDetail loaded = service.get(me, saved.id());
        assertThat(loaded.setup().tab()).isEqualTo("income");
        ReportSetup.SectionSetup income =
                loaded.setup().sections().stream()
                        .filter(s -> s.key().equals("income"))
                        .findFirst()
                        .orElseThrow();
        assertThat(income.view()).isEqualTo("donut");
        assertThat(income.cardViews()).isEqualTo(java.util.Map.of("by", "payer"));
    }

    @Test
    void aSavedReportKeepsItsCardsAndTheLayoutRefusesThem() {
        var cards =
                java.util.Map.of(
                        "compare",
                        List.of(new CardItem("debt", false), new CardItem("rank", true)));
        ReportSetup setup =
                new ReportSetup(
                        ReportSetups.defaultLayout().sections(), null, null, null, null, cards);

        SavedSummary saved = service.create(me, "Debt first", setup);
        assertThat(service.get(me, saved.id()).setup().cards()).isEqualTo(cards);

        // Your own card layouts are per device, in card_layouts.
        assertThat(thrown(() -> service.saveLayout(me, setup)).code())
                .isEqualTo(ErrorCode.VALIDATION_FAILED);
        assertThat(service.layout(me).setup().cards()).isNull();
    }

    @Test
    void savedTagFiltersRoundTripAndADeletedTagIsDropped() {
        UUID kept = tags.create(me.householdId(), "Trip", "sky");
        UUID deleted = tags.create(me.householdId(), "Old", "rose");
        ReportSetup setup =
                new ReportSetup(
                        ReportSetups.defaultLayout().sections(),
                        null,
                        new FilterSetup(null, null, null, List.of(kept, deleted), true),
                        null,
                        null);
        SavedSummary saved = service.create(me, "Tagged", setup);

        SavedDetail before = service.get(me, saved.id());
        assertThat(before.setup().filters().tags()).containsExactly(kept, deleted);
        assertThat(before.setup().filters().untagged()).isTrue();
        assertThat(before.droppedFilters()).isZero();

        tags.delete(me.householdId(), deleted);

        SavedDetail after = service.get(me, saved.id());
        assertThat(after.setup().filters().tags()).containsExactly(kept);
        assertThat(after.droppedFilters()).isEqualTo(1);
    }
}
