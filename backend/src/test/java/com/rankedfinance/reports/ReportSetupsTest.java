package com.rankedfinance.reports;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import java.time.LocalDate;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class ReportSetupsTest {

    private static final LocalDate TODAY = LocalDate.of(2026, 12, 22);
    private static final UUID A1 = UUID.randomUUID();

    private static ReportSetup.SectionSetup s(String key, String view) {
        return new ReportSetup.SectionSetup(key, false, view);
    }

    private static ReportSetup withSections(List<ReportSetup.SectionSetup> sections) {
        return new ReportSetup(sections, null, null);
    }

    private static ReportSetup withPeriod(String kind, String unit, String range) {
        return new ReportSetup(
                ReportSetups.defaultLayout().sections(),
                new ReportSetup.PeriodSetup(kind, unit, range),
                null);
    }

    private static ReportSetup withFilters(
            List<UUID> accounts, List<String> categories, List<String> merchants) {
        return new ReportSetup(
                ReportSetups.defaultLayout().sections(),
                null,
                new ReportSetup.FilterSetup(accounts, categories, merchants));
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
        ReportSetups.validate(setup, Set.of(A1), TODAY);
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
        ReportSetup result = ReportSetups.reconcile(stored, Set.of()).setup();
        assertThat(result.sections().get(0).view()).isEqualTo("by_type");
        assertThat(result.sections().get(1).view()).isEqualTo("chart");
    }

    @Test
    void defaultLayoutListsTheFourSectionsShown() {
        ReportSetup layout = ReportSetups.defaultLayout();
        assertThat(keys(layout))
                .containsExactly("cash_flow", "spending", "income_spending", "net_worth");
        assertThat(layout.sections()).allMatch(x -> !x.hidden());
        assertThat(layout.sections().stream().map(ReportSetup.SectionSetup::view))
                .containsExactly("chart", "bars", "chart", "chart");
        assertThat(layout.period()).isNull();
        assertThat(layout.filters()).isNull();
    }

    @Test
    void reconcileAppendsAMissingSectionShownAtTheEnd() {
        ReportSetup stored = withSections(List.of(s("net_worth", "chart"), s("spending", "bars")));
        ReportSetups.Reconciled result = ReportSetups.reconcile(stored, Set.of());
        assertThat(keys(result.setup()))
                .containsExactly("net_worth", "spending", "cash_flow", "income_spending");
        assertThat(result.setup().sections()).allMatch(x -> !x.hidden());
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
        assertThat(keys(ReportSetups.reconcile(stored, Set.of()).setup()))
                .doesNotContain("old_thing")
                .hasSize(4);
    }

    @Test
    void reconcileFallsBackForAnUnknownView() {
        ReportSetup stored = withSections(List.of(s("spending", "heatmap")));
        ReportSetup.SectionSetup spending =
                ReportSetups.reconcile(stored, Set.of()).setup().sections().get(0);
        assertThat(spending.view()).isEqualTo("bars");
    }

    @Test
    void reconcileDropsAccountsTheUserNoLongerHas() {
        UUID gone = UUID.randomUUID();
        ReportSetup stored = withFilters(List.of(A1, gone), List.of("dining"), List.of("acme"));
        ReportSetups.Reconciled result = ReportSetups.reconcile(stored, Set.of(A1));
        assertThat(result.setup().filters().accounts()).containsExactly(A1);
        assertThat(result.setup().filters().categories()).containsExactly("dining");
        assertThat(result.setup().filters().merchants()).containsExactly("acme");
        assertThat(result.droppedFilters()).isEqualTo(1);
    }

    @Test
    void reconcileToleratesNullFilterLists() {
        ReportSetup stored = withFilters(null, null, null);
        ReportSetups.Reconciled result = ReportSetups.reconcile(stored, Set.of(A1));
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
                ReportSetups.validate(withFilters(List.of(A1), null, null), Set.of(A1), TODAY);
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
}
