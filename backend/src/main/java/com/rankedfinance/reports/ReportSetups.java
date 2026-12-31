package com.rankedfinance.reports;

import com.rankedfinance.cards.CardLayoutPages;
import com.rankedfinance.common.ViewScope;
import com.rankedfinance.errors.ApiException;
import com.rankedfinance.errors.ErrorCode;
import com.rankedfinance.reports.ReportSetup.FilterSetup;
import com.rankedfinance.reports.ReportSetup.PeriodSetup;
import com.rankedfinance.reports.ReportSetup.SectionSetup;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/** Pure rules for report setups: the default layout, checking on write, repairing on read. */
public final class ReportSetups {

    /**
     * The sections in their default order. The rank line is not a section. {@code compare}, {@code
     * debt}, and {@code assets} are the peer sections; each has the one view {@code list}.
     */
    public static final List<String> SECTION_KEYS =
            List.of(
                    "compare",
                    "cash_flow",
                    "spending",
                    "income",
                    "income_spending",
                    "net_worth",
                    "debt",
                    "assets");

    /**
     * The Reports tabs a saved report can open on. Tab keys, not section keys: the {@code
     * cash_flow} tab shows the {@code cash_flow} and {@code income_spending} sections.
     */
    public static final List<String> TAB_KEYS =
            List.of("cash_flow", "spending", "income", "net_worth", "compare");

    private static final List<String> LIST_VIEWS = List.of("list");
    private static final List<String> CHART_VIEWS = List.of("chart", "table");
    private static final List<String> NET_WORTH_VIEWS = List.of("chart", "by_type", "table");
    private static final List<String> SPENDING_VIEWS = List.of("bars", "donut", "table");

    /** Section key to the cards inside it that have their own view, and each card's views. */
    private static final Map<String, Map<String, List<String>>> CARD_VIEWS =
            Map.of(
                    "spending", Map.of("merchants", SPENDING_VIEWS),
                    "income", Map.of("by", List.of("category", "payer")));

    private static final Set<String> UNITS = Set.of("month", "quarter", "year");
    private static final int MAX_KEY_LENGTH = 200;

    /** The result of repairing a stored setup, plus how many account and tag filters had to go. */
    public record Reconciled(ReportSetup setup, int droppedFilters) {}

    private ReportSetups() {}

    public static ReportSetup defaultLayout() {
        List<SectionSetup> sections = new ArrayList<>();
        for (String key : SECTION_KEYS) {
            sections.add(new SectionSetup(key, false, defaultView(key), null));
        }
        return new ReportSetup(List.copyOf(sections), null, null, null, null);
    }

    private static String defaultView(String key) {
        return switch (key) {
            case "spending", "income" -> "bars";
            case "compare", "debt", "assets" -> "list";
            default -> "chart";
        };
    }

    private static List<String> viewsFor(String key) {
        return switch (key) {
            case "compare", "debt", "assets" -> LIST_VIEWS;
            case "spending", "income" -> SPENDING_VIEWS;
            case "net_worth" -> NET_WORTH_VIEWS;
            default -> CHART_VIEWS;
        };
    }

    /**
     * What a viewer may filter a report by. Accounts: {@code visible} (the household's shared
     * accounts plus their own private ones) in the household view, {@code owned} (the accounts they
     * own) in Just me. {@code tags}: the household's tags, in either view.
     */
    public record FilterChoices(Set<UUID> visible, Set<UUID> owned, Set<UUID> tags) {

        Set<UUID> forScope(String scope) {
            return ViewScope.ME.value().equals(scope) ? owned : visible;
        }
    }

    /**
     * Checks a setup on write and returns a normalized copy (null filter lists become empty, a
     * missing scope becomes {@code household}). A missing or unknown view or scope is refused, not
     * defaulted. Throws {@code VALIDATION_FAILED}.
     */
    public static ReportSetup validate(ReportSetup setup, FilterChoices choices, LocalDate today) {
        if (setup == null || setup.sections() == null) {
            throw refuse("A report needs a list of sections.");
        }
        Set<String> seen = new HashSet<>();
        List<SectionSetup> sections = new ArrayList<>();
        for (SectionSetup section : setup.sections()) {
            if (section == null || section.key() == null || !SECTION_KEYS.contains(section.key())) {
                throw refuse("Unknown section.");
            }
            if (!seen.add(section.key())) {
                throw refuse("Each section can appear only once.");
            }
            if (section.view() == null || !viewsFor(section.key()).contains(section.view())) {
                throw refuse("That view isn't available for this section.");
            }
            Map<String, String> cardViews = section.cardViews();
            if (cardViews != null && !cardViews.isEmpty()) {
                if (!knownCardViews(section.key(), cardViews).equals(cardViews)) {
                    throw refuse("That view isn't available for this section.");
                }
                cardViews = Map.copyOf(cardViews);
            } else {
                cardViews = null;
            }
            sections.add(
                    new SectionSetup(section.key(), section.hidden(), section.view(), cardViews));
        }
        String scope = validScope(setup.scope());
        return new ReportSetup(
                List.copyOf(sections),
                validPeriod(setup.period(), today),
                validFilters(setup.filters(), choices.forScope(scope), choices.tags()),
                scope,
                validTab(setup.tab()),
                CardLayoutPages.validateReportCards(setup.cards()));
    }

    private static String validTab(String tab) {
        if (tab != null && !TAB_KEYS.contains(tab)) {
            throw refuse("Unknown tab.");
        }
        return tab;
    }

    private static String validScope(String scope) {
        if (scope == null) {
            return ViewScope.HOUSEHOLD.value();
        }
        for (ViewScope known : ViewScope.values()) {
            if (known.value().equals(scope)) {
                return scope;
            }
        }
        throw refuse("The view must be household or me.");
    }

    private static PeriodSetup validPeriod(PeriodSetup period, LocalDate today) {
        if (period == null) {
            return null;
        }
        if ("relative".equals(period.kind())) {
            if (period.unit() == null || !UNITS.contains(period.unit())) {
                throw refuse("The period unit must be month, quarter, or year.");
            }
            return new PeriodSetup("relative", period.unit(), null);
        }
        if ("fixed".equals(period.kind())) {
            if (period.range() == null || period.range().isBlank()) {
                throw refuse("A fixed period needs a range.");
            }
            // Throws a VALIDATION_FAILED ApiException for ranges that don't parse or are in the
            // future.
            ReportRange.parse(period.range(), today);
            return new PeriodSetup("fixed", null, period.range().trim());
        }
        throw refuse("The period must be relative or fixed.");
    }

    private static FilterSetup validFilters(
            FilterSetup filters, Set<UUID> userAccountIds, Set<UUID> tagIds) {
        if (filters == null) {
            return null;
        }
        List<UUID> accounts = orEmpty(filters.accounts());
        for (UUID id : accounts) {
            if (id == null || !userAccountIds.contains(id)) {
                throw refuse("One of the accounts isn't yours.");
            }
        }
        List<UUID> tags = orEmpty(filters.tags());
        for (UUID id : tags) {
            if (id == null || !tagIds.contains(id)) {
                throw refuse("One of the tags doesn't exist.");
            }
        }
        List<String> categories = orEmpty(filters.categories());
        List<String> merchants = orEmpty(filters.merchants());
        for (String key : categories) {
            checkKey(key);
        }
        for (String key : merchants) {
            checkKey(key);
        }
        return new FilterSetup(
                List.copyOf(accounts),
                List.copyOf(categories),
                List.copyOf(merchants),
                List.copyOf(tags),
                Boolean.TRUE.equals(filters.untagged()));
    }

    private static void checkKey(String key) {
        if (key == null || key.isBlank() || key.length() > MAX_KEY_LENGTH) {
            throw refuse("Filter keys must be 1 to 200 characters.");
        }
    }

    /**
     * Repairs a stored setup on read so older saves keep opening: unknown sections go, missing ones
     * are appended shown, an unknown view falls back to the default, a missing or unknown scope
     * reads as {@code household}, and accounts this viewer can't pick in that scope, and tags since
     * deleted, are dropped (counted). So a shared Just me report shows each viewer their own
     * accounts. Category and merchant keys are never dropped. Unknown tabs and cards go; a report
     * without cards keeps none.
     */
    public static Reconciled reconcile(ReportSetup stored, FilterChoices choices) {
        String scope =
                stored != null && ViewScope.ME.value().equals(stored.scope())
                        ? ViewScope.ME.value()
                        : ViewScope.HOUSEHOLD.value();
        Set<UUID> userAccountIds = choices.forScope(scope);
        // LinkedHashMap keeps insertion order, so known keys stay in their stored order.
        Map<String, SectionSetup> byKey = new LinkedHashMap<>();
        if (stored != null && stored.sections() != null) {
            for (SectionSetup section : stored.sections()) {
                if (section == null
                        || section.key() == null
                        || !SECTION_KEYS.contains(section.key())
                        || byKey.containsKey(section.key())) {
                    continue;
                }
                String view =
                        section.view() != null && viewsFor(section.key()).contains(section.view())
                                ? section.view()
                                : defaultView(section.key());
                Map<String, String> cards =
                        section.cardViews() == null
                                ? Map.of()
                                : knownCardViews(section.key(), section.cardViews());
                byKey.put(
                        section.key(),
                        new SectionSetup(
                                section.key(),
                                section.hidden(),
                                view,
                                cards.isEmpty() ? null : cards));
            }
        }
        for (String key : SECTION_KEYS) {
            byKey.computeIfAbsent(key, k -> new SectionSetup(k, false, defaultView(k), null));
        }

        FilterSetup filters = null;
        int dropped = 0;
        if (stored != null && stored.filters() != null) {
            List<UUID> accounts = orEmpty(stored.filters().accounts());
            List<UUID> kept = accounts.stream().filter(userAccountIds::contains).toList();
            List<UUID> tags = orEmpty(stored.filters().tags());
            List<UUID> keptTags = tags.stream().filter(choices.tags()::contains).toList();
            dropped = accounts.size() - kept.size() + tags.size() - keptTags.size();
            filters =
                    new FilterSetup(
                            kept,
                            List.copyOf(orEmpty(stored.filters().categories())),
                            List.copyOf(orEmpty(stored.filters().merchants())),
                            keptTags,
                            Boolean.TRUE.equals(stored.filters().untagged()));
        }
        PeriodSetup period = stored == null ? null : stored.period();
        // An unknown tab (from a newer version, say) opens on the default tab instead.
        String tab =
                stored != null && stored.tab() != null && TAB_KEYS.contains(stored.tab())
                        ? stored.tab()
                        : null;
        return new Reconciled(
                new ReportSetup(
                        List.copyOf(byKey.values()),
                        period,
                        filters,
                        scope,
                        tab,
                        stored == null
                                ? null
                                : CardLayoutPages.reconcileReportCards(stored.cards())),
                dropped);
    }

    /** The entries of {@code cardViews} this section allows, with a known view; the rest go. */
    private static Map<String, String> knownCardViews(String key, Map<String, String> cardViews) {
        Map<String, List<String>> allowed = CARD_VIEWS.getOrDefault(key, Map.of());
        Map<String, String> kept = new LinkedHashMap<>();
        cardViews.forEach(
                (card, view) -> {
                    List<String> views = card == null ? null : allowed.get(card);
                    if (views != null && view != null && views.contains(view)) {
                        kept.put(card, view);
                    }
                });
        return Map.copyOf(kept);
    }

    private static <T> List<T> orEmpty(List<T> list) {
        return list == null ? List.of() : list;
    }

    private static ApiException refuse(String message) {
        return new ApiException(ErrorCode.VALIDATION_FAILED, message);
    }
}
