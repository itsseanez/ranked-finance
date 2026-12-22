import { ChevronDown, ChevronsLeft, Plus } from "lucide-react";
import { useId } from "react";
import { useMatch } from "react-router";
import { FormError } from "@/components/Field";
import { SegmentedControl } from "@/components/SegmentedControl";
import { Sparkline } from "@/components/Sparkline";
import { ghostButton } from "@/components/styles";
import { AccountRow, type Trend } from "@/features/accounts/AccountRow";
import {
  useClosedGroups,
  usePanelTab,
  type PanelTab,
} from "@/features/accounts/panel-state";
import { text, trendPhrase } from "@/features/accounts/text";
import {
  useAddAccount,
  useAddAsset,
  type AddAccountPreset,
} from "@/lib/add-account";
import { messageFor } from "@/lib/errors";
import { formatMoney } from "@/lib/money";
import {
  useNetWorth,
  useSparklines,
  type NetWorthGroup,
} from "@/lib/net-worth";
import { assetGroupKeys, liabilityGroupKeys } from "@/lib/net-worth-filter";

const tabOptions = (["all", "assets", "debts"] as const).map((value) => ({
  value,
  label: text.panel.tabs[value],
}));

function inTab(tab: PanelTab, key: string): boolean {
  if (tab === "assets") return assetGroupKeys.includes(key);
  if (tab === "debts") return liabilityGroupKeys.includes(key);
  return true;
}

/** Shown when it has accounts, or when the server's total is non-zero (hidden accounts count). */
function isVisible(group: NetWorthGroup): boolean {
  return (
    (group.accounts?.length ?? 0) > 0 ||
    (group.total !== undefined && Number(group.total) !== 0)
  );
}

/** Which side each tab's "+" button limits the type list to. */
const chooseTypeFor = {
  all: "all",
  assets: "asset",
  debts: "debt",
} as const satisfies Record<PanelTab, AddAccountPreset["chooseType"]>;

/** What each group's foot button opens. Property has no Plaid, so it goes straight to the asset form. */
function useGroupAdd(): (key: string) => (() => void) | undefined {
  const openAddAccount = useAddAccount();
  const openAddAsset = useAddAsset();
  return (key) => {
    switch (key) {
      case "cash":
        return () => openAddAccount("cash");
      case "investments":
        return () => openAddAccount("investment");
      case "credit_cards":
        return () => openAddAccount("debt", { liability: "card" });
      case "loans":
        return () => openAddAccount("debt", { liability: "loan" });
      case "property":
        return () => openAddAsset({ tab: "home" });
      default:
        return undefined;
    }
  };
}

type Trends = { accounts: Map<string, Trend>; groups: Map<string, Trend> };

/** The sparklines response as lookups by account id and group key; empty until it arrives. */
function useTrends(): Trends {
  const { data } = useSparklines();
  const toTrend = (s: {
    points?: string[];
    percent?: string | null;
  }): Trend => ({
    points: s.points ?? [],
    percent: s.percent ?? null,
  });
  return {
    accounts: new Map(
      (data?.accounts ?? []).map((a) => [a.accountId ?? "", toTrend(a)]),
    ),
    groups: new Map((data?.groups ?? []).map((g) => [g.key ?? "", toTrend(g)])),
  };
}

function PanelGroup({
  group,
  currency,
  closed,
  onToggle,
  currentId,
  trends,
  onAdd,
}: {
  group: NetWorthGroup;
  currency: string;
  closed: boolean;
  onToggle: () => void;
  currentId?: string;
  trends: Trends;
  /** The group's foot button; none for a group key the panel doesn't know. */
  onAdd?: () => void;
}) {
  const bodyId = useId();
  const key = group.key ?? "";
  const name = text.typeGroups[key] ?? key;
  const accounts = group.accounts ?? [];
  const groupTrend = trends.groups.get(key);
  const total = formatMoney(group.total ?? "0", currency);
  const label = groupTrend?.percent
    ? [name, total, trendPhrase(groupTrend.percent)].join(", ")
    : undefined;
  return (
    <div>
      <h3>
        <button
          type="button"
          aria-expanded={!closed}
          aria-controls={bodyId}
          aria-label={label}
          onClick={onToggle}
          className="flex w-full items-center gap-2 px-4 py-2 text-left hover:bg-ink/5 focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-accent"
        >
          <ChevronDown
            className={`size-4 shrink-0 text-ink/70 transition-transform motion-reduce:transition-none ${
              closed ? "-rotate-90" : ""
            }`}
            aria-hidden
          />
          <span className="min-w-0 flex-1 text-sm font-semibold">{name}</span>{" "}
          <span className="flex flex-col items-end">
            <span className="text-sm font-semibold tabular-nums">{total}</span>
            {groupTrend && (
              <Sparkline
                points={groupTrend.points}
                percent={groupTrend.percent}
                debt={liabilityGroupKeys.includes(key)}
              />
            )}
          </span>
        </button>
      </h3>
      <div id={bodyId} hidden={closed}>
        <ul>
          {accounts.map((account) => (
            <AccountRow
              key={account.id}
              account={account}
              currency={account.currency ?? currency}
              current={account.id === currentId}
              trend={trends.accounts.get(account.id ?? "")}
            />
          ))}
        </ul>
        {onAdd && text.panel.newInGroup[key] && (
          <button
            type="button"
            onClick={onAdd}
            className="flex w-full items-center gap-2 px-4 py-2 text-left text-sm text-ink/70 hover:bg-ink/5 hover:text-ink focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-accent"
          >
            <Plus className="size-4 shrink-0" aria-hidden />
            {text.panel.newInGroup[key]}
          </button>
        )}
      </div>
    </div>
  );
}

/**
 * The accounts beside the page: tabs (All, Assets, Debts), a "+" button and Expand all, one
 * collapsible group per account type with the server's subtotal, a row per account, and an add
 * button at the foot of each open group. Every number is the server's. `id` names the panel's own
 * element. `onAddStart` runs just before an add pop-up opens (the phone sheet closes itself, so two
 * dialogs never stack). `onHide` shows the hide arrow (desktop only; the sheet has its own close):
 * `hideControls` is the id of the column it hides, and `collapsed` turns the arrow while it slides.
 */
export function AccountsPanel({
  id,
  onAddStart,
  onHide,
  hideControls,
  collapsed = false,
}: {
  id: string;
  onAddStart?: () => void;
  onHide?: () => void;
  hideControls?: string;
  collapsed?: boolean;
}) {
  const openAddAccount = useAddAccount();
  const groupAdd = useGroupAdd();
  const [tab, setTab] = usePanelTab();
  const [closed, toggle, setAll] = useClosedGroups();
  const currentId = useMatch("/accounts/:id")?.params.id;
  const netWorth = useNetWorth();
  const trends = useTrends();
  const startAdd = (open: () => void) => {
    onAddStart?.();
    open();
  };

  // With no accounts at all, the "+" button offers every type, whatever tab was saved.
  const isEmpty =
    netWorth.isSuccess &&
    (netWorth.data.groups ?? []).every((g) => !isVisible(g));
  const addTab: PanelTab = isEmpty ? "all" : tab;
  const groups = netWorth.isSuccess
    ? (netWorth.data.groups ?? []).filter(
        (group) => inTab(tab, group.key ?? "") && isVisible(group),
      )
    : [];
  const keys = groups.map((group) => group.key ?? "");
  const anyClosed = keys.some((key) => closed.has(key));

  let body;
  if (netWorth.isPending)
    body = <p className="px-4 text-sm text-ink/70">{text.panel.loading}</p>;
  else if (netWorth.isError)
    body = (
      <div className="px-4">
        <FormError message={messageFor(netWorth.error)} />
      </div>
    );
  else {
    const currency = netWorth.data.currency ?? "USD";
    body = isEmpty ? (
      <p className="px-4 text-sm text-ink/70">{text.panel.empty}</p>
    ) : (
      groups.map((group) => {
        const add = groupAdd(group.key ?? "");
        return (
          <PanelGroup
            key={group.key}
            group={group}
            currency={currency}
            closed={closed.has(group.key ?? "")}
            onToggle={() => toggle(group.key ?? "")}
            currentId={currentId}
            trends={trends}
            onAdd={add && (() => startAdd(add))}
          />
        );
      })
    );
  }

  return (
    <div id={id} className="flex flex-col gap-3 py-4">
      <div className="flex flex-col gap-3 px-4">
        <div className="flex items-center gap-2">
          <div className="min-w-0 flex-1">
            <SegmentedControl
              legend={text.panel.tabsLegend}
              options={tabOptions}
              value={tab}
              onChange={setTab}
            />
          </div>
          {onHide && (
            <button
              type="button"
              aria-label={text.panel.hide}
              title={text.panel.hide}
              aria-expanded={!collapsed}
              aria-controls={hideControls}
              onClick={onHide}
              className="-mr-2 grid size-10 shrink-0 place-items-center rounded-full text-ink/70 hover:bg-ink/5 hover:text-ink focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
            >
              <ChevronsLeft
                aria-hidden
                className={`size-5 transition-transform duration-200 motion-reduce:transition-none ${
                  collapsed ? "rotate-180" : ""
                }`}
              />
            </button>
          )}
        </div>
        <div className="-mx-2 flex items-center justify-between gap-2">
          <button
            type="button"
            onClick={() =>
              startAdd(() =>
                openAddAccount(undefined, {
                  chooseType: chooseTypeFor[addTab],
                }),
              )
            }
            className={ghostButton}
          >
            <Plus className="size-4" aria-hidden />
            {text.panel.newAccount[addTab]}
          </button>
          {keys.length > 0 && (
            <button
              type="button"
              onClick={() => setAll(keys, !anyClosed)}
              className={ghostButton}
            >
              {anyClosed ? text.panel.expandAll : text.panel.collapseAll}
            </button>
          )}
        </div>
      </div>
      {body}
    </div>
  );
}
