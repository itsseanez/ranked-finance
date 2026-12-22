import { formatPercent } from "@/lib/percent";

const WIDTH = 32;
const HEIGHT = 20;
const PAD = 1;

/**
 * Scales the server's points into the 32x20 box. This is drawing, not money math: the percent
 * text comes only from the server's string. A flat series is a horizontal line in the middle.
 */
function polylinePoints(points: string[]): string {
  const values = points.map(Number);
  const min = Math.min(...values);
  const max = Math.max(...values);
  const span = max - min;
  const step = (WIDTH - 2 * PAD) / (values.length - 1);
  return values
    .map((v, i) => {
      const y =
        span === 0
          ? HEIGHT / 2
          : HEIGHT - PAD - ((v - min) / span) * (HEIGHT - 2 * PAD);
      return `${+(PAD + i * step).toFixed(2)},${+y.toFixed(2)}`;
    })
    .join(" ");
}

/**
 * Up is green and down is red; for a debt it swaps. Zero (or no percent) is muted. On the accent
 * tint (the current row) the green is darker to keep 4.5:1 at this size.
 */
function colorClass(
  percent: string | null,
  debt: boolean,
  onTint: boolean,
): string {
  const n = percent === null ? 0 : Number(percent);
  if (n === 0) return "text-ink/70";
  return n > 0 !== debt
    ? onTint
      ? "text-gain-strong"
      : "text-gain"
    : "text-debt";
}

/**
 * A 30-day line and its percent change, both from the server. The SVG is decoration (the percent
 * is the text; the row's link name spells the trend out). Nothing under two points.
 */
export function Sparkline({
  points,
  percent,
  debt,
  onTint = false,
}: {
  points: string[];
  percent: string | null;
  debt: boolean;
  /** Drawn on the accent tint, where the plain green is too light for text. */
  onTint?: boolean;
}) {
  if (points.length < 2) return null;
  const color = colorClass(percent, debt, onTint);
  return (
    <span className="flex items-center justify-end gap-1">
      <svg
        width={WIDTH}
        height={HEIGHT}
        viewBox={`0 0 ${WIDTH} ${HEIGHT}`}
        aria-hidden="true"
        className={color}
      >
        <polyline
          points={polylinePoints(points)}
          fill="none"
          stroke="currentColor"
          strokeWidth="1.5"
          strokeLinecap="round"
          strokeLinejoin="round"
        />
      </svg>
      {percent !== null && (
        <span className={`font-mono text-xs ${color}`}>
          {formatPercent(percent)}
        </span>
      )}
    </span>
  );
}
