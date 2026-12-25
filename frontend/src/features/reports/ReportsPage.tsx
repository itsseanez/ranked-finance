import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import { PageSubtitle } from "@/components/PageSubtitle";
import { PageTitle } from "@/components/PageTitle";
import { SegmentedControl } from "@/components/SegmentedControl";
import { textLink } from "@/components/styles";
import { AssetsSection } from "@/features/reports/AssetsSection";
import { CashFlowSection } from "@/features/reports/CashFlowSection";
import { CompareSection } from "@/features/reports/CompareSection";
import { DebtSection } from "@/features/reports/DebtSection";
import { DrillDown } from "@/features/reports/DrillDown";
import { HiddenSections } from "@/features/reports/HiddenSections";
import { FilterBar } from "@/features/reports/FilterBar";
import { IncomeSpendingSection } from "@/features/reports/IncomeSpendingSection";
import { NetWorthSection } from "@/features/reports/NetWorthSection";
import { goToSection, sectionId } from "@/features/reports/peer-figures";
import { PeriodPicker } from "@/features/reports/PeriodPicker";
import { RankLine } from "@/features/reports/RankLine";
import { SavedReportsHeader } from "@/features/reports/SavedReportsHeader";
import type { SectionFrame } from "@/features/reports/SectionCard";
import {
  filtersOf,
  fromSetup as savedStateOf,
  paramsOf,
  type ReportState,
} from "@/features/reports/saved";
import { SortableSections } from "@/features/reports/SortableSections";
import { SpendingSection } from "@/features/reports/SpendingSection";
import {
  accountsInScope,
  useAccountOptions,
  useReport,
  type SavedDetail,
} from "@/features/reports/api";
import type { Drill } from "@/features/reports/drill";
import {
  CURRENT_MONTH,
  describePeriod,
  resolveLegacy,
  type Period,
  type ShownPeriod,
} from "@/features/reports/period";
import {
  move,
  setHidden,
  setView,
  type SectionKey,
  type SectionState,
} from "@/features/reports/layout";
import { text } from "@/features/reports/text";
import { useLayoutSections } from "@/features/reports/useLayoutSections";
import { useOpenReport } from "@/features/reports/useOpenReport";
import {
  hasSpendingView,
  parseSpendingView,
  rememberScope,
  scopeFor,
  useReportId,
  useReportTab,
  useReportParams,
  useSpendingView,
  type ReportParams,
  type ReportScope,
} from "@/features/reports/url-state";
import { useLocation, useSearchParams } from "react-router";
import { useCanEdit } from "@/lib/can-edit";
import { useIsOnePerson } from "@/lib/household-size";
import { useMe } from "@/lib/me";
import { useCategories } from "@/lib/categories";
import { fieldErrors, messageFor } from "@/lib/errors";
import { formatDate } from "@/lib/money";

export function ReportsPage() {
  const [urlParams, setParams] = useReportParams();
  // Guests own no accounts: they see the household only, with no switch, whatever the link says.
  const canEdit = useCanEdit();
  // A household of one person has no scope to pick: Just me, whatever the link or the remembered
  // choice says (which stays as it was). Until that's known, the report waits rather than ask for
  // a scope it may have to drop, and the switch stays hidden.
  const alone = useIsOnePerson();
  const params = useMemo(
    () => scopeFor(urlParams, canEdit, alone === true),
    [urlParams, canEdit, alone],
  );
  const roleKnown = useMe().data?.role !== undefined;
  const report = useReport(params, roleKnown && !(canEdit && alone === null));
  const showScopeSwitch = canEdit && alone === false;
  const [reportId, showReport] = useReportId();
  const [urlTab] = useReportTab();
  // With a saved report open, its sections are the page's and your layout is left alone. A guest's
  // rearranging changes the page only: the server keeps no layout for them.
  const layout = useLayoutSections(reportId === null && canEdit);
  const opened = useOpenReport(reportId);
  const reportOpen = reportId !== null && !opened.detail.isError;
  const { sections, setSections } = reportOpen ? opened : layout;
  const isPending = layout.isPending || (reportOpen && opened.detail.isPending);
  const { saveFailed, retry } = layout;
  const [search] = useSearchParams();
  const { hash } = useLocation();
  const [, setUrlSpendingView] = useSpendingView();
  const [drill, setDrill] = useState<Drill | null>(null);
  const categories = useCategories();
  const data = report.data;
  const errors = fieldErrors(report.error);
  const { range: rangeError, ...otherErrors } = errors;
  const otherMessages = Object.values(otherErrors);

  // An old link's preset (last month, last 12 months) depends on today, which only the server
  // knows: once its report arrives, the URL switches to the period the server resolved.
  const { period } = params;
  const legacyRange = period.kind === "legacy" ? period.range : null;
  const resolvedRange = data?.range;
  const resolvedFrom = data?.from;
  const resolvedTo = data?.to;
  useEffect(() => {
    if (!legacyRange || resolvedRange !== legacyRange) return;
    if (!resolvedFrom || !resolvedTo) return;
    setParams({
      ...params,
      period: resolveLegacy(
        { kind: "legacy", range: legacyRange },
        resolvedFrom,
        resolvedTo,
      ),
    });
  }, [legacyRange, resolvedRange, resolvedFrom, resolvedTo, params, setParams]);
  const shownPeriod: ShownPeriod =
    period.kind === "legacy" ? CURRENT_MONTH : period;

  // Stable, so the picker's effect (a period after today → the current month) runs only on change.
  const setPeriod = useCallback(
    (next: Period) => setParams({ ...params, period: next }),
    [params, setParams],
  );

  // A link to a section (Home's How you compare card) lands on it once the page has loaded.
  const targetId = hash.startsWith(`#${sectionId("")}`) ? hash.slice(1) : null;
  const targetShown =
    targetId != null &&
    sections.some((s) => !s.hidden && sectionId(s.key) === targetId);
  const loaded = !!data;
  // Once per link: later data (a new period or filter) must not pull the person back.
  const scrolledTo = useRef<string | null>(null);
  useEffect(() => {
    if (!targetId) scrolledTo.current = null;
    else if (targetShown && loaded && scrolledTo.current !== targetId) {
      scrolledTo.current = targetId;
      goToSection(targetId);
    }
  }, [targetId, targetShown, loaded]);

  const names = new Map<string, string>();
  for (const g of categories.data ?? []) {
    if (g.key) names.set(g.key, g.name ?? g.key);
    for (const c of g.categories ?? [])
      if (c.key) names.set(c.key, c.name ?? c.key);
  }
  const nameOf = (key: string | undefined) =>
    key ? (text.flowNames[key] ?? names.get(key) ?? key) : "";

  // Merchants picked from a search keep their names after the search changes (chips and print).
  const [picked, setPicked] = useState<Record<string, string>>({});
  const merchantNames = {
    ...Object.fromEntries(
      (data?.spending?.topMerchants ?? []).map((m) => [
        m.merchantKey ?? "",
        m.merchant ?? "",
      ]),
    ),
    ...picked,
  };
  const accounts = useAccountOptions();
  const accountNames = new Map(
    (accounts.data ?? []).map((a) => [a.id ?? "", a.name ?? ""]),
  );

  // Switching keeps the account filter's picks that the new view offers; a private account
  // counts for nothing in Household, and someone else's account is never in Just me.
  const setScope = (scope: ReportScope) => {
    rememberScope(scope);
    const offered = new Set(
      accountsInScope(accounts.data ?? [], scope).map((a) => a.id),
    );
    setParams({
      ...params,
      scope,
      accountIds: params.accountIds.filter((id) => offered.has(id)),
    });
  };

  // Peer parts inside sections compare shared accounts; a one-person household's Just me is the
  // same money only without private accounts. Until the accounts load, assume there are some.
  const peerContext = {
    alone: alone === true,
    hasPrivateAccounts:
      accounts.data?.some((a) => a.visibility === "private") ?? true,
  };
  const sectionProps = data && {
    report: data,
    params,
    nameOf,
    onDrill: setDrill,
    peerContext,
  };

  const titles: Record<SectionKey, string> = {
    compare: text.compare.title,
    debt: text.debt.title,
    assets: text.assets.title,
    cash_flow: text.cashFlow.title,
    spending: text.spending.title,
    income_spending: text.incomeSpending.title,
    net_worth: text.netWorth.title,
  };
  const titleOf = (key: SectionKey) => titles[key];
  const shown = sections.filter((s) => !s.hidden);
  const hiddenKeys = sections.filter((s) => s.hidden).map((s) => s.key);
  const shownKeys = shown.map((s) => s.key);
  // The peer sections read GET /api/v1/peers, not the report: they take the home currency, and the
  // scorecard links only to sections on the page.
  const currency = data?.currency ?? "USD";
  const peerSection = (key: SectionKey, frame: SectionFrame) =>
    key === "compare" ? (
      <CompareSection frame={frame} shown={shownKeys} currency={currency} />
    ) : key === "debt" ? (
      <DebtSection frame={frame} currency={currency} />
    ) : key === "assets" ? (
      <AssetsSection frame={frame} currency={currency} />
    ) : null;
  const components = {
    cash_flow: CashFlowSection,
    spending: SpendingSection,
    income_spending: IncomeSpendingSection,
    net_worth: NetWorthSection,
  };
  // A valid Spending view in the URL (a bookmark, or what was last picked) beats the layout's.
  const viewOf = (key: SectionKey, view: string) =>
    key === "spending" && hasSpendingView(search)
      ? parseSpendingView(search)
      : view;
  const asSpendingView = (view: string) =>
    parseSpendingView(new URLSearchParams({ spendingView: view }));
  // What the page shows now, for "Unsaved changes" and for saving: the Spending view on screen.
  const current: ReportState = {
    period,
    scope: params.scope,
    tab: urlTab,
    filters: filtersOf(params),
    sections: sections.map((s) => ({ ...s, view: viewOf(s.key, s.view) })),
  };
  const spendingViewOf = (list: SectionState[]) =>
    asSpendingView(list.find((s) => s.key === "spending")?.view ?? "");
  const openReport = (saved: SavedDetail | null) => {
    opened.reset();
    if (!saved?.id)
      // Your layout supplies the Spending view, so the URL leaves it out.
      return showReport(
        null,
        {
          period: CURRENT_MONTH,
          scope: params.scope,
          accountIds: [],
          categoryKeys: [],
          merchantKeys: [],
        },
        "bars",
        null,
      );
    const state = savedStateOf(saved.setup);
    showReport(
      saved.id,
      paramsOf(state),
      spendingViewOf(state.sections),
      state.tab,
    );
  };
  const openName =
    reportOpen && opened.detail.data?.id === reportId
      ? opened.detail.data.name
      : undefined;

  const changeView = (key: SectionKey, view: string) => {
    setSections((now) => setView(now, key, view));
    if (key === "spending") setUrlSpendingView(asSpendingView(view));
  };

  return (
    <div className="flex flex-col gap-6 print:gap-4">
      <div data-testid="print-title" className="hidden print:block">
        <h1 className="text-xl font-semibold">
          {openName ? text.print.titleWith(openName) : text.print.title}
        </h1>
        <p className="text-[15px]">
          {describePeriod(shownPeriod, data?.today)}
        </p>
        {params.scope === "me" && (
          <p className="text-sm">{text.print.justMe}</p>
        )}
        <p className="text-sm">
          {filterWords(params, {
            accounts: (id) => accountNames.get(id) || id,
            categories: (key) => names.get(key) ?? key,
            merchants: (key) => merchantNames[key] ?? key,
          })}
        </p>
      </div>

      <SavedReportsHeader
        title={
          <>
            <PageTitle>{text.page.title}</PageTitle>
            {data?.from && data.to && (
              <PageSubtitle>
                {text.page.covers(formatDate(data.from), formatDate(data.to))}
              </PageSubtitle>
            )}
          </>
        }
        openId={reportOpen ? reportId : null}
        detail={opened.detail.data}
        current={current}
        scopeOverridden={alone === true && canEdit}
        today={data?.today}
        onOpen={openReport}
        onSaved={openReport}
      />

      {reportId !== null && opened.detail.isError && (
        <p role="alert" className="text-sm text-warn print:hidden">
          {text.saved.loadFailed} {messageFor(opened.detail.error)}
        </p>
      )}

      {/* The period sets what every section shows, so it comes first, right under the title. */}
      <div className="print:hidden">
        <PeriodPicker
          period={shownPeriod}
          from={data?.from}
          to={data?.to}
          today={data?.today}
          error={rangeError}
          onChange={setPeriod}
        />
      </div>

      {data?.rank && <RankLine line={data.rank} />}

      <div className="flex flex-col gap-3 print:hidden">
        {showScopeSwitch && (
          <SegmentedControl<ReportScope>
            legend={text.scope.legend}
            options={[
              { value: "household", label: text.scope.household },
              { value: "me", label: text.scope.me },
            ]}
            value={params.scope}
            onChange={setScope}
            className="self-start"
          />
        )}
        <FilterBar
          params={params}
          onChange={setParams}
          merchantNames={merchantNames}
          onMerchantPicked={(key, name) =>
            setPicked((now) => ({ ...now, [key]: name }))
          }
        />
      </div>

      <HiddenSections
        hidden={hiddenKeys}
        titleOf={titleOf}
        onShow={(key) => setSections((now) => setHidden(now, key, false))}
        editable={canEdit}
      />

      {saveFailed && (
        <p role="alert" className="text-sm text-ink/70 print:hidden">
          {text.layout.saveFailed}{" "}
          <button type="button" onClick={retry} className={textLink}>
            {text.layout.retry}
          </button>
        </p>
      )}

      {report.isPending || isPending ? (
        <p className="text-sm text-ink/70">{text.page.loading}</p>
      ) : report.isError ? (
        // A refused period is already explained beside the picker.
        rangeError && otherMessages.length === 0 ? null : (
          <div role="alert" className="text-sm text-warn">
            {otherMessages.length > 0 ? (
              otherMessages.map((m) => <p key={m}>{m}</p>)
            ) : (
              <p>
                {text.page.loadFailed} {messageFor(report.error)}
              </p>
            )}
          </div>
        )
      ) : sectionProps ? (
        <div
          className={`transition-opacity motion-reduce:transition-none ${report.isPlaceholderData ? "opacity-60" : ""}`}
          aria-busy={report.isFetching}
        >
          {shown.length === 0 ? (
            <p className="text-[15px] text-ink/70">{text.layout.allHidden}</p>
          ) : (
            <SortableSections
              editable={canEdit}
              keys={shown.map((s) => s.key)}
              titleOf={titleOf}
              onMove={(key, toIndex) =>
                setSections((now) =>
                  move(
                    now,
                    key,
                    now.findIndex((s) => s.key === shown[toIndex].key),
                  ),
                )
              }
              onHide={(key) => setSections((now) => setHidden(now, key, true))}
            >
              {(key, frame) => {
                const state = sections.find((s) => s.key === key);
                const sectionFrame: SectionFrame = {
                  ...frame,
                  view: viewOf(key, state?.view ?? ""),
                  onViewChange: (view) => changeView(key, view),
                };
                const peer = peerSection(key, sectionFrame);
                const Section =
                  key === "compare" || key === "debt" || key === "assets"
                    ? null
                    : components[key];
                // The id is what the scorecard and Home's card scroll to; focusable from code only.
                return (
                  <div
                    id={sectionId(key)}
                    tabIndex={-1}
                    className="scroll-mt-20 rounded-2xl focus-visible:outline-2 focus-visible:outline-offset-4 focus-visible:outline-accent"
                  >
                    {peer ??
                      (Section && (
                        <Section {...sectionProps} frame={sectionFrame} />
                      ))}
                  </div>
                );
              }}
            </SortableSections>
          )}
        </div>
      ) : null}

      {drill && (
        <div className="print:hidden">
          <DrillDown drill={drill} onClose={() => setDrill(null)} />
        </div>
      )}
    </div>
  );
}

/** The active filters in words for the printed title: "Accounts: Checking, Savings · Merchant: Starbucks". */
function filterWords(
  params: ReportParams,
  nameOf: Record<
    "accounts" | "categories" | "merchants",
    (key: string) => string
  >,
): string {
  const lists = [
    ["accounts", params.accountIds],
    ["categories", params.categoryKeys],
    ["merchants", params.merchantKeys],
  ] as const;
  return lists
    .filter(([, keys]) => keys.length > 0)
    .map(([field, keys]) => {
      const [one, many] = text.print[field];
      return text.print.filter(one, many, keys.map(nameOf[field]));
    })
    .join(text.print.separator);
}
