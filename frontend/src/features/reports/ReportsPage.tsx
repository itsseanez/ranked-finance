import { X } from "lucide-react";
import {
  useCallback,
  useEffect,
  useId,
  useMemo,
  useRef,
  useState,
} from "react";
import {
  AllCardsHidden,
  CardLayoutSaveFailed,
  CustomizeButton,
  CustomizePanel,
} from "@/components/CustomizePanel";
import { PageSubtitle } from "@/components/PageSubtitle";
import { PageTitle } from "@/components/PageTitle";
import { SegmentedControl } from "@/components/SegmentedControl";
import { smallButton, textLink } from "@/components/styles";
import { AssetsSection } from "@/features/reports/AssetsSection";
import {
  cardElementId,
  cardPageOf,
  cardTabOf,
  hiddenTarget,
  reportCards,
  type CardTab,
} from "@/features/reports/cards";
import { CardSlot } from "@/features/reports/CardSlot";
import { CashFlowSection } from "@/features/reports/CashFlowSection";
import { CompareSection } from "@/features/reports/CompareSection";
import { DebtSection } from "@/features/reports/DebtSection";
import { FilterChips, FilterPickers } from "@/features/reports/FilterBar";
import { FiltersButton } from "@/features/reports/FiltersButton";
import { IncomeSpendingSection } from "@/features/reports/IncomeSpendingSection";
import { IncomeSection } from "@/features/reports/IncomeSection";
import { NetWorthSection } from "@/features/reports/NetWorthSection";
import { goToSection, sectionId } from "@/features/reports/peer-figures";
import { PeriodPicker } from "@/features/reports/PeriodPicker";
import { ReportTabPanel, ReportTablist } from "@/features/reports/ReportTabs";
import { ReportTransactions } from "@/features/reports/ReportTransactions";
import { SavedReportsHeader } from "@/features/reports/SavedReportsHeader";
import type { SectionFrame } from "@/features/reports/SectionCard";
import {
  filtersOf,
  fromSetup as savedStateOf,
  paramsOf,
  type ReportState,
} from "@/features/reports/saved";
import { SpendingSection } from "@/features/reports/SpendingSection";
import { TransactionSummary } from "@/features/reports/TransactionSummary";
import {
  accountsInScope,
  useAccountOptions,
  useReport,
  type SavedDetail,
} from "@/features/reports/api";
import { tabFlow, type Drill } from "@/features/reports/drill";
import {
  CURRENT_MONTH,
  describePeriod,
  resolveLegacy,
  type Period,
  type ShownPeriod,
} from "@/features/reports/period";
import {
  cardViewOf,
  setCardView,
  setView,
  isSectionKey,
  type SectionKey,
  type SectionState,
} from "@/features/reports/layout";
import {
  DEFAULT_TAB,
  rememberedTab,
  sectionsOf,
  tabForHash,
  tabIdsOf,
  tabOf,
  type TabKey,
} from "@/features/reports/tabs";
import { text } from "@/features/reports/text";
import { useLayoutSections } from "@/features/reports/useLayoutSections";
import { useOpenReport } from "@/features/reports/useOpenReport";
import {
  hasIncomeBy,
  hasIncomeView,
  hasMerchantsView,
  hasSpendingView,
  parseIncomeBy,
  parseIncomeView,
  parseMerchantsView,
  parseSpendingView,
  rememberScope,
  scopeFor,
  toApiSearch,
  useIncomeBy,
  useIncomeView,
  useReportId,
  useReportTab,
  withTab,
  useReportParams,
  useMerchantsView,
  useSpendingView,
  type ReportParams,
  type ReportScope,
} from "@/features/reports/url-state";
import { useLocation, useNavigate, useSearchParams } from "react-router";
import { useCanEdit } from "@/lib/can-edit";
import {
  defaultCards,
  showCard,
  shownKeys,
  usePageCardLayout,
  type CardState,
} from "@/lib/card-layouts";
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
  // With a saved report open, its sections are the page's and your layout is left alone. A guest's
  // rearranging changes the page only: the server keeps no layout for them.
  const layout = useLayoutSections(reportId === null && canEdit);
  const opened = useOpenReport(reportId);
  const reportOpen = reportId !== null && !opened.detail.isError;
  const { sections, setSections } = reportOpen ? opened : layout;
  // Only browsing with no saved report open is remembered, so a report doesn't change your default.
  const [urlTab, setTab] = useReportTab(!reportOpen);
  const { saveFailed, retry } = layout;
  const [search] = useSearchParams();
  const { hash, search: locationSearch } = useLocation();
  const navigate = useNavigate();
  // The open tab: an old-style section link's, else the URL's, else the open saved report's (one
  // saved before tabs opens on the default, never on the remembered tab), else this browser's last.
  const savedDetail =
    reportOpen && opened.detail.data?.id === reportId
      ? opened.detail.data
      : undefined;
  const hashTab = tabForHash(hash)?.tab ?? null;
  const tab: TabKey =
    hashTab ??
    urlTab ??
    (reportOpen
      ? (savedDetail && savedStateOf(savedDetail.setup).tab) || DEFAULT_TAB
      : (rememberedTab() ?? DEFAULT_TAB));
  const tabIds = tabIdsOf(useId());
  // Each tab's cards: the open saved report's, else your own layout for this device. Null on Income,
  // which has one card. A change goes to whichever of the two the page shows.
  const cardTab = cardTabOf(tab);
  const cardLayout = usePageCardLayout(
    cardPageOf(cardTab ?? "cash_flow"),
    cardTab !== null && !reportOpen && canEdit,
  );
  const yourCards = reportCards((t) => cardLayout.cardsFor(cardPageOf(t)));
  const cards = reportOpen ? opened.cardsOver(yourCards) : yourCards;
  const tabCards = cardTab && cards[cardTab];
  const putCards = (next: CardState[]) => {
    if (reportOpen && cardTab) opened.setCards(cardTab, next);
    else cardLayout.setCards(next);
  };
  const isPending =
    layout.isPending ||
    cardLayout.isPending ||
    (reportOpen && opened.detail.isPending);
  const [customizing, setCustomizing] = useState(false);
  const customizeButton = useRef<HTMLButtonElement>(null);
  // An old section link names its tab only in the hash, which the page's next URL write drops: put
  // the tab in the URL too (keeping the hash, so the scroll still happens) so it outlives that write.
  useEffect(() => {
    if (!hashTab || urlTab === hashTab) return;
    navigate(
      {
        search: withTab(
          new URLSearchParams(locationSearch),
          hashTab,
        ).toString(),
        hash,
      },
      { replace: true, preventScrollReset: true },
    );
  }, [hashTab, urlTab, locationSearch, hash, navigate]);
  const [, setUrlSpendingView] = useSpendingView();
  const [, setUrlMerchantsView] = useMerchantsView();
  const [, setUrlIncomeView] = useIncomeView();
  const [, setUrlIncomeBy] = useIncomeBy();
  const paramsKey = toApiSearch(params).toString();
  // Narrowing belongs to the tab and params it was clicked from; changing either ignores it
  // without an effect, and it stays out of the URL and saved reports.
  const [narrowing, setNarrowing] = useState<{
    drill: Drill;
    paramsKey: string;
    tab: TabKey;
  } | null>(null);
  const activeDrill =
    narrowing && narrowing.paramsKey === paramsKey && narrowing.tab === tab
      ? narrowing.drill
      : null;
  const transactionsHeadingId = useId();
  const baseFlow = tabFlow(tab);
  const onDrill = useCallback(
    (drill: Drill) => {
      setNarrowing({ drill, paramsKey, tab });
      goToSection(transactionsHeadingId);
    },
    [paramsKey, tab, transactionsHeadingId],
  );
  const clearNarrowing = useCallback(() => {
    setNarrowing(null);
    document.getElementById(transactionsHeadingId)?.focus({
      preventScroll: true,
    });
  }, [transactionsHeadingId]);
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

  const changeParams = useCallback(
    (next: ReportParams) => {
      setNarrowing(null);
      setParams(next);
    },
    [setParams],
  );
  // The hidden card a link on this page was after. The line about it lasts until the card shows or
  // the tab is left.
  const [hiddenLink, setHiddenLink] = useState<{
    tab: CardTab;
    card: string;
  } | null>(null);
  // The address's section link, once done with: hiding its card later doesn't bring the line up.
  const [settledHash, setSettledHash] = useState<string | null>(null);
  const changeTab = useCallback(
    (next: TabKey) => {
      setNarrowing(null);
      setHiddenLink(null);
      setSettledHash(null);
      if (!cardTabOf(next)) setCustomizing(false);
      setTab(next);
    },
    [setTab],
  );

  // Stable, so the picker's effect (a period after today → the current month) runs only on change.
  const setPeriod = useCallback(
    (next: Period) => changeParams({ ...params, period: next }),
    [params, changeParams],
  );

  // A link to a section (Home's How you compare card) lands on it once the page has loaded.
  const targetId = hash.startsWith(`#${sectionId("")}`) ? hash.slice(1) : null;
  const targetShown =
    targetId != null && sectionsOf(tab).some((k) => sectionId(k) === targetId);
  const loaded = !!data && !isPending;
  const targetSection = targetId?.slice(sectionId("").length);
  const hashCard =
    targetShown && targetId !== settledHash && tabCards
      ? hiddenTarget(targetSection as SectionKey, tabCards)
      : null;
  const linkedCard = hiddenLink?.tab === cardTab ? hiddenLink?.card : hashCard;
  const isHidden = (list: CardState[] | null, card: string) =>
    list?.some((c) => c.key === card && c.hidden) ?? false;
  const linked =
    cardTab && linkedCard && isHidden(tabCards, linkedCard)
      ? { tab: cardTab, card: linkedCard }
      : null;
  const changeCards = (next: CardState[]) => {
    if (!linked || !isHidden(next, linked.card)) {
      setHiddenLink(null);
      setSettledHash(targetId);
    }
    putCards(next);
  };
  const resetCards = () => {
    setHiddenLink(null);
    setSettledHash(targetId);
    // With a report open, Reset is an edit to it like any other: your own layout stays as it is.
    if (reportOpen && cardTab) putCards(defaultCards(cardPageOf(cardTab)));
    else cardLayout.reset();
  };
  /** The card Show just turned on, to scroll to once it's on the page. */
  const showing = useRef<{ tab: CardTab; card: string } | null>(null);
  const showLinked = () => {
    if (!linked || !tabCards) return;
    showing.current = linked;
    changeCards(showCard(tabCards, linked.card));
  };
  useEffect(() => {
    const { current } = showing;
    if (!current) return;
    showing.current = null;
    const id = cardElementId(current.tab, current.card);
    // A card with nothing to draw (no peers data) has no place to land: its section's heading does.
    const drawn = document.getElementById(id)?.hasChildNodes();
    goToSection(drawn ? id : sectionId(sectionsOf(current.tab)[0]));
  });
  // Once per link: later data (a new period or filter) must not pull the person back.
  const scrolledTo = useRef<string | null>(null);
  useEffect(() => {
    if (!targetId) scrolledTo.current = null;
    else if (targetShown && loaded && scrolledTo.current !== targetId) {
      scrolledTo.current = targetId;
      // The line about a hidden card takes the focus itself.
      if (!hashCard) goToSection(targetId);
    }
  }, [targetId, targetShown, loaded, hashCard]);

  // A scorecard tile scrolls within its tab, or switches tabs and scrolls once that panel renders.
  const goingTo = useRef<SectionKey | null>(null);
  useEffect(() => {
    const key = goingTo.current;
    if (key && sectionsOf(tab).includes(key)) {
      goingTo.current = null;
      goToSection(sectionId(key));
    }
  }, [tab]);
  const goTo = (key: SectionKey) => {
    const to = tabOf(key);
    const toCards = cardTabOf(to);
    const card = toCards && hiddenTarget(key, cards[toCards]);
    if (to !== tab) {
      if (!card) goingTo.current = key;
      changeTab(to);
    } else if (!card) goToSection(sectionId(key));
    // After changeTab, which clears the last link's.
    if (card) setHiddenLink({ tab: toCards, card });
  };

  const names = new Map<string, string>();
  for (const g of categories.data ?? []) {
    if (g.key) names.set(g.key, g.name ?? g.key);
    for (const c of g.categories ?? [])
      if (c.key) names.set(c.key, c.name ?? c.key);
  }
  const nameOf = (key: string | undefined) =>
    key ? (text.flowNames[key] ?? names.get(key) ?? key) : "";

  // Merchants picked from a search keep their names after the search changes (chips and print);
  // the Income tab's payers name theirs too.
  const [picked, setPicked] = useState<Record<string, string>>({});
  const merchantNames = {
    ...Object.fromEntries(
      (data?.income?.byPayer ?? []).flatMap((p) =>
        p.merchantKey ? [[p.merchantKey, p.merchant || p.merchantKey]] : [],
      ),
    ),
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
    changeParams({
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
    onDrill,
    peerContext,
  };

  // The peer sections read GET /api/v1/peers, not the report: they take the home currency.
  const currency = data?.currency ?? "USD";
  const peerSection = (key: SectionKey, frame: SectionFrame) =>
    key === "compare" ? (
      <CompareSection
        frame={frame}
        onGoTo={goTo}
        currency={currency}
        rankLine={data?.rank}
        cards={cards.compare}
      />
    ) : key === "debt" ? (
      <DebtSection frame={frame} currency={currency} />
    ) : key === "assets" ? (
      <AssetsSection frame={frame} currency={currency} />
    ) : null;
  const components = {
    cash_flow: CashFlowSection,
    income: IncomeSection,
    income_spending: IncomeSpendingSection,
    net_worth: NetWorthSection,
  };
  // A valid Spending or Income view in the URL (a bookmark, or what was last picked) beats the
  // layout's.
  const viewOf = (key: SectionKey, view: string) =>
    key === "spending" && hasSpendingView(search)
      ? parseSpendingView(search)
      : key === "income" && hasIncomeView(search)
        ? parseIncomeView(search)
        : view;
  const asSpendingView = (view: string) =>
    parseSpendingView(new URLSearchParams({ spendingView: view }));
  const asIncomeView = (view: string) =>
    parseIncomeView(new URLSearchParams({ incomeView: view }));
  const asIncomeBy = (by: string) =>
    parseIncomeBy(new URLSearchParams({ incomeBy: by }));
  // Income's split the same way: the URL's, else the saved report's or your layout's.
  const incomeByOf = (state: SectionState | undefined) =>
    hasIncomeBy(search)
      ? parseIncomeBy(search)
      : asIncomeBy(cardViewOf(state, "by"));
  // The merchants view the same way: the URL's, else the saved report's or your layout's.
  const asMerchantsView = (view: string) =>
    parseMerchantsView(new URLSearchParams({ merchantsView: view }));
  const merchantsViewOf = (state: SectionState | undefined) =>
    hasMerchantsView(search)
      ? parseMerchantsView(search)
      : asMerchantsView(cardViewOf(state, "merchants"));
  // What the page shows now, for "Unsaved changes" and for saving: the views on screen.
  const current: ReportState = {
    period,
    scope: params.scope,
    tab,
    filters: filtersOf(params),
    sections: sections.map((s) =>
      s.key === "spending"
        ? {
            ...s,
            view: viewOf(s.key, s.view),
            cardViews: { ...s.cardViews, merchants: merchantsViewOf(s) },
          }
        : s.key === "income"
          ? {
              ...s,
              view: viewOf(s.key, s.view),
              cardViews: { ...s.cardViews, by: incomeByOf(s) },
            }
          : { ...s, view: viewOf(s.key, s.view) },
    ),
    cards,
  };
  const spendingViewOf = (list: SectionState[]) =>
    asSpendingView(list.find((s) => s.key === "spending")?.view ?? "");
  const openReport = (saved: SavedDetail | null) => {
    setNarrowing(null);
    setHiddenLink(null);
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
    const income = state.sections.find((s) => s.key === "income");
    showReport(
      saved.id,
      paramsOf(state),
      spendingViewOf(state.sections),
      state.tab,
      asMerchantsView(
        cardViewOf(
          state.sections.find((s) => s.key === "spending"),
          "merchants",
        ),
      ),
      asIncomeView(income?.view ?? ""),
      asIncomeBy(cardViewOf(income, "by")),
    );
  };
  const openName = savedDetail?.name;

  // On Cash flow and Net worth each card is a section; Spending and Compare are one section that
  // draws its own cards.
  const allHidden = tabCards !== null && tabCards.every((c) => c.hidden);
  const sectionKeys: SectionKey[] = allHidden
    ? []
    : tabCards && (tab === "cash_flow" || tab === "net_worth")
      ? shownKeys(tabCards).filter(isSectionKey)
      : sectionsOf(tab);

  const changeView = (key: SectionKey, view: string) => {
    setSections((now) => setView(now, key, view));
    if (key === "spending") setUrlSpendingView(asSpendingView(view));
    if (key === "income") setUrlIncomeView(asIncomeView(view));
  };
  const changeCardView = (key: SectionKey, card: string, view: string) => {
    setSections((now) => setCardView(now, key, card, view));
    if (key === "spending" && card === "merchants")
      setUrlMerchantsView(asMerchantsView(view));
    if (key === "income" && card === "by") setUrlIncomeBy(asIncomeBy(view));
  };

  return (
    <div className="flex flex-col gap-6 print:gap-4">
      <div data-testid="print-title" className="hidden print:block">
        <h1 className="text-xl font-semibold">
          {text.print.withTab(
            openName ? text.print.titleWith(openName) : text.print.title,
            text.tabs.names[tab],
          )}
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
        controls={
          <FiltersButton count={filterCount(params)}>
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
            <FilterPickers
              params={params}
              onChange={changeParams}
              onMerchantPicked={(key, name) =>
                setPicked((now) => ({ ...now, [key]: name }))
              }
            />
          </FiltersButton>
        }
        openId={reportOpen ? reportId : null}
        detail={opened.detail.data}
        current={current}
        yourCards={yourCards}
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

      {/* The period sets what every tab shows, so it sits above the tabs. */}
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

      <FilterChips
        params={params}
        onChange={changeParams}
        merchantNames={merchantNames}
      />

      <div className="flex items-center gap-3 print:hidden">
        <ReportTablist tab={tab} onChange={changeTab} ids={tabIds} />
        {canEdit && cardTab && (
          <CustomizeButton
            ref={customizeButton}
            onClick={() => setCustomizing(true)}
          />
        )}
      </div>
      {customizing && canEdit && cardTab && tabCards && !isPending && (
        <CustomizePanel
          pageName={text.tabs.names[cardTab]}
          cards={tabCards}
          names={text.cards.names[cardTab]}
          onChange={changeCards}
          onReset={resetCards}
          onClose={() => setCustomizing(false)}
          returnFocus={customizeButton}
          saveFailed={!reportOpen && cardLayout.saveFailed}
          onRetry={!reportOpen ? cardLayout.retry : undefined}
        />
      )}

      {saveFailed && (
        <p role="alert" className="text-sm text-ink/70 print:hidden">
          {text.layout.saveFailed}{" "}
          <button type="button" onClick={retry} className={textLink}>
            {text.layout.retry}
          </button>
        </p>
      )}
      {!customizing && !reportOpen && cardLayout.saveFailed && (
        <CardLayoutSaveFailed onRetry={cardLayout.retry} />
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
          <ReportTabPanel tab={tab} ids={tabIds}>
            {linked && cardTab && (
              <HiddenCardLine
                name={cardName(cardTab, linked.card)}
                onShow={canEdit ? showLinked : undefined}
              />
            )}
            {allHidden && (
              <AllCardsHidden
                message={text.cards.allHidden}
                onCustomize={canEdit ? () => setCustomizing(true) : undefined}
              />
            )}
            {sectionKeys.map((key) => {
              const state = sections.find((s) => s.key === key);
              const sectionFrame: SectionFrame = {
                view: viewOf(key, state?.view ?? ""),
                onViewChange: (view) => changeView(key, view),
                ...(key === "spending" && {
                  cardViews: { merchants: merchantsViewOf(state) },
                  onCardViewChange: (card: string, view: string) =>
                    changeCardView(key, card, view),
                }),
                ...(key === "income" && {
                  cardViews: { by: incomeByOf(state) },
                  onCardViewChange: (card: string, view: string) =>
                    changeCardView(key, card, view),
                }),
              };
              const peer = peerSection(key, sectionFrame);
              const Section =
                key === "compare" ||
                key === "debt" ||
                key === "assets" ||
                key === "spending"
                  ? null
                  : components[key];
              // The id is what the scorecard and Home's card scroll to.
              return (
                <CardSlot key={key} id={sectionId(key)}>
                  {peer ??
                    (key === "spending" ? (
                      <SpendingSection
                        {...sectionProps}
                        frame={sectionFrame}
                        cards={cards.spending}
                      />
                    ) : (
                      Section && (
                        <Section {...sectionProps} frame={sectionFrame} />
                      )
                    ))}
                </CardSlot>
              );
            })}
            {baseFlow && (
              <div className="@container">
                <div className="grid grid-cols-1 items-start gap-x-6 gap-y-3 @3xl:grid-cols-[minmax(0,1fr)_20rem] print:block">
                  {/* First in the DOM so phones and screen readers meet Summary first; right side aligned with the transactions list when wide. Below 900px the sticky phone bar is 56px tall, so keep a larger top offset there. */}
                  <div className="top-20 mb-3 min-[900px]:top-6 @3xl:sticky @3xl:col-start-2 @3xl:row-start-2 @3xl:mb-0 print:static print:mb-0">
                    <TransactionSummary
                      params={activeDrill?.params ?? params}
                      target={activeDrill?.target ?? { flow: baseFlow }}
                      currency={currency}
                      subtitle={activeDrill?.title}
                      enabled={!report.isPlaceholderData}
                    />
                  </div>
                  <div className="flex flex-wrap items-center gap-3 @3xl:col-span-full @3xl:row-start-1 print:hidden">
                    <h2
                      id={transactionsHeadingId}
                      tabIndex={-1}
                      className="scroll-mt-20 rounded-lg text-lg font-semibold focus-visible:outline-2 focus-visible:outline-offset-4 focus-visible:outline-accent"
                    >
                      {text.transactions.heading}
                    </h2>
                    {activeDrill && (
                      <button
                        type="button"
                        onClick={clearNarrowing}
                        aria-label={text.transactions.removeNarrowing(
                          activeDrill.title,
                        )}
                        className="inline-flex h-8 max-w-64 items-center gap-1.5 rounded-full border border-accent/40 bg-accent-tint pr-2 pl-3 text-[13px] font-medium text-accent hover:border-accent focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
                      >
                        <span className="truncate">{activeDrill.title}</span>
                        <X className="size-3.5 shrink-0" aria-hidden />
                      </button>
                    )}
                  </div>
                  <section
                    aria-labelledby={transactionsHeadingId}
                    className="min-w-0 @3xl:col-start-1 @3xl:row-start-2 print:hidden"
                  >
                    <ReportTransactions
                      params={activeDrill?.params ?? params}
                      target={activeDrill?.target ?? { flow: baseFlow }}
                      currency={currency}
                      enabled={!report.isPlaceholderData}
                    />
                  </section>
                </div>
              </div>
            )}
          </ReportTabPanel>
        </div>
      ) : null}
    </div>
  );
}

const cardName = (tab: CardTab, card: string): string =>
  (text.cards.names[tab] as Record<string, string>)[card] ?? card;

/**
 * Where a link lands when its card is hidden: a line that says so, with Show to bring it back
 * (nothing for a guest, who can't change the page). It takes focus, as the card would have.
 */
function HiddenCardLine({
  name,
  onShow,
}: {
  name: string;
  onShow?: () => void;
}) {
  const id = useId();
  useEffect(() => goToSection(id), [id, name]);
  return (
    <div
      id={id}
      tabIndex={-1}
      className="flex scroll-mt-20 flex-wrap items-center gap-x-3 gap-y-2 rounded-lg text-sm text-ink/70 focus-visible:outline-2 focus-visible:outline-offset-4 focus-visible:outline-accent print:hidden"
    >
      <p>{text.cards.isHidden(name)}</p>
      {onShow && (
        <button type="button" onClick={onShow} className={smallButton}>
          {text.cards.show}
        </button>
      )}
    </div>
  );
}

const filterCount = (params: ReportParams) =>
  params.accountIds.length +
  params.categoryKeys.length +
  params.merchantKeys.length;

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
