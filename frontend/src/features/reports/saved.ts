import {
  CARD_TABS,
  cardPageOf,
  storedCards,
  type ReportCards,
} from "@/features/reports/cards";
import {
  cardViewOf,
  fromSetup as sectionsOf,
  sameViews,
  sectionSetup,
  type ReportSetup,
  type SectionState,
} from "@/features/reports/layout";
import {
  AT_PATTERN,
  CURRENT_MONTH,
  PERIOD_UNITS,
  describePeriod,
  isCurrentPeriod,
  periodOf,
  rangeOf,
  type Period,
  type PeriodUnit,
} from "@/features/reports/period";
import { parseTab, type TabKey } from "@/features/reports/tabs";
import { text } from "@/features/reports/text";
import type { SavedDetail } from "@/features/reports/api";
import {
  parseIncomeBy,
  parseIncomeView,
  parseMerchantsView,
  parseSpendingView,
  rememberedScope,
  toSearch,
  withIncomeBy,
  withIncomeView,
  withMerchantsView,
  withSpendingView,
  withTab,
  scopeOf,
  type ReportParams,
  type ReportScope,
} from "@/features/reports/url-state";
import { ApiError } from "@/lib/api-client";
import { defaultCards, sameCards } from "@/lib/card-layouts";
import { fieldErrors, messageFor } from "@/lib/errors";

/** The filters as a saved setup names them. */
export type Filters = {
  accounts: string[];
  categories: string[];
  merchants: string[];
  tags: string[];
  untagged: boolean;
};

/** Everything a saved report holds, as the page sees it. */
export type ReportState = {
  period: Period;
  scope: ReportScope;
  /** The tab it opens on; null (saved before tabs) opens on the default tab. */
  tab: TabKey | null;
  filters: Filters;
  sections: SectionState[];
  /**
   * Each tab's cards. The page always has every tab's; a stored report may have some or none, and
   * a tab without them shows the viewer's own layout.
   */
  cards?: Partial<ReportCards>;
};

export const filtersOf = (params: ReportParams): Filters => ({
  accounts: params.accountIds,
  categories: params.categoryKeys,
  merchants: params.merchantKeys,
  tags: params.tagIds,
  untagged: params.untagged,
});

export const paramsOf = (state: ReportState): ReportParams => ({
  period: state.period,
  scope: state.scope,
  accountIds: state.filters.accounts,
  categoryKeys: state.filters.categories,
  merchantKeys: state.filters.merchants,
  tagIds: state.filters.tags,
  untagged: state.filters.untagged,
});

/** True when saving `period` should default to moving with the calendar (the current period). */
export const opensRelative = (period: Period, today?: string) =>
  isCurrentPeriod(period, today);

/** The period as concrete dates ("month:2026-12"), so the current one stops following today. */
function fixedRange(period: Period, today?: string): string {
  if (period.kind === "period" && period.at === null && today)
    return `${period.unit}:${periodOf(period.unit, today)}`;
  return rangeOf(period);
}

/**
 * The setup to store. `relative` (the default for the current period) saves only the unit, so the
 * report opens to whatever period is current then; otherwise it keeps these exact dates. Custom dates
 * have no unit, so they are always kept.
 */
export function toSetup(
  state: ReportState,
  {
    today,
    relative = opensRelative(state.period, today),
  }: { today?: string; relative?: boolean },
): ReportSetup {
  const { period } = state;
  return {
    sections: state.sections.map(sectionSetup),
    period:
      relative && period.kind === "period"
        ? { kind: "relative", unit: period.unit }
        : { kind: "fixed", range: fixedRange(period, today) },
    scope: state.scope,
    ...(state.tab && { tab: state.tab }),
    filters: {
      accounts: [...state.filters.accounts],
      categories: [...state.filters.categories],
      merchants: [...state.filters.merchants],
      tags: [...state.filters.tags],
      untagged: state.filters.untagged,
    },
    ...(state.cards && { cards: state.cards }),
  };
}

const unitOf = (value: string | undefined): PeriodUnit | undefined =>
  PERIOD_UNITS.find((u) => u === value);

const CURRENT_KEYS: Record<string, PeriodUnit> = {
  this_month: "month",
  this_quarter: "quarter",
  ytd: "year",
};

/** A stored `range` ("month:2026-11", "custom:2026-01-05..2026-02-10") as the page's period. */
function periodOfRange(range: string): Period {
  if (CURRENT_KEYS[range])
    return { kind: "period", unit: CURRENT_KEYS[range], at: null };
  const [prefix, rest = ""] = range.split(/:(.*)/s);
  if (prefix === "custom") {
    const [from = "", to = ""] = rest.split("..");
    return { kind: "custom", from, to };
  }
  const unit = unitOf(prefix);
  return unit && AT_PATTERN[unit].test(rest)
    ? { kind: "period", unit, at: rest }
    : CURRENT_MONTH;
}

/** What a stored setup opens to. A setup without a period opens to the current month. */
export function fromSetup(setup: ReportSetup | undefined): ReportState {
  const period = setup?.period;
  const unit = unitOf(period?.unit);
  return {
    period:
      period?.kind === "relative" && unit
        ? { kind: "period", unit, at: null }
        : period?.kind === "fixed" && period.range
          ? periodOfRange(period.range)
          : CURRENT_MONTH,
    // Reports saved before the switch existed were the household's.
    scope: scopeOf(setup?.scope) ?? "household",
    tab: parseTab(setup?.tab),
    filters: {
      accounts: setup?.filters?.accounts ?? [],
      categories: setup?.filters?.categories ?? [],
      merchants: setup?.filters?.merchants ?? [],
      // Reports saved before tags have neither.
      tags: setup?.filters?.tags ?? [],
      untagged: setup?.filters?.untagged ?? false,
    },
    sections: sectionsOf(setup),
    cards: storedCards(setup),
  };
}

const sameSet = (a: string[], b: string[]) => {
  const left = new Set(a);
  const right = new Set(b);
  return left.size === right.size && [...left].every((v) => right.has(v));
};

/**
 * True when the page differs from the stored (already reconciled) setup in its period, scope,
 * filters, views, or cards (their order and which are hidden). Browsing tabs, and section order and
 * hidden flags (which no longer drive the page), are not edits. A tab the report stores no cards
 * for is compared with what it opened to, the viewer's own layout (`yours`). A relative period counts
 * as the same while the page shows that unit's current period, however it is written; a fixed one
 * compares its dates.
 */
export function isDirty(
  current: ReportState,
  stored: ReportSetup,
  today?: string,
  yours?: ReportCards,
): boolean {
  const saved = fromSetup(stored);
  const relative = stored.period?.kind !== "fixed";
  const periodMatches = relative
    ? current.period.kind === "period" &&
      saved.period.kind === "period" &&
      current.period.unit === saved.period.unit &&
      isCurrentPeriod(current.period, today)
    : fixedRange(current.period, today) === fixedRange(saved.period, today);
  return (
    !periodMatches ||
    current.scope !== saved.scope ||
    !sameSet(current.filters.accounts, saved.filters.accounts) ||
    !sameSet(current.filters.categories, saved.filters.categories) ||
    !sameSet(current.filters.merchants, saved.filters.merchants) ||
    !sameSet(current.filters.tags, saved.filters.tags) ||
    current.filters.untagged !== saved.filters.untagged ||
    !sameViews(current.sections, saved.sections) ||
    CARD_TABS.some((tab) => {
      const shown = current.cards?.[tab];
      const opened =
        saved.cards?.[tab] ?? yours?.[tab] ?? defaultCards(cardPageOf(tab));
      return shown !== undefined && !sameCards(shown, opened);
    })
  );
}

/** What the report will open to next time: "Opens to the current month" or "Always November 2026". */
export function periodLine(
  period: Period,
  relative: boolean,
  today?: string,
): string {
  if (relative && period.kind === "period")
    return text.saved.opensTo[period.unit];
  const fixed = fixedRange(period, today);
  return text.saved.always(describePeriod(periodOfRange(fixed), today));
}

/**
 * The words for a refused name: the server's own message for a clash or a bad name (it names the
 * report), else null. Anything else is a request-level error, given by `requestError`.
 */
export function nameError(error: unknown): string | null {
  if (error instanceof ApiError && error.code === "conflict") {
    const detail = (error.body as { detail?: unknown } | null)?.detail;
    if (typeof detail === "string") return detail;
  }
  return fieldErrors(error).name ?? null;
}

export const requestError = (error: unknown): string | null =>
  error && !nameError(error) ? messageFor(error) : null;

/**
 * The Reports address that opens a saved report as the Saved reports menu does: its id, period,
 * filters, Spending, merchants, and Income views, and tab (for links from outside the page, such as
 * the command bar).
 */
export function savedReportPath(saved: SavedDetail): string {
  const state = fromSetup(saved.setup);
  const view = parseSpendingView(
    new URLSearchParams({
      spendingView:
        state.sections.find((s) => s.key === "spending")?.view ?? "",
    }),
  );
  const merchants = parseMerchantsView(
    new URLSearchParams({
      merchantsView: cardViewOf(
        state.sections.find((s) => s.key === "spending"),
        "merchants",
      ),
    }),
  );
  const income = state.sections.find((s) => s.key === "income");
  const incomeView = parseIncomeView(
    new URLSearchParams({ incomeView: income?.view ?? "" }),
  );
  const incomeBy = parseIncomeBy(
    new URLSearchParams({ incomeBy: cardViewOf(income, "by") }),
  );
  const search = withTab(
    withIncomeBy(
      withIncomeView(
        withMerchantsView(
          withSpendingView(toSearch(paramsOf(state), rememberedScope()), view),
          merchants,
        ),
        incomeView,
      ),
      incomeBy,
    ),
    state.tab,
  );
  if (saved.id) search.set("report", saved.id);
  return `/reports?${search.toString()}`;
}
