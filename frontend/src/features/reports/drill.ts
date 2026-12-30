import type { PeerContext } from "@/features/reports/PeerPart";
import type { SectionFrame } from "@/features/reports/SectionCard";
import type { DrillTarget, Report } from "@/features/reports/api";
import type { TabKey } from "@/features/reports/tabs";
import type { ReportParams } from "@/features/reports/url-state";

/**
 * What a click on a report number opens: the transactions behind it. `params` is the page's range
 * and filter, narrowed to what was clicked; `total` is the number that was clicked, as shown.
 */
export type Drill = {
  title: string;
  total: string;
  params: ReportParams;
  target: DrillTarget;
};

export type OnDrill = (drill: Drill) => void;

/** The base transaction list a report tab shows under its charts, or null when it has none. */
export function tabFlow(tab: TabKey): "cash_flow" | "spending" | null {
  if (tab === "cash_flow") return "cash_flow";
  if (tab === "spending") return "spending";
  return null;
}

type Shown = { title: string; total: string };

/** One spending category (a row under an expanded group). */
export function categoryDrill(
  params: ReportParams,
  categoryKey: string,
  shown: Shown,
): Drill {
  return {
    ...shown,
    params: { ...params, categoryKeys: [categoryKey] },
    target: { flow: "spending" },
  };
}

/** A spending group: its table row or its Sankey node. */
export function groupDrill(
  params: ReportParams,
  groupKey: string,
  shown: Shown,
): Drill {
  return { ...shown, params, target: { groupKey, flow: "spending" } };
}

/** One merchant in Top merchants. */
export function merchantDrill(
  params: ReportParams,
  merchantKey: string,
  shown: Shown,
): Drill {
  return {
    ...shown,
    params: { ...params, merchantKeys: [merchantKey] },
    target: { flow: "spending" },
  };
}

/** One income category, a source in the Sankey. */
export function incomeDrill(
  params: ReportParams,
  categoryKey: string,
  shown: Shown,
): Drill {
  return {
    ...shown,
    params: { ...params, categoryKeys: [categoryKey] },
    target: { flow: "income" },
  };
}

/**
 * One day's, week's, month's, or year's income or spending (a cell in the Income and spending
 * table). A running week ends after today, where the report ends (`reportTo`), and the server
 * refuses later dates, so the drill-down stops there too.
 */
export function bucketFlowDrill(
  params: ReportParams,
  { start, end }: { start: string; end: string },
  reportTo: string,
  flow: "income" | "spending",
  shown: Shown,
): Drill {
  // ISO dates sort as text.
  const to = end < reportTo ? end : reportTo;
  return {
    ...shown,
    params: { ...params, period: { kind: "custom", from: start, to } },
    target: { flow },
  };
}

/** Invested: transfers into investment accounts. */
export function investedDrill(params: ReportParams, shown: Shown): Drill {
  return { ...shown, params, target: { flow: "invested" } };
}

/**
 * Cash-flow keys that are arithmetic, not transactions (what was kept, what came from savings, net
 * refunds, income that reversed): their nodes and rows open nothing.
 */
export const COMPUTED_FLOWS = new Set([
  "kept_in_cash",
  "from_savings",
  "net_refunds",
  "income_reversed",
]);

/** The drill-down for a cash-flow key on one side, or null when nothing is behind it. */
export function flowDrill(
  params: ReportParams,
  side: "source" | "use",
  key: string,
  shown: Shown,
): Drill | null {
  if (COMPUTED_FLOWS.has(key)) return null;
  if (key === "invested") return investedDrill(params, shown);
  return side === "source"
    ? incomeDrill(params, key, shown)
    : groupDrill(params, key, shown);
}

/** What every section is drawn from. */
export type SectionProps = {
  report: Report;
  params: ReportParams;
  /** A category, group, or flow key's name. */
  nameOf: (key: string | undefined) => string;
  onDrill: OnDrill;
  /** The page's control of the card: its view, drag handle, and menu. */
  frame?: SectionFrame;
  /** Whether the household's peer comparison may show; the section shows none without it. */
  peerContext?: PeerContext;
};
