/** Theme tokens for Recharts, so every chart follows dark mode. */
export const INK = "var(--color-ink)";
export const LINE = "var(--color-line)";
export const CARD = "var(--color-card)";
export const ACCENT = "var(--color-accent-line)";
export const GAIN = "var(--color-gain)";
export const DEBT = "var(--color-debt)";
export const WARN = "var(--color-warn)";
/** A neutral gray that reads in both themes, for a series beside a red one (loans beside cards). */
export const MUTED = "var(--color-chart-neutral)";

/**
 * Slices that aren't category groups (the top merchants donut), in order: theme tokens, so each
 * keeps 3:1 on the card in both themes (styles/theme.css). The list beside the donut names every slice, so color is never the only signal.
 */
// Spelled out: Tailwind keeps a theme variable only when it finds its name in the source.
export const SLICE_COLORS = [
  "var(--color-slice-1)",
  "var(--color-slice-2)",
  "var(--color-slice-3)",
  "var(--color-slice-4)",
  "var(--color-slice-5)",
  "var(--color-slice-6)",
  "var(--color-slice-7)",
  "var(--color-slice-8)",
  "var(--color-slice-9)",
  "var(--color-slice-10)",
];
/** The "Everything else" slice: grey, so it reads as the rest rather than one more merchant. */
export const REST_SLICE = "var(--color-slice-rest)";

/** Axis ticks: small, and the same muted ink as the page's secondary text. */
export const tick = { fill: INK, fillOpacity: 0.7, fontSize: 12 };

/** The tooltip box: a card above the page. */
export const tooltipStyle = {
  contentStyle: {
    background: CARD,
    border: `1px solid ${LINE}`,
    borderRadius: 12,
    color: INK,
    fontSize: 13,
  },
  labelStyle: { color: INK, fontWeight: 600 },
  itemStyle: { color: INK },
  cursor: { fill: INK, fillOpacity: 0.05 },
};

/** A key under or above a chart: a swatch and a name, so color is never the only signal. */
export type LegendItem = {
  label: string;
  color: string;
  line?: boolean;
  /** A dashed line swatch, for a series drawn dashed. */
  dashed?: boolean;
  /** The swatch's opacity, for a series drawn faint. */
  opacity?: number;
};
