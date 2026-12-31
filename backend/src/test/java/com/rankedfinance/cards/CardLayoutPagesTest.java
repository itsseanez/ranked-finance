package com.rankedfinance.cards;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.Test;

class CardLayoutPagesTest {

    private static CardItem shown(String key) {
        return new CardItem(key, false);
    }

    private static void assertRefused(Runnable call) {
        assertThatThrownBy(call::run)
                .isInstanceOfSatisfying(
                        ApiException.class,
                        e -> assertThat(e.code()).isEqualTo(ErrorCode.VALIDATION_FAILED));
    }

    /** The frontend pins the same list in card-layouts.test.ts: change both together. */
    @Test
    void pagesAndCardsArePinned() {
        assertThat(CardLayoutPages.CARD_KEYS)
                .isEqualTo(
                        Map.of(
                                "home", List.of("net_worth", "road_to_legend", "compare"),
                                "reports.cash_flow", List.of("cash_flow", "income_spending"),
                                "reports.spending",
                                        List.of("where_it_went", "merchants", "pace", "compared"),
                                "reports.net_worth", List.of("net_worth", "assets", "debt"),
                                "reports.compare",
                                        List.of("rank", "wealth", "income_spending", "debt")));
        assertThat(CardLayoutPages.DEVICES).containsExactlyInAnyOrder("web", "phone");
        assertThat(CardLayoutPages.REPORT_TAB_PAGES)
                .isEqualTo(
                        Map.of(
                                "cash_flow", "reports.cash_flow",
                                "spending", "reports.spending",
                                "net_worth", "reports.net_worth",
                                "compare", "reports.compare"));
    }

    @Test
    void validCardsKeepTheirOrderAndAreCopied() {
        List<CardItem> sent = new ArrayList<>();
        sent.add(new CardItem("pace", true));
        sent.add(shown("merchants"));

        List<CardItem> valid = CardLayoutPages.validateCards("reports.spending", sent);
        sent.clear();

        assertThat(valid).containsExactly(new CardItem("pace", true), shown("merchants"));
        assertThatThrownBy(() -> valid.add(shown("compared")))
                .isInstanceOf(UnsupportedOperationException.class);
    }

    @Test
    void refusesUnknownPagesAndDevices() {
        CardLayoutPages.validatePage("home");
        CardLayoutPages.validateDevice("phone");
        assertRefused(() -> CardLayoutPages.validatePage("reports.income"));
        assertRefused(() -> CardLayoutPages.validatePage(null));
        assertRefused(() -> CardLayoutPages.validateDevice("tablet"));
        assertRefused(() -> CardLayoutPages.validateDevice(null));
        assertRefused(() -> CardLayoutPages.validateCards("nope", List.of()));
    }

    @Test
    void refusesBadCardLists() {
        assertRefused(() -> CardLayoutPages.validateCards("home", null));
        assertRefused(
                () ->
                        CardLayoutPages.validateCards(
                                "home", Collections.singletonList((CardItem) null)));
        assertRefused(() -> CardLayoutPages.validateCards("home", List.of(shown("merchants"))));
        assertRefused(() -> CardLayoutPages.validateCards("home", List.of(shown(null))));
        assertRefused(
                () ->
                        CardLayoutPages.validateCards(
                                "home", List.of(shown("compare"), new CardItem("compare", true))));
        assertThatThrownBy(
                        () ->
                                CardLayoutPages.validateCards(
                                        "home", Collections.nCopies(21, shown("compare"))))
                .isInstanceOf(ApiException.class)
                .hasMessageContaining("20");
    }

    @Test
    void reportCardsAreValidatedPerTab() {
        Map<String, List<CardItem>> good =
                Map.of("net_worth", List.of(new CardItem("debt", true), shown("assets")));
        assertThat(CardLayoutPages.validateReportCards(good)).isEqualTo(good);
        assertThat(CardLayoutPages.validateReportCards(null)).isNull();
        assertThat(CardLayoutPages.validateReportCards(Map.of())).isNull();
        assertRefused(
                () -> CardLayoutPages.validateReportCards(Map.of("income", List.of(shown("by")))));
        assertRefused(
                () ->
                        CardLayoutPages.validateReportCards(
                                Map.of("spending", List.of(shown("debt")))));
        assertRefused(
                () ->
                        CardLayoutPages.validateReportCards(
                                Collections.singletonMap("spending", null)));
    }

    @Test
    void reconcileDropsUnknownTabsAndUnknownOrDuplicateCards() {
        Map<String, List<CardItem>> stored = new LinkedHashMap<>();
        stored.put("nope", List.of(shown("debt")));
        stored.put("compare", null);
        stored.put(
                "net_worth",
                Arrays.asList(
                        new CardItem("debt", true),
                        shown("gone"),
                        null,
                        shown("debt"),
                        shown("net_worth")));

        assertThat(CardLayoutPages.reconcileReportCards(stored))
                .isEqualTo(
                        Map.of(
                                "net_worth",
                                List.of(new CardItem("debt", true), shown("net_worth"))));
        assertThat(CardLayoutPages.reconcileReportCards(null)).isNull();
        assertThat(CardLayoutPages.reconcileReportCards(Map.of("nope", List.of()))).isNull();
    }
}
