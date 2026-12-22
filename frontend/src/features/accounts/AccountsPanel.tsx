import { ChevronDown, Plus } from "lucide-react";
import { useId } from "react";
import { useMatch } from "react-router";
import { FormError } from "@/components/Field";
import { Menu } from "@/components/Menu";
import { SegmentedControl } from "@/components/SegmentedControl";
import { Sparkline } from "@/components/Sparkline";
import { accentButton } from "@/components/styles";
import { AccountRow, type Trend } from "@/features/accounts/AccountRow";
import {
  useClosedGroups,
  usePanelTab,
  type PanelTab,
} from "@/features/accounts/panel-state";
import { text } from "@/features/accounts/text";
import { useAddAccount, useAddAsset } from "@/lib/add-account";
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
}: {
  group: NetWorthGroup;
  currency: string;
  closed: boolean;
  onToggle: () => void;
  currentId?: string;
  trends: Trends;
}) {
  const bodyId = useId();
  const key = group.key ?? "";
  const name = text.typeGroups[key] ?? key;
  const accounts = group.accounts ?? [];
  const groupTrend = trends.groups.get(key);
  return (
    <div>
      <h3>
        <button
          type="button"
          aria-expanded={!closed}
          aria-controls={bodyId}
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
            <span className="text-sm font-semibold tabular-nums">
              {formatMoney(group.total ?? "0", currency)}
            </span>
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
      <ul id={bodyId} hidden={closed}>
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
    </div>
  );
}

/**
 * The accounts beside the page: tabs (All, Assets, Debts), one collapsible group per account type
 * with the server's subtotal, a row per account, and the add buttons. Every number is the server's.
 * `id` is what the shell's hide button points `aria-controls` at. `onAddStart` runs just before an
 * add pop-up opens (the phone sheet closes itself, so two dialogs never stack).
 */
export function AccountsPanel({
  id,
  onAddStart,
}: {
  id: string;
  onAddStart?: () => void;
}) {
  const openAddAccount = useAddAccount();
  const openAddAsset = useAddAsset();
  const [tab, setTab] = usePanelTab();
  const [closed, toggle] = useClosedGroups();
  const currentId = useMatch("/accounts/:id")?.params.id;
  const netWorth = useNetWorth();
  const trends = useTrends();

  // With no accounts at all, both add buttons show, whatever tab was saved.
  const isEmpty =
    netWorth.isSuccess &&
    (netWorth.data.groups ?? []).every((g) => !isVisible(g));
  const showAssets = tab !== "debts" || isEmpty;
  const showDebts = tab !== "assets" || isEmpty;
  const adds = (
    <div className="flex flex-wrap gap-2">
      {showAssets && (
        <Menu
          label={text.panel.addAssetMenu}
          items={[
            { id: "cash", label: text.panel.addCash },
            { id: "investment", label: text.panel.addInvestment },
            { id: "other", label: text.panel.addOther },
          ]}
          onSelect={(kind) => {
            onAddStart?.();
            if (kind === "other") openAddAsset();
            else openAddAccount(kind);
          }}
          buttonClassName={accentButton}
        >
          <Plus className="size-4" aria-hidden />
          {text.panel.addAsset}
        </Menu>
      )}
      {showDebts && (
        <button
          type="button"
          onClick={() => {
            onAddStart?.();
            openAddAccount("debt");
          }}
          className={accentButton}
        >
          <Plus className="size-4" aria-hidden />
          {text.panel.addDebt}
        </button>
      )}
    </div>
  );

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
    const all = netWorth.data.groups ?? [];
    const groups = all.filter(
      (group) => inTab(tab, group.key ?? "") && isVisible(group),
    );
    body = isEmpty ? (
      <p className="px-4 text-sm text-ink/70">{text.panel.empty}</p>
    ) : (
      groups.map((group) => (
        <PanelGroup
          key={group.key}
          group={group}
          currency={currency}
          closed={closed.has(group.key ?? "")}
          onToggle={() => toggle(group.key ?? "")}
          currentId={currentId}
          trends={trends}
        />
      ))
    );
  }

  return (
    <div id={id} className="flex flex-col gap-3 py-4">
      <div className="flex flex-col gap-3 px-4">
        <SegmentedControl
          legend={text.panel.tabsLegend}
          options={tabOptions}
          value={tab}
          onChange={setTab}
        />
        {adds}
      </div>
      {body}
    </div>
  );
}
