package com.rankedfinance.cards;

import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The server's one list of customizable pages and their cards, and the pure rules for checking a
 * layout. The frontend has the same list in {@code card-layouts.ts}; a test on each side pins it.
 * Reports' Income tab has a single card, so it isn't customizable.
 */
public final class CardLayoutPages {

    /** Page to its card keys, in default order. */
    public static final Map<String, List<String>> CARD_KEYS =
            Map.of(
                    "home", List.of("net_worth", "road_to_legend", "compare"),
                    "reports.cash_flow", List.of("cash_flow", "income_spending"),
                    "reports.spending", List.of("where_it_went", "merchants", "pace", "compared"),
                    "reports.net_worth", List.of("net_worth", "assets", "debt"),
                    "reports.compare", List.of("rank", "wealth", "income_spending", "debt"));

    /** Phone width has its own layout; {@code web} is everything wider. */
    public static final Set<String> DEVICES = Set.of("web", "phone");

    /** Reports tab key (as saved reports name it) to its page. */
    public static final Map<String, String> REPORT_TAB_PAGES =
            Map.of(
                    "cash_flow", "reports.cash_flow",
                    "spending", "reports.spending",
                    "net_worth", "reports.net_worth",
                    "compare", "reports.compare");

    public static final int MAX_CARDS = 20;

    private CardLayoutPages() {}

    public static void validatePage(String page) {
        // Map.of and Set.of throw on a null lookup, so null is checked first.
        if (page == null || !CARD_KEYS.containsKey(page)) {
            throw refuse("Unknown page.");
        }
    }

    public static void validateDevice(String device) {
        if (device == null || !DEVICES.contains(device)) {
            throw refuse("The device must be web or phone.");
        }
    }

    /**
     * Checks a page's cards on write and returns an immutable copy. The list may leave cards out;
     * the client shows those at their default place.
     */
    public static List<CardItem> validateCards(String page, List<CardItem> cards) {
        validatePage(page);
        if (cards == null) {
            throw refuse("A layout needs a list of cards.");
        }
        if (cards.size() > MAX_CARDS) {
            throw refuse("A layout can have at most " + MAX_CARDS + " cards.");
        }
        List<String> known = CARD_KEYS.get(page);
        Set<String> seen = new HashSet<>();
        for (CardItem card : cards) {
            if (card == null || card.key() == null || !known.contains(card.key())) {
                throw refuse("Unknown card for this page.");
            }
            if (!seen.add(card.key())) {
                throw refuse("Each card can appear only once.");
            }
        }
        return List.copyOf(cards);
    }

    /**
     * Checks a saved report's cards (tab key to that tab's cards) on write. None at all reads as
     * null: each tab then shows the viewer's own layout.
     */
    public static Map<String, List<CardItem>> validateReportCards(
            Map<String, List<CardItem>> cards) {
        if (cards == null || cards.isEmpty()) {
            return null;
        }
        Map<String, List<CardItem>> valid = new LinkedHashMap<>();
        cards.forEach(
                (tab, items) -> {
                    String page = tab == null ? null : REPORT_TAB_PAGES.get(tab);
                    if (page == null) {
                        throw refuse("Unknown tab for cards.");
                    }
                    valid.put(tab, validateCards(page, items));
                });
        return Map.copyOf(valid);
    }

    /**
     * Repairs a saved report's stored cards on read: unknown tabs, unknown cards, and repeats go.
     * Cards added since aren't filled in here; the client puts them at their default place.
     */
    public static Map<String, List<CardItem>> reconcileReportCards(
            Map<String, List<CardItem>> stored) {
        if (stored == null) {
            return null;
        }
        Map<String, List<CardItem>> kept = new LinkedHashMap<>();
        stored.forEach(
                (tab, items) -> {
                    String page = tab == null ? null : REPORT_TAB_PAGES.get(tab);
                    if (page != null && items != null) {
                        kept.put(tab, knownCards(CARD_KEYS.get(page), items));
                    }
                });
        return kept.isEmpty() ? null : Map.copyOf(kept);
    }

    private static List<CardItem> knownCards(List<String> known, List<CardItem> items) {
        Set<String> seen = new HashSet<>();
        List<CardItem> kept = new ArrayList<>();
        for (CardItem card : items) {
            if (card != null
                    && card.key() != null
                    && known.contains(card.key())
                    && seen.add(card.key())) {
                kept.add(card);
            }
        }
        return List.copyOf(kept);
    }

    private static ApiException refuse(String message) {
        return new ApiException(ErrorCode.VALIDATION_FAILED, message);
    }
}
