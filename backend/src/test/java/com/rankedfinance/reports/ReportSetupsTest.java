package com.rankedfinance.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.cards.CardItem;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ReportSetupsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 22);
    private static final UUID A1 = UUID.randomUUID();

    private static ReportSetup.SectionSetup s(String key, String view) {
        return new ReportSetup.SectionSetup(key, false, view, null);
    }

    private static ReportSetup withSections(List<ReportSetup.SectionSetup> sections) {
        return new ReportSetup(sections, null, null, null, null);
    }

    private static ReportSetup withPeriod(String kind, String unit, String range) {
        return new ReportSetup(
                ReportSetups.defaultLayout().sections(),
                new ReportSetup.PeriodSetup(kind, unit, range),
                null,
                null,
                null);
    }

    private static ReportSetup withFilters(
            List<UUID> accounts, List<String> categories, List<String> merchants) {
        return new ReportSetup(
                ReportSetups.defaultLayout().sections(),
                null,
                new ReportSetup.FilterSetup(accounts, categories, merchants),
                null,
                null);
    }

    private static final UUID TAG = UUID.randomUUID();

    /** These accounts are both visible to the viewer and theirs. */
    private static ReportSetups.FilterChoices choices(UUID... ids) {
        return new ReportSetups.FilterChoices(Set.of(ids), Set.of(ids), Set.of(TAG));
    }

    private static final UUID SHARED_NOT_MINE = UUID.randomUUID();
    private static final ReportSetups.FilterChoices MINE_AND_SHARED =
            new ReportSetups.FilterChoices(Set.of(A1, SHARED_NOT_MINE), Set.of(A1), Set.of(TAG));

    private static ReportSetup scoped(String scope, UUID... accounts) {
        return new ReportSetup(
                ReportSetups.defaultLayout().sections(),
                null,
                new ReportSetup.FilterSetup(List.of(accounts), List.of(), List.of()),
                scope,
                null);
    }

    @Test
    void aMissingScopeIsSavedAsHouseholdAndAnUnknownOneIsRefused() {
        assertThat(ReportSetups.validate(scoped(null), MINE_AND_SHARED, TODAY).scope())
                .isEqualTo("household");
        assertThat(ReportSetups.validate(scoped("me"), MINE_AND_SHARED, TODAY).scope())
                .isEqualTo("me");
        assertRefused(() -> ReportSetups.validate(scoped("everyone"), MINE_AND_SHARED, TODAY));
    }

    @Test
    void justMeCanOnlyBeFilteredByYourOwnAccounts() {
        ReportSetups.validate(scoped("household", SHARED_NOT_MINE), MINE_AND_SHARED, TODAY);
        ReportSetups.validate(scoped("me", A1), MINE_AND_SHARED, TODAY);
        assertRefused(
                () -> ReportSetups.validate(scoped("me", SHARED_NOT_MINE), MINE_AND_SHARED, TODAY));
    }

    @Test
    void reconcileReadsAnOldSetupAsHouseholdAndDropsOthersAccountsInJustMe() {
        assertThat(ReportSetups.reconcile(scoped(null), MINE_AND_SHARED).setup().scope())
                .isEqualTo("household");

        ReportSetups.Reconciled household =
                ReportSetups.reconcile(scoped("household", SHARED_NOT_MINE), MINE_AND_SHARED);
        assertThat(household.setup().filters().accounts()).containsExactly(SHARED_NOT_MINE);

        ReportSetups.Reconciled mine =
                ReportSetups.reconcile(scoped("me", A1, SHARED_NOT_MINE), MINE_AND_SHARED);
        assertThat(mine.setup().scope()).isEqualTo("me");
        assertThat(mine.setup().filters().accounts()).containsExactly(A1);
        assertThat(mine.droppedFilters()).isEqualTo(1);
    }

    private static List<String> keys(ReportSetup setup) {
        return setup.sections().stream().map(ReportSetup.SectionSetup::key).toList();
    }

    private static void assertRefused(Runnable call) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED));
    }

    private static void validate(ReportSetup setup) {
        ReportSetups.validate(setup, choices(A1), TODAY);
    }

    @Test
    void netWorthAcceptsTheByTypeViewAndOtherChartSectionsRefuseIt() {
        validate(withSections(List.of(s("net_worth", "by_type"))));
        assertRefused(() -> validate(withSections(List.of(s("cash_flow", "by_type")))));
        assertRefused(() -> validate(withSections(List.of(s("income_spending", "by_type")))));
        assertRefused(() -> validate(withSections(List.of(s("spending", "by_type")))));
    }

    @Test
    void reconcileKeepsByTypeForNetWorthButNotElsewhere() {
        ReportSetup stored =
                withSections(List.of(s("net_worth", "by_type"), s("cash_flow", "by_type")));
        ReportSetup result = ReportSetups.reconcile(stored, choices()).setup();
        assertThat(result.sections().get(0).view()).isEqualTo("by_type");
        assertThat(result.sections().get(1).view()).isEqualTo("chart");
    }

    @Test
    void defaultOrderStartsWithCompare() {
        ReportSetup layout = ReportSetups.defaultLayout();
        assertThat(keys(layout))
                .containsExactly(
                        "compare",
                        "cash_flow",
                        "spending",
                        "income",
                        "income_spending",
                        "net_worth",
                        "debt",
                        "assets");
        assertThat(layout.sections()).allMatch(x -> !x.hidden());
        assertThat(layout.sections().stream().map(ReportSetup.SectionSetup::view))
                .containsExactly("list", "chart", "bars", "bars", "chart", "chart", "list", "list");
        assertThat(layout.period()).isNull();
        assertThat(layout.filters()).isNull();
    }

    @Test
    void reconcileAppendsAMissingSectionShownAtTheEnd() {
        ReportSetup stored = withSections(List.of(s("net_worth", "chart"), s("spending", "bars")));
        ReportSetups.Reconciled result = ReportSetups.reconcile(stored, choices());
        assertThat(keys(result.setup()))
                .containsExactly(
                        "net_worth",
                        "spending",
                        "compare",
                        "cash_flow",
                        "income",
                        "income_spending",
                        "debt",
                        "assets");
        assertThat(result.setup().sections()).allMatch(x -> !x.hidden());
    }

    @Test
    void oldLayoutGetsNewKeysAppended() {
        ReportSetup stored =
                withSections(
                        List.of(
                                s("net_worth", "chart"),
                                s("spending", "bars"),
                                s("cash_flow", "chart"),
                                s("income_spending", "chart")));
        assertThat(keys(ReportSetups.reconcile(stored, choices()).setup()))
                .containsExactly(
                        "net_worth",
                        "spending",
                        "cash_flow",
                        "income_spending",
                        "compare",
                        "income",
                        "debt",
                        "assets");
    }

    @Test
    void listIsOnlyViewForNewSections() {
        validate(withSections(List.of(s("debt", "list"))));
        assertRefused(() -> validate(withSections(List.of(s("debt", "chart")))));
        assertRefused(() -> validate(withSections(List.of(s("compare", "table")))));
        assertRefused(() -> validate(withSections(List.of(s("assets", "bars")))));
    }

    @Test
    void reconcileDropsAnUnknownKey() {
        ReportSetup stored =
                withSections(
                        List.of(
                                s("old_thing", "chart"),
                                s("spending", "bars"),
                                s("cash_flow", "chart"),
                                s("income_spending", "chart"),
                                s("net_worth", "chart")));
        assertThat(keys(ReportSetups.reconcile(stored, choices()).setup()))
                .doesNotContain("old_thing")
                .hasSize(8);
    }

    @Test
    void reconcileFallsBackForAnUnknownView() {
        ReportSetup stored = withSections(List.of(s("spending", "heatmap")));
        ReportSetup.SectionSetup spending =
                ReportSetups.reconcile(stored, choices()).setup().sections().get(0);
        assertThat(spending.view()).isEqualTo("bars");
    }

    @Test
    void reconcileDropsAccountsTheUserNoLongerHas() {
        UUID gone = UUID.randomUUID();
        ReportSetup stored = withFilters(List.of(A1, gone), List.of("dining"), List.of("acme"));
        ReportSetups.Reconciled result = ReportSetups.reconcile(stored, choices(A1));
        assertThat(result.setup().filters().accounts()).containsExactly(A1);
        assertThat(result.setup().filters().categories()).containsExactly("dining");
        assertThat(result.setup().filters().merchants()).containsExactly("acme");
        assertThat(result.droppedFilters()).isEqualTo(1);
    }

    @Test
    void reconcileToleratesNullFilterLists() {
        ReportSetup stored = withFilters(null, null, null);
        ReportSetups.Reconciled result = ReportSetups.reconcile(stored, choices(A1));
        assertThat(result.setup().filters().accounts()).isEmpty();
        assertThat(result.droppedFilters()).isZero();
    }

    @Test
    void validateRefusesDuplicatesUnknownKeysAndBadViews() {
        assertRefused(
                () ->
                        validate(
                                withSections(
                                        List.of(s("spending", "bars"), s("spending", "bars")))));
        assertRefused(() -> validate(withSections(List.of(s("old_thing", "chart")))));
        assertRefused(() -> validate(withSections(List.of(s("spending", "heatmap")))));
    }

    @Test
    void validateRefusesAnotherUsersAccount() {
        assertRefused(
                () -> validate(withFilters(List.of(UUID.randomUUID()), List.of(), List.of())));
    }

    @Test
    void validateAcceptsTheUsersOwnAccount() {
        ReportSetup ok =
                ReportSetups.validate(withFilters(List.of(A1), null, null), choices(A1), TODAY);
        assertThat(ok.filters().accounts()).containsExactly(A1);
        assertThat(ok.filters().categories()).isEmpty();
    }

    @Test
    void validateAcceptsGoodPeriods() {
        validate(withPeriod("relative", "month", null));
        validate(withPeriod("relative", "quarter", null));
        validate(withPeriod("relative", "year", null));
        validate(withPeriod("fixed", null, "month:2026-11"));
        validate(withPeriod("fixed", null, "custom:2026-01-01..2026-03-31"));
    }

    @Test
    void validateRefusesBadPeriods() {
        assertRefused(() -> validate(withPeriod("relative", "week", null)));
        assertRefused(() -> validate(withPeriod("fixed", null, "month:2099-01")));
        assertRefused(() -> validate(withPeriod("fixed", null, "nonsense")));
        assertRefused(() -> validate(withPeriod("sometimes", null, null)));
    }

    @Test
    void validateRefusesBlankOrLongFilterKeys() {
        assertRefused(() -> validate(withFilters(List.of(), List.of(""), List.of())));
        assertRefused(() -> validate(withFilters(List.of(), List.of(), List.of("x".repeat(201)))));
    }

    private static ReportSetup setupWithTab(String tab) {
        return new ReportSetup(ReportSetups.defaultLayout().sections(), null, null, null, tab);
    }

    @Test
    void validateKeepsAKnownTabAndAcceptsNone() {
        assertThat(ReportSetups.validate(setupWithTab("spending"), choices(), TODAY).tab())
                .isEqualTo("spending");
        assertThat(ReportSetups.validate(setupWithTab(null), choices(), TODAY).tab()).isNull();
    }

    @Test
    void validateRefusesAnUnknownTab() {
        assertRefused(() -> ReportSetups.validate(setupWithTab("nope"), choices(), TODAY));
        // The Sankey tab was removed before release; its diagram is on the Spending tab.
        assertRefused(() -> ReportSetups.validate(setupWithTab("sankey"), choices(), TODAY));
    }

    @Test
    void reconcileKeepsAKnownTabAndDropsAnUnknownOne() {
        assertThat(ReportSetups.reconcile(setupWithTab("compare"), choices()).setup().tab())
                .isEqualTo("compare");
        assertThat(ReportSetups.reconcile(setupWithTab("nope"), choices()).setup().tab()).isNull();
    }

    private static ReportSetup.SectionSetup withCards(String key, Map<String, String> cardViews) {
        return new ReportSetup.SectionSetup(
                key, false, key.equals("spending") ? "bars" : "chart", cardViews);
    }

    @Test
    void validateAndReconcileKeepIncomeTab() {
        assertThat(ReportSetups.validate(setupWithTab("income"), choices(), TODAY).tab())
                .isEqualTo("income");
        assertThat(ReportSetups.reconcile(setupWithTab("income"), choices()).setup().tab())
                .isEqualTo("income");
    }

    @Test
    void incomeAcceptsBarsDonutTableAndByCardView() {
        for (String view : List.of("bars", "donut", "table")) {
            validate(withSections(List.of(s("income", view))));
        }
        assertRefused(() -> validate(withSections(List.of(s("income", "chart")))));
        assertRefused(() -> validate(withSections(List.of(s("income", "by_type")))));
        assertRefused(() -> validate(withSections(List.of(s("income", "list")))));

        ReportSetup payer =
                ReportSetups.validate(
                        withSections(
                                List.of(
                                        new ReportSetup.SectionSetup(
                                                "income", false, "donut", Map.of("by", "payer")))),
                        choices(A1),
                        TODAY);
        assertThat(payer.sections().get(0).cardViews()).isEqualTo(Map.of("by", "payer"));
        validate(
                withSections(
                        List.of(
                                new ReportSetup.SectionSetup(
                                        "income", false, "bars", Map.of("by", "category")))));
        assertRefused(
                () ->
                        validate(
                                withSections(
                                        List.of(
                                                new ReportSetup.SectionSetup(
                                                        "income",
                                                        false,
                                                        "bars",
                                                        Map.of("by", "merchant"))))));
        assertRefused(
                () ->
                        validate(
                                withSections(
                                        List.of(
                                                new ReportSetup.SectionSetup(
                                                        "income",
                                                        false,
                                                        "bars",
                                                        Map.of("merchants", "donut"))))));
    }

    @Test
    void reconcileDropsInvalidIncomeCardViews() {
        ReportSetup stored =
                withSections(
                        List.of(
                                new ReportSetup.SectionSetup(
                                        "income", false, "bars", Map.of("by", "merchant"))));
        ReportSetup.SectionSetup income =
                ReportSetups.reconcile(stored, choices()).setup().sections().get(0);
        assertThat(income.cardViews()).isNull();
    }

    @Test
    void acceptsMerchantsCardView() {
        ReportSetup result =
                ReportSetups.validate(
                        withSections(List.of(withCards("spending", Map.of("merchants", "donut")))),
                        choices(A1),
                        TODAY);
        assertThat(result.sections().get(0).cardViews()).isEqualTo(Map.of("merchants", "donut"));
    }

    @Test
    void refusesCardViewsElsewhere() {
        assertRefused(
                () ->
                        validate(
                                withSections(
                                        List.of(
                                                withCards(
                                                        "cash_flow",
                                                        Map.of("merchants", "donut"))))));
    }

    @Test
    void refusesUnknownCardViewKeyOrValue() {
        assertRefused(
                () ->
                        validate(
                                withSections(
                                        List.of(withCards("spending", Map.of("pace", "bars"))))));
        assertRefused(
                () ->
                        validate(
                                withSections(
                                        List.of(
                                                withCards(
                                                        "spending", Map.of("merchants", "pie"))))));
    }

    @Test
    void reconcileDropsUnknownCardViews() {
        ReportSetup stored =
                withSections(
                        List.of(withCards("spending", Map.of("merchants", "pie", "other", "x"))));
        assertThat(spending(ReportSetups.reconcile(stored, choices()).setup()).cardViews())
                .isNull();

        ReportSetup mixed =
                withSections(
                        List.of(withCards("spending", Map.of("merchants", "table", "other", "x"))));
        assertThat(spending(ReportSetups.reconcile(mixed, choices()).setup()).cardViews())
                .isEqualTo(Map.of("merchants", "table"));
    }

    // A setup stored before card views existed reads with none, which the client shows as bars.
    @Test
    void missingCardViewsReadAsBars() {
        ReportSetup stored = withSections(List.of(withCards("spending", null)));
        ReportSetup read = ReportSetups.reconcile(stored, choices()).setup();
        assertThat(spending(read).cardViews()).isNull();
        // And it saves again unchanged.
        assertThat(spending(ReportSetups.validate(read, choices(A1), TODAY)).cardViews()).isNull();
    }

    private static ReportSetup.SectionSetup spending(ReportSetup setup) {
        return setup.sections().stream()
                .filter(s -> s.key().equals("spending"))
                .findFirst()
                .orElseThrow();
    }

    private static ReportSetup withCards(Map<String, List<CardItem>> cards) {
        return new ReportSetup(
                ReportSetups.defaultLayout().sections(), null, null, null, null, cards);
    }

    @Test
    void validateKeepsKnownCardsAndReadsNoneAsNull() {
        Map<String, List<CardItem>> cards =
                Map.of(
                        "net_worth",
                        List.of(new CardItem("debt", true), new CardItem("net_worth", false)));

        assertThat(ReportSetups.validate(withCards(cards), choices(), TODAY).cards())
                .isEqualTo(cards);
        assertThat(ReportSetups.validate(withCards(null), choices(), TODAY).cards()).isNull();
        assertThat(ReportSetups.validate(withCards(Map.of()), choices(), TODAY).cards()).isNull();
    }

    @Test
    void validateRefusesUnknownTabsCardsAndDuplicates() {
        CardItem debt = new CardItem("debt", false);
        assertRefused(() -> validate(withCards(Map.of("income", List.of(debt)))));
        assertRefused(() -> validate(withCards(Map.of("spending", List.of(debt)))));
        assertRefused(() -> validate(withCards(Map.of("net_worth", List.of(debt, debt)))));
        assertRefused(
                () ->
                        validate(
                                withCards(
                                        Map.of(
                                                "net_worth",
                                                java.util.Collections.nCopies(21, debt)))));
    }

    @Test
    void reconcileKeepsCardsDropsUnknownOnesAndLeavesOldReportsWithoutThem() {
        CardItem debt = new CardItem("debt", true);
        ReportSetup stored =
                withCards(
                        Map.of(
                                "net_worth",
                                List.of(debt, new CardItem("gone", false), debt),
                                "nope",
                                List.of(debt)));

        assertThat(ReportSetups.reconcile(stored, choices()).setup().cards())
                .isEqualTo(Map.of("net_worth", List.of(debt)));
        assertThat(ReportSetups.reconcile(withCards(null), choices()).setup().cards()).isNull();
    }

    private static ReportSetup withTags(List<UUID> tags, Boolean untagged) {
        return new ReportSetup(
                ReportSetups.defaultLayout().sections(),
                null,
                new ReportSetup.FilterSetup(null, null, null, tags, untagged),
                null,
                null);
    }

    @Test
    void validateKeepsKnownTagsAndUntagged() {
        var filters =
                ReportSetups.validate(withTags(List.of(TAG), true), choices(), TODAY).filters();
        assertThat(filters.tags()).containsExactly(TAG);
        assertThat(filters.untagged()).isTrue();
        assertRefused(
                () ->
                        ReportSetups.validate(
                                withTags(List.of(UUID.randomUUID()), null), choices(), TODAY));
    }

    @Test
    void reconcileDropsDeletedTagsAndReadsOldReportsAsNone() {
        var read =
                ReportSetups.reconcile(withTags(List.of(TAG, UUID.randomUUID()), true), choices());
        assertThat(read.setup().filters().tags()).containsExactly(TAG);
        assertThat(read.setup().filters().untagged()).isTrue();
        assertThat(read.droppedFilters()).isEqualTo(1);

        // A report saved before tags existed has neither.
        var old = ReportSetups.reconcile(withTags(null, null), choices());
        assertThat(old.setup().filters().tags()).isEmpty();
        assertThat(old.setup().filters().untagged()).isFalse();
        assertThat(old.droppedFilters()).isZero();
    }
}
