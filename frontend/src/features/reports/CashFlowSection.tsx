import type { KeyboardEvent } from "react";
import {
  ResponsiveContainer,
  Sankey,
  type SankeyLinkProps as LinkProps,
  type SankeyNodeProps as NodeProps,
} from "recharts";
import { categoryLook } from "@/components/category-icons";
import { ACCENT, INK } from "@/features/reports/chart-style";
import { DataTable, drillButton } from "@/features/reports/DataTable";
import { SectionCard } from "@/features/reports/SectionCard";
import {
  flowDrill,
  type Drill,
  type SectionProps,
} from "@/features/reports/drill";
import { text } from "@/features/reports/text";
import { hasFilters } from "@/features/reports/url-state";
import { formatMoney } from "@/lib/money";

type Side = "source" | "hub" | "use";

type FlowNode = {
  name: string;
  /** The amount as shown, from the server's string. */
  amount: string;
  side: Side;
  color: string;
  drill: Drill | null;
};

/**
 * Room on each side of the diagram for the node labels: the name with its amount underneath, so
 * the diagram fits a narrower card (the page's main column) without cutting a label.
 */
const LABEL_ROOM = 172;
const NODE_WIDTH = 12;
/** Two lines of label need this much between nodes. */
const NODE_PADDING = 30;
const ROW_HEIGHT = 42;
/** Half a two-line label's height, from its middle. */
const LABEL_HALF = 16;
const LABEL_SIZE = 13;

/** Flows that aren't a category: what was kept, invested, or came from elsewhere. */
function flowColor(key: string): string {
  switch (key) {
    case "invested":
      return categoryLook("transfer.investment").background;
    case "kept_in_cash":
    case "from_savings":
      return ACCENT;
    case "net_refunds":
    case "income_reversed":
      return categoryLook(null).background;
    default:
      // An income category (its group's color) or a spending group.
      return categoryLook(key).background;
  }
}

const onActivate = (drill: Drill | null, onDrill: (d: Drill) => void) =>
  drill
    ? {
        role: "button",
        tabIndex: 0,
        onClick: () => onDrill(drill),
        onKeyDown: (event: KeyboardEvent) => {
          if (event.key === "Enter" || event.key === " ") {
            event.preventDefault();
            onDrill(drill);
          }
        },
      }
    : {};

/**
 * One node: its bar in the flow's color and a label with its name and amount, outside the
 * diagram on its side (above it for the middle). A node with transactions behind it is a button.
 */
function FlowNodeShape({
  x,
  y,
  width,
  height,
  payload,
  onDrill,
}: NodeProps & { onDrill: (d: Drill) => void }) {
  const node = payload as unknown as FlowNode;
  const labelY = node.side === "hub" ? y - 10 : y + height / 2;
  const labelX =
    node.side === "source"
      ? x - 8
      : node.side === "use"
        ? x + width + 8
        : x + width / 2;
  const anchor =
    node.side === "source" ? "end" : node.side === "use" ? "start" : "middle";
  const label = text.cashFlow.nodeAmount(node.name, node.amount);
  // The middle's label is one line above it; the sides' are two, centred on the bar.
  const twoLines = node.side !== "hub";
  const ringTop = twoLines
    ? Math.min(y, labelY - LABEL_HALF) - 4
    : Math.min(y, labelY - 11) - 4;
  const ringBottom = twoLines
    ? Math.max(y + height, labelY + LABEL_HALF) + 4
    : y + Math.max(height, 22) + 4;
  return (
    <g
      {...onActivate(node.drill, onDrill)}
      aria-label={
        node.drill ? text.cashFlow.nodeDrill(node.name, node.amount) : label
      }
      className={`group outline-none ${node.drill ? "cursor-pointer" : ""}`}
    >
      {/* The focus ring: a rounded box around the bar and its label. */}
      <rect
        x={node.side === "source" ? x - LABEL_ROOM + 4 : x - 4}
        y={ringTop}
        width={node.side === "hub" ? width + 8 : LABEL_ROOM + width}
        height={ringBottom - ringTop}
        rx={8}
        fill="none"
        stroke={ACCENT}
        strokeWidth={2}
        className="hidden group-focus-visible:block"
      />
      <rect
        x={x}
        y={y}
        width={width}
        height={Math.max(height, 1)}
        rx={2}
        fill={node.color}
      />
      <text
        x={labelX}
        y={labelY}
        textAnchor={anchor}
        dominantBaseline="middle"
        fontSize={LABEL_SIZE}
        fill={INK}
        aria-hidden
      >
        <tspan
          {...(twoLines && { x: labelX, dy: "-0.6em" })}
          fontWeight={500}
          className={
            node.drill
              ? "decoration-ink/40 underline-offset-4 group-hover:underline"
              : ""
          }
        >
          {node.name}
        </tspan>
        <tspan
          {...(twoLines ? { x: labelX, dy: "1.2em" } : { dx: 6 })}
          fillOpacity={0.7}
          className="tabular-nums"
        >
          {node.amount}
        </tspan>
      </text>
    </g>
  );
}

/** A band from one node to the next, in the color of the side that isn't the middle. */
function FlowLink({
  sourceX,
  sourceY,
  sourceControlX,
  targetX,
  targetY,
  targetControlX,
  linkWidth,
  payload,
}: LinkProps) {
  const source = payload.source as unknown as FlowNode;
  const target = payload.target as unknown as FlowNode;
  const color = source.side === "hub" ? target.color : source.color;
  return (
    <path
      d={`M${sourceX},${sourceY} C${sourceControlX},${sourceY} ${targetControlX},${targetY} ${targetX},${targetY}`}
      fill="none"
      stroke={color}
      strokeOpacity={0.3}
      strokeWidth={Math.max(linkWidth, 1)}
    />
  );
}

/** "You saved $2,000 (33%): $1,500 invested, $500 kept in cash", or how the gap was covered. */
function summary(
  cf: NonNullable<SectionProps["report"]["cashFlow"]>,
  currency: string,
) {
  const money = (v: string | undefined) => formatMoney(v ?? "0", currency);
  const rate = cf.savingsRate == null ? "" : text.percent(cf.savingsRate);
  const saved = cf.saved ?? "0";
  if (Number(saved) < 0) {
    return text.cashFlow.overspent(
      money(saved.replace(/^-/, "")),
      rate,
      money(cf.fromSavings),
    );
  }
  if (Number(cf.fromSavings ?? "0") > 0) {
    return text.cashFlow.savedFromSavings(
      money(saved),
      rate,
      money(cf.invested),
      money(cf.fromSavings),
    );
  }
  return text.cashFlow.savedLine(
    money(saved),
    rate,
    money(cf.invested),
    money(cf.keptInCash),
  );
}

/**
 * Where money came from (income by category, refunds beyond purchases, savings drawn down) and
 * where it went (spending by group, invested, kept in cash), through one middle node, so every band
 * is an exact amount the server computed.
 */
export function CashFlowSection({
  report,
  params,
  nameOf,
  onDrill,
  frame,
}: SectionProps) {
  const currency = report.currency ?? "USD";
  const money = (v: string | undefined) => formatMoney(v ?? "0", currency);
  const cf = report.cashFlow ?? {};
  const sources = cf.sources ?? [];
  const uses = cf.uses ?? [];

  const toNode = (
    side: "source" | "use",
    key: string,
    amount: string | undefined,
  ): FlowNode => {
    const name = nameOf(key);
    const shown = money(amount);
    return {
      name,
      amount: shown,
      side,
      color: flowColor(key),
      drill: flowDrill(params, side, key, { title: name, total: shown }),
    };
  };
  // In whole cents, so adding never drifts.
  const totalCents = sources.reduce(
    (sum, f) => sum + Math.round(Number(f.amount ?? 0) * 100),
    0,
  );
  const nodes: FlowNode[] = [
    ...sources.map((f) => toNode("source", f.key ?? "", f.amount)),
    {
      name: text.cashFlow.total,
      // Sources and uses balance on the server; this sum only labels the middle.
      amount: formatMoney((totalCents / 100).toFixed(2), currency),
      side: "hub",
      color: INK,
      drill: null,
    },
    ...uses.map((f) => toNode("use", f.key ?? "", f.amount)),
  ];
  const hub = sources.length;
  const links = [
    ...sources.map((f, i) => ({
      source: i,
      target: hub,
      value: Number(f.amount),
    })),
    ...uses.map((f, i) => ({
      source: hub,
      target: hub + 1 + i,
      value: Number(f.amount),
    })),
  ];
  const height =
    Math.max(sources.length, uses.length, 6) * ROW_HEIGHT + NODE_PADDING;

  const drillCell = (side: "source" | "use", key: string, amount?: string) => {
    const node = toNode(side, key, amount);
    return node.drill ? (
      <button
        type="button"
        className={drillButton}
        aria-label={text.cashFlow.nodeDrill(node.name, node.amount)}
        onClick={() => node.drill && onDrill(node.drill)}
      >
        {node.name}
      </button>
    ) : (
      node.name
    );
  };

  const empty = sources.length === 0 || uses.length === 0;
  return (
    <SectionCard
      title={text.cashFlow.title}
      csvSection="cash-flow"
      {...frame}
      note={cf.noIncome ? undefined : text.cashFlow.payrollNote}
      chart={
        cf.noIncome ? (
          <p className="text-[15px]">
            {hasFilters(params)
              ? text.cashFlow.noIncome
              : text.cashFlow.noIncomeUnfiltered}
          </p>
        ) : empty ? (
          <p className="text-sm text-ink/70">{text.section.empty}</p>
        ) : (
          <div className="flex flex-col gap-4">
            <p className="text-[15px] font-medium">{summary(cf, currency)}</p>
            {/* Wide enough for both columns of labels; it scrolls sideways on a phone. */}
            <figure
              aria-label={text.cashFlow.chartLabel}
              className="-mx-1 overflow-x-auto px-1 pb-1"
            >
              <div
                className="min-w-[520px] text-ink"
                style={{ height: height + 40 }}
              >
                <ResponsiveContainer width="100%" height="100%">
                  <Sankey
                    data={{ nodes, links }}
                    sort={false}
                    nodeWidth={NODE_WIDTH}
                    nodePadding={NODE_PADDING}
                    linkCurvature={0.5}
                    accessibilityLayer={false}
                    margin={{
                      top: 28,
                      bottom: 12,
                      left: LABEL_ROOM,
                      right: LABEL_ROOM,
                    }}
                    node={(props: NodeProps) => (
                      <FlowNodeShape {...props} onDrill={onDrill} />
                    )}
                    link={(props: LinkProps) => <FlowLink {...props} />}
                  />
                </ResponsiveContainer>
              </div>
            </figure>
          </div>
        )
      }
      table={
        <DataTable
          caption={text.cashFlow.title}
          head={[
            { value: text.cashFlow.flow },
            { value: text.cashFlow.side },
            { value: text.cashFlow.amount, numeric: true },
          ]}
          rows={[
            ...sources.map((f) => [
              { value: drillCell("source", f.key ?? "", f.amount) },
              { value: text.cashFlow.sources },
              { value: money(f.amount), numeric: true },
            ]),
            ...uses.map((f) => [
              { value: drillCell("use", f.key ?? "", f.amount) },
              { value: text.cashFlow.uses },
              { value: money(f.amount), numeric: true },
            ]),
          ]}
        />
      }
    />
  );
}
