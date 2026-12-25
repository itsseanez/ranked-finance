/**
 * What the Spending section's Bars and Donut views draw, worked out from the server's group totals.
 * Amounts stay in whole cents so adding never drifts; every amount shown is either the server's
 * string or a sum of whole cents written back as a decimal string.
 */

type Group = { key?: string; amount?: string; previous?: string };

const cents = (v: string | undefined) => Math.round(Number(v ?? 0) * 100);

export type BarRow = {
  key: string;
  amount: string;
  previous: string;
  cents: number;
  /** Share of all positive spending, or null for a group where refunds beat purchases. */
  share: number | null;
  /** Bar lengths, 0–1 of the longest bar (this period or previous). */
  width: number;
  previousWidth: number;
};

/** Groups with spending, largest first; net-refund groups last, with no share. */
export function barRows(groups: Group[]): BarRow[] {
  const rows = groups
    .map((g) => ({
      key: g.key ?? "",
      amount: g.amount ?? "0",
      previous: g.previous ?? "0",
      cents: cents(g.amount),
      previousCents: cents(g.previous),
    }))
    .filter((r) => r.cents !== 0)
    .sort((a, b) => b.cents - a.cents);
  const positive = rows.reduce((sum, r) => sum + Math.max(0, r.cents), 0);
  const longest = Math.max(
    1,
    ...rows.map((r) =>
      Math.max(Math.abs(r.cents), Math.max(0, r.previousCents)),
    ),
  );
  return rows.map(({ previousCents, ...r }) => ({
    ...r,
    share: r.cents > 0 && positive > 0 ? r.cents / positive : null,
    width: Math.abs(r.cents) / longest,
    previousWidth: Math.max(0, previousCents) / longest,
  }));
}

export type Slice = {
  /** The group, or null for Other. */
  key: string | null;
  amount: string;
  cents: number;
  share: number;
  /** The groups added up in Other. */
  rest?: string[];
};

/** How many groups get their own slice before the rest become Other. */
export const DONUT_SLICES = 6;

/**
 * The largest groups as slices and the rest as Other (only when two or more are left over). A
 * slice can't be negative, so net-refund groups are left out and counted.
 */
export function donutSlices(groups: Group[]): {
  slices: Slice[];
  leftOut: number;
} {
  const positive = groups
    .map((g) => ({
      key: g.key ?? "",
      amount: g.amount ?? "0",
      cents: cents(g.amount),
    }))
    .filter((g) => g.cents > 0)
    .sort((a, b) => b.cents - a.cents);
  const leftOut = groups.filter((g) => cents(g.amount) < 0).length;
  const total = positive.reduce((sum, g) => sum + g.cents, 0);
  const keep =
    positive.length > DONUT_SLICES + 1
      ? positive.slice(0, DONUT_SLICES)
      : positive;
  const rest = positive.slice(keep.length);
  const slices: Slice[] = keep.map((g) => ({ ...g, share: g.cents / total }));
  if (rest.length > 0) {
    const restCents = rest.reduce((sum, g) => sum + g.cents, 0);
    slices.push({
      key: null,
      amount: (restCents / 100).toFixed(2),
      cents: restCents,
      share: restCents / total,
      rest: rest.map((g) => g.key),
    });
  }
  return { slices, leftOut };
}

type Merchant = { merchantKey?: string; merchant?: string; spending?: string };

export type MerchantSlice = {
  /** The merchant, or null for "Everything else". */
  key: string | null;
  /** The merchant's name ("" for Everything else, whose label comes from the page's text). */
  name: string;
  amount: string;
  cents: number;
  /** Share of all spending. */
  share: number;
};

/** How many merchants get their own slice. */
export const MERCHANT_SLICES = 10;

/**
 * The top merchants' donut, out of all spending: each merchant with a positive net amount, then
 * "Everything else" (key null): total spending (the positive groups) minus those merchants, when
 * positive. Net-refund merchants can't be a slice, so they're left out and counted. No positive
 * merchant means no slices, never a lone Everything else at 100%.
 */
export function merchantSlices(
  merchants: Merchant[],
  groups: Group[],
): { slices: MerchantSlice[]; leftOut: number } {
  const positive = merchants
    .map((m) => ({
      key: m.merchantKey ?? "",
      name: m.merchant || m.merchantKey || "",
      amount: m.spending ?? "0",
      cents: cents(m.spending),
    }))
    .filter((m) => m.cents > 0)
    .sort((a, b) => b.cents - a.cents)
    .slice(0, MERCHANT_SLICES);
  const leftOut = merchants.filter((m) => cents(m.spending) < 0).length;
  if (positive.length === 0) return { slices: [], leftOut };
  const shown = positive.reduce((sum, m) => sum + m.cents, 0);
  const spending = groups.reduce(
    (sum, g) => sum + Math.max(0, cents(g.amount)),
    0,
  );
  // Merchants can't add up to more than the whole; if the totals disagree, the merchants are it.
  const total = Math.max(spending, shown);
  const slices: MerchantSlice[] = positive.map((m) => ({
    ...m,
    share: m.cents / total,
  }));
  const rest = total - shown;
  if (rest > 0)
    slices.push({
      key: null,
      name: "",
      amount: (rest / 100).toFixed(2),
      cents: rest,
      share: rest / total,
    });
  return { slices, leftOut };
}
