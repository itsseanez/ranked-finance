/* oxlint-disable jsx-a11y/prefer-tag-over-role -- a slider and a button group that hold a chart, which <input> and <fieldset> can't */
import { memo, useId, useMemo, useState, type KeyboardEvent } from "react";
import {
  Line,
  LineChart,
  ReferenceDot,
  ReferenceLine,
  ResponsiveContainer,
  XAxis,
  YAxis,
} from "recharts";
import type { HistoryRange, NetWorthPoint } from "@/features/home/api";
import { text } from "@/features/home/text";
import { formatDate, formatMoney } from "@/lib/money";

const RANGES: HistoryRange[] = ["30d", "1y", "all"];
const ACCENT = "#5B3FD6";

/** Every point as a table row. Memoized: scrubbing re-renders the chart, not hundreds of rows. */
const PointsTable = memo(function PointsTable({
  points,
  currency,
}: {
  points: NetWorthPoint[];
  currency: string;
}) {
  return (
    <table className="w-full text-left text-sm">
      <caption className="sr-only">{text.chart.tableCaption}</caption>
      <thead>
        <tr className="border-b border-line">
          <th scope="col" className="px-3 py-2 font-medium">
            {text.chart.dateColumn}
          </th>
          <th scope="col" className="px-3 py-2 text-right font-medium">
            {text.chart.valueColumn}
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
                <span className="text-ink/70"> ({text.chart.derivedNote})</span>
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

  return (
    <div>
      <div className="flex items-start justify-between gap-4">
        <output aria-live="polite" className="min-h-12 text-sm text-ink/70">
          {active && (
            <>
              <span className="block text-xl font-semibold text-ink">
                {formatMoney(active.value ?? "0", currency)}
              </span>
              <span>{formatDate(active.date ?? "")}</span>
              {active.derived && <span> · {text.chart.derivedNote}</span>}
            </>
          )}
        </output>
        <div
          role="group"
          aria-label={text.chart.rangeGroup}
          className="flex gap-2"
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
              className={`h-10 min-w-12 rounded-full border px-4 text-sm font-semibold focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${
                r === range
                  ? "border-accent bg-accent text-white"
                  : "border-line bg-card hover:bg-black/5"
              }`}
            >
              {text.chart.ranges[r]}
            </button>
          ))}
        </div>
      </div>

      {points.length === 0 ? (
        <p className="py-16 text-center text-sm text-ink/70">
          {text.chart.empty}
        </p>
      ) : (
        <>
          {/* A slider widget, but not an <input type="range">: that can't hold a chart. */}
          <div
            role="slider"
            tabIndex={0}
            aria-label={text.chart.label}
            aria-describedby={hintId}
            aria-valuemin={0}
            aria-valuemax={last}
            aria-valuenow={index}
            aria-valuetext={`${formatMoney(active.value ?? "0", currency)}, ${formatDate(active.date ?? "")}`}
            onKeyDown={onKeyDown}
            onBlur={() => setPicked(null)}
            className="mt-2 h-64 rounded-xl focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
          >
            <ResponsiveContainer width="100%" height="100%">
              <LineChart
                data={chartData}
                margin={{ top: 8, right: 8, bottom: 8, left: 8 }}
                accessibilityLayer={false}
                onMouseMove={(state) => {
                  const i = Number(state.activeTooltipIndex);
                  if (Number.isInteger(i)) setPicked(i);
                }}
                onMouseLeave={() => setPicked(null)}
              >
                <XAxis dataKey="date" hide />
                <YAxis hide domain={["dataMin", "dataMax"]} />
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
                      stroke="#FFFFFF"
                      strokeWidth={2}
                      ifOverflow="visible"
                    />
                  </>
                )}
              </LineChart>
            </ResponsiveContainer>
          </div>
          <p id={hintId} className="sr-only">
            {text.chart.scrubHint}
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
        className="mt-3 text-sm font-medium text-accent underline-offset-2 hover:underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
      >
        {showTable ? text.chart.hideTable : text.chart.showTable}
      </button>
      <div
        className={
          showTable
            ? "mt-2 max-h-72 overflow-auto rounded-xl border border-line"
            : "sr-only"
        }
      >
        <PointsTable points={points} currency={currency} />
      </div>
    </div>
  );
}
