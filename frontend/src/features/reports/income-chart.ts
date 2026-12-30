/**
 * What the Income section's Bars, Donut, and Table views draw, worked out from the server's income
 * lines and buckets. Amounts stay in whole cents so adding never drifts; every amount shown is
 * either the server's string or a sum of whole cents written back as a decimal string.
 */
import type { Report } from "@/features/reports/api";
import { REST_SLICE, SLICE_COLORS } from "@/features/reports/chart-style";
import { bucketLabel } from "@/features/reports/income-spending-rows";
import type { IncomeBy } from "@/features/reports/url-state";
import { formatMoney } from "@/lib/money";

type Income = NonNullable<Report["income"]>;
type ServerBucket = NonNullable<Income["buckets"]>[number];

const cents = (v: string | null | undefined) =>
  Math.round(Number(v ?? 0) * 100);
const decimal = (c: number) => (c / 100).toFixed(2);

/**
 * One category's or payer's income over the whole period. `key` is the category key, or the
 * payer's merchant key with "" for income without a merchant (No payer), which is also how the
 * server keys it inside each bucket.
 */
export type IncomeLine = {
  key: string;
  /** The payer's name from the server; none for categories and No payer. */
  merchant?: string;
  amount: string;
  cents: number;
  /** The payer's transaction count; none for categories. */
  count?: number;
};

/** One bucket's amounts for the chosen split; `values` is null in a bucket still to come. */
export type IncomeBucket = {
  start: string;
  end: string;
  values: Record<string, string> | null;
  total: string | null;
};

/** The lines and buckets for one split (By category or By payer), keyed the same way. */
export function incomeLines(
  income: Income,
  by: IncomeBy,
): { lines: IncomeLine[]; buckets: IncomeBucket[] } {
  const lines: IncomeLine[] =
    by === "category"
      ? (income.byCategory ?? []).map((l) => ({
          key: l.key ?? "",
          amount: l.amount ?? "0.00",
          cents: cents(l.amount),
        }))
      : (income.byPayer ?? []).map((l) => ({
          key: l.merchantKey ?? "",
          ...(l.merchant && { merchant: l.merchant }),
          amount: l.amount ?? "0.00",
          cents: cents(l.amount),
          count: l.count ?? 0,
        }));
  const buckets = (income.buckets ?? []).map(
    (b: ServerBucket): IncomeBucket => {
      const counted = b.total != null;
      return {
        start: b.start ?? "",
        end: b.end ?? b.start ?? "",
        values: counted
          ? ((by === "category" ? b.byCategory : b.byPayer) ?? {})
          : null,
        total: b.total ?? null,
      };
    },
  );
  return { lines, buckets };
}

/** How many lines get their own slice or series before the rest become Other. */
export const INCOME_DONUT_SLICES = 6;

/** Positive lines, largest first, and which keep their own slice (all of them when at most 7). */
function split(lines: IncomeLine[]) {
  const positive = lines
    .filter((l) => l.cents > 0)
    .sort((a, b) => b.cents - a.cents);
  const keep =
    positive.length > INCOME_DONUT_SLICES + 1
      ? positive.slice(0, INCOME_DONUT_SLICES)
      : positive;
  return { positive, keep, rest: positive.slice(keep.length) };
}

export type IncomeSlice = {
  /** The line's key, or null for Other. */
  key: string | null;
  line?: IncomeLine;
  amount: string;
  cents: number;
  /** Share of all positive income. */
  share: number;
  color: string;
  /** The lines added up in Other. */
  rest?: IncomeLine[];
};

/**
 * The donut: the six largest positive lines as slices and the rest as Other (only when two or more
 * are left over), each with its share of positive income. A slice can't be negative, so lines
 * whose reversals beat what came in come back in `negatives` (never dropped), for the list beside
 * the donut. The centre shows net income, the server's `total`.
 */
export function incomeDonut(
  lines: IncomeLine[],
  total: string | undefined,
): {
  slices: IncomeSlice[];
  negatives: IncomeLine[];
  zeroes: IncomeLine[];
  netTotal: string;
  netTotalCents: number;
} {
  const { positive, keep, rest } = split(lines);
  const positiveCents = positive.reduce((sum, l) => sum + l.cents, 0);
  const slices: IncomeSlice[] = keep.map((line, i) => ({
    key: line.key,
    line,
    amount: line.amount,
    cents: line.cents,
    share: line.cents / positiveCents,
    color: SLICE_COLORS[i % SLICE_COLORS.length],
  }));
  if (rest.length > 0) {
    const restCents = rest.reduce((sum, l) => sum + l.cents, 0);
    slices.push({
      key: null,
      amount: decimal(restCents),
      cents: restCents,
      share: restCents / positiveCents,
      color: REST_SLICE,
      rest,
    });
  }
  const netTotal = total ?? decimal(lines.reduce((sum, l) => sum + l.cents, 0));
  return {
    slices,
    negatives: lines.filter((l) => l.cents < 0),
    zeroes: lines.filter((l) => l.cents === 0),
    netTotal,
    netTotalCents: cents(netTotal),
  };
}

export type IncomeSeries = {
  /** The chart's data key: plain, since category keys hold dots that Recharts reads as paths. */
  dataKey: string;
  /** The line's key, or null for Other. */
  key: string | null;
  line?: IncomeLine;
  rest?: IncomeLine[];
  color: string;
  /** Its reversals beat what came in over the period (or cancel it out). */
  negative: boolean;
};

export type IncomeBarRow = {
  start: string;
  end: string;
  label: string;
  /** False for a bucket still to come: on the axis, with nothing drawn. */
  counted: boolean;
  /** The server's net total for the bucket, null in one to come. */
  total: string | null;
  totalShown: string;
  /** For drawing only, by data key; null in a bucket to come. */
  values: Record<string, number | null>;
  /** Each series' amount as shown, by data key (only the ones with an amount). */
  shown: Record<string, string>;
  [dataKey: string]: unknown;
};

/**
 * The stacked bars: a series for each of the six largest lines (every line when at most seven),
 * Other for the rest, then each line whose net is zero or below but moved in some bucket, so a
 * reversal draws below zero (`stackOffset="sign"`) and no amount is left out. Colors are distinct
 * slice colors (every income category shares one green), grey for Other. A bucket still to come
 * keeps its slot on the axis with nothing drawn.
 */
export function incomeBarModel(
  lines: IncomeLine[],
  buckets: IncomeBucket[],
  unit: string,
  currency: string,
): { series: IncomeSeries[]; rows: IncomeBarRow[]; hasNegative: boolean } {
  const { keep, rest } = split(lines);
  const moved = (key: string) =>
    buckets.some((b) => b.values != null && cents(b.values[key]) !== 0);
  const others = lines.filter((l) => l.cents <= 0 && moved(l.key));
  const series: IncomeSeries[] = keep.map((line, i) => ({
    dataKey: `s${i}`,
    key: line.key,
    line,
    color: SLICE_COLORS[i % SLICE_COLORS.length],
    negative: false,
  }));
  if (rest.length > 0)
    series.push({
      dataKey: "other",
      key: null,
      rest,
      color: REST_SLICE,
      negative: false,
    });
  others.forEach((line, i) => {
    const n = keep.length + i;
    series.push({
      dataKey: `s${n}`,
      key: line.key,
      line,
      color: SLICE_COLORS[n % SLICE_COLORS.length],
      negative: line.cents < 0,
    });
  });

  const money = (c: number) => formatMoney(decimal(c), currency);
  let hasNegative = false;
  const rows = buckets.map((b): IncomeBarRow => {
    const values: Record<string, number | null> = {};
    const shown: Record<string, string> = {};
    for (const s of series) {
      if (b.values == null) {
        values[s.dataKey] = null;
        continue;
      }
      const map = b.values;
      const c =
        s.key == null
          ? (s.rest ?? []).reduce((sum, l) => sum + cents(map[l.key]), 0)
          : cents(map[s.key]);
      values[s.dataKey] = c / 100;
      if (c !== 0) shown[s.dataKey] = money(c);
      if (c < 0) hasNegative = true;
    }
    return {
      start: b.start,
      end: b.end,
      label: bucketLabel(b, unit),
      counted: b.values != null,
      total: b.total,
      totalShown: formatMoney(b.total ?? "0", currency),
      values,
      shown,
      ...values,
    };
  });
  return { series, rows, hasNegative };
}

export type IncomeTableRow = {
  key: string;
  line: IncomeLine;
  amount: string;
  /** Share of all positive income, or null for a line at zero or below. */
  share: number | null;
};

/** Every line, largest first and none folded into Other, with its share and the net total. */
export function incomeTableRows(
  lines: IncomeLine[],
  total: string | undefined,
): { rows: IncomeTableRow[]; netTotal: string } {
  const positiveCents = lines.reduce((sum, l) => sum + Math.max(0, l.cents), 0);
  const rows = [...lines]
    .sort((a, b) => b.cents - a.cents)
    .map((line) => ({
      key: line.key,
      line,
      amount: line.amount,
      share:
        line.cents > 0 && positiveCents > 0 ? line.cents / positiveCents : null,
    }));
  return {
    rows,
    netTotal: total ?? decimal(lines.reduce((sum, l) => sum + l.cents, 0)),
  };
}
