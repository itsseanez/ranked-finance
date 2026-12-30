/* oxlint-disable jsx-a11y/prefer-tag-over-role -- a slider and a button group that hold a chart, which <input> and <fieldset> can't */
import {
  memo,
  useId,
  useMemo,
  useRef,
  useState,
  type KeyboardEvent,
  type PointerEvent,
} from "react";
import { pointIndexAt } from "@/lib/chart-index";
import {
  CartesianGrid,
  Line,
  LineChart,
  ReferenceDot,
  ReferenceLine,
  ResponsiveContainer,
  XAxis,
  YAxis,
} from "recharts";
import { formatDate, formatMoney, formatMoneyCompact } from "@/lib/money";
import type { HistoryRange, NetWorthPoint } from "@/lib/net-worth";
import { netWorthChartText } from "@/components/net-worth-chart-text";

const RANGES: HistoryRange[] = ["30d", "ytd", "1y", "all"];
/** The plot's margin inside the chart box, on every side; touch scrubbing measures from it. */
const CHART_INSET = 8;
/** The money scale's width, left of the plot. */
const SCALE_WIDTH = 52;
/** Theme tokens, so the line and dot follow dark mode (the line lightens, the dot ring is the card). */
const ACCENT = "var(--color-accent-line)";
const CARD = "var(--color-card)";

/** Every point as a table row. Memoized: scrubbing re-renders the chart, not hundreds of rows. */
const PointsTable = memo(function PointsTable({
  points,
  currency,
  series,
}: {
  points: NetWorthPoint[];
  currency: string;
  series: string;
}) {
  return (
    <table className="w-full text-left text-sm">
      <caption className="sr-only">
        {netWorthChartText.tableCaption(series)}
      </caption>
      <thead>
        <tr className="border-b border-line">
          <th scope="col" className="px-3 py-2 font-medium">
            {netWorthChartText.dateColumn}
          </th>
          <th scope="col" className="px-3 py-2 text-right font-medium">
            {series}
          </th>
        </tr>
      </thead>
      <tbody>
        {points.map((p) => (
          <tr key={p.date} className="border-b border-line last:border-0">
            <td className="px-3 py-1.5">{formatDate(p.date ?? "")}</td>
            <td className="px-3 py-1.5 text-right">
              {formatMoney(p.value ?? "0", currency)}
              {p.derived && (
                <span className="text-ink/70">
                  {" "}
                  ({netWorthChartText.derivedNote})
                </span>
              )}
            </td>
          </tr>
        ))}
      </tbody>
    </table>
  );
});

type NetWorthChartProps = {
  points: NetWorthPoint[];
  range: HistoryRange;
  currency: string;
  onRangeChange: (range: HistoryRange) => void;
  /** What the line measures, for the slider's name and the table: "Net worth" unless filtered. */
  series?: string;
};

/**
 * The net worth line with a range picker. Scrubbing works by hover or keyboard; the chart is a
 * slider (Left/Right one point, Home/End the ends), its readout is announced, and a table of every
 * point sits behind it. None of that depends on the drawing, so it works without the SVG.
 */
export function NetWorthChart({
  points,
  range,
  currency,
  onRangeChange,
  series = netWorthChartText.netWorth,
}: NetWorthChartProps) {
  // null means "no point picked": show the latest one (today's live total).
  const [picked, setPicked] = useState<number | null>(null);
  const [showTable, setShowTable] = useState(false);
  const hintId = useId();

  const last = points.length - 1;
  const index = Math.min(picked ?? last, last);
  const active = points[index];
  const chartData = useMemo(
    () =>
      points.map((p) => ({
        date: p.date ?? "",
        value: Number(p.value), // for drawing only; every displayed amount is the server's string
      })),
    [points],
  );

  function onKeyDown(event: KeyboardEvent) {
    const next = {
      ArrowLeft: index - 1,
      ArrowRight: index + 1,
      Home: 0,
      End: last,
    }[event.key];
    if (next === undefined) return;
    event.preventDefault();
    setPicked(Math.max(0, Math.min(last, next)));
  }

  // A finger drag scrubs like the mouse does; mouse movement is handled by the chart itself.
  // touch-pan-y leaves vertical drags to the page. A touch picks nothing until the finger moves
  // sideways, and if the browser takes the gesture as a scroll (pointercancel) the readout goes
  // back to what it showed before, so scrolling past the chart never leaves a stray date.
  const beforeTouch = useRef<number | null>(null);
  const onTouchStart = (event: PointerEvent<HTMLDivElement>) => {
    if (event.pointerType === "touch") beforeTouch.current = picked;
  };
  const onTouchCancel = (event: PointerEvent<HTMLDivElement>) => {
    if (event.pointerType === "touch") setPicked(beforeTouch.current);
  };
  const onTouchPoint = (event: PointerEvent<HTMLDivElement>) => {
    if (event.pointerType !== "touch") return;
    const box = event.currentTarget.getBoundingClientRect();
    setPicked(
      pointIndexAt(
        event.clientX - box.left - SCALE_WIDTH,
        box.width - SCALE_WIDTH,
        points.length,
        CHART_INSET,
      ),
    );
  };

  return (
    <div>
      <div className="flex flex-wrap items-start justify-between gap-x-4 gap-y-3">
        <output aria-live="polite" className="min-h-12 text-sm text-ink/70">
          {active && (
            <>
              <span className="block text-xl font-semibold text-ink">
                {formatMoney(active.value ?? "0", currency)}
              </span>
              <span>{formatDate(active.date ?? "")}</span>
              {active.derived && (
                <span> · {netWorthChartText.derivedNote}</span>
              )}
            </>
          )}
        </output>
        <div
          role="group"
          aria-label={netWorthChartText.rangeGroup}
          className="flex gap-1.5 min-[400px]:gap-2"
        >
          {RANGES.map((r) => (
            <button
              key={r}
              type="button"
              aria-pressed={r === range}
              onClick={() => {
                setPicked(null);
                onRangeChange(r);
              }}
              className={`h-10 min-w-12 rounded-full border px-3 text-sm min-[400px]:px-4 font-semibold focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${
                r === range
                  ? "border-accent-fill bg-accent-fill text-on-accent"
                  : "border-line bg-card hover:bg-ink/5"
              }`}
            >
              {netWorthChartText.ranges[r]}
            </button>
          ))}
        </div>
      </div>

      {points.length === 0 ? (
        <p className="py-16 text-center text-sm text-ink/70">
          {netWorthChartText.empty}
        </p>
      ) : (
        <>
          {/* A slider widget, but not an <input type="range">: that can't hold a chart. */}
          <div
            role="slider"
            tabIndex={0}
            aria-label={netWorthChartText.label(series)}
            aria-describedby={hintId}
            aria-valuemin={0}
            aria-valuemax={last}
            aria-valuenow={index}
            aria-valuetext={`${formatMoney(active.value ?? "0", currency)}, ${formatDate(active.date ?? "")}`}
            onKeyDown={onKeyDown}
            onBlur={() => setPicked(null)}
            onPointerDown={onTouchStart}
            onPointerMove={onTouchPoint}
            onPointerCancel={onTouchCancel}
            className="mt-2 h-64 touch-pan-y touch-pinch-zoom rounded-xl focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
          >
            <ResponsiveContainer width="100%" height="100%">
              <LineChart
                data={chartData}
                margin={{
                  top: CHART_INSET,
                  right: CHART_INSET,
                  bottom: CHART_INSET,
                  left: CHART_INSET,
                }}
                accessibilityLayer={false}
                onMouseMove={(state) => {
                  const i = Number(state.activeTooltipIndex);
                  if (Number.isInteger(i)) setPicked(i);
                }}
                onMouseLeave={() => setPicked(null)}
              >
                <XAxis dataKey="date" hide />
                {/* A scale, so a sudden jump reads as money that moved, not a broken line. */}
                <CartesianGrid vertical={false} stroke="var(--color-line)" />
                <YAxis
                  domain={["auto", "auto"]}
                  tickCount={4}
                  interval={0}
                  width={SCALE_WIDTH}
                  axisLine={false}
                  tickLine={false}
                  tick={{
                    fill: "var(--color-ink)",
                    fillOpacity: 0.7,
                    fontSize: 12,
                  }}
                  tickFormatter={(v: number) => formatMoneyCompact(v, currency)}
                />
                <Line
                  type="monotone"
                  dataKey="value"
                  stroke={ACCENT}
                  strokeWidth={2}
                  dot={false}
                  activeDot={false}
                  isAnimationActive={false}
                />
                {active && (
                  <>
                    <ReferenceLine
                      x={active.date}
                      stroke={ACCENT}
                      strokeDasharray="3 3"
                      ifOverflow="visible"
                    />
                    <ReferenceDot
                      x={active.date}
                      y={Number(active.value)}
                      r={5}
                      fill={ACCENT}
                      stroke={CARD}
                      strokeWidth={2}
                      ifOverflow="visible"
                    />
                  </>
                )}
              </LineChart>
            </ResponsiveContainer>
          </div>
          <p id={hintId} className="sr-only">
            {netWorthChartText.scrubHint}
          </p>
          <div className="mt-1 flex justify-between text-sm text-ink/70">
            <span>{formatDate(points[0].date ?? "")}</span>
            <span>{formatDate(points[last].date ?? "")}</span>
          </div>
        </>
      )}

      <button
        type="button"
        aria-pressed={showTable}
        onClick={() => setShowTable((v) => !v)}
        className="mt-3 text-sm font-medium text-accent underline decoration-accent-line underline-offset-4 hover:text-accent-dark focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
      >
        {showTable ? netWorthChartText.hideTable : netWorthChartText.showTable}
      </button>
      <div
        className={
          showTable
            ? "mt-2 max-h-72 overflow-auto rounded-xl border border-line"
            : "sr-only"
        }
      >
        <PointsTable points={points} currency={currency} series={series} />
      </div>
    </div>
  );
}
