// An optional "-", an optional "$", whole dollars (plain, or grouped with commas), then up to two
// decimals. Three decimals don't match, so a fraction of a cent is rejected rather than rounded.
const MONEY_INPUT = /^(-)?\$?(\d{1,3}(?:,\d{3})+|\d*)(?:\.(\d{0,2}))?$/;

// numeric(14,2) on the server: at most 12 digits before the point.
const MAX_WHOLE_DIGITS = 12;

/**
 * Turns what someone typed ("8950", "8,950.5", "$8,950.50", "-5") into the API's money format, a
 * plain decimal with two places ("8950.50"), or null if it isn't an amount of money.
 */
export function parseMoneyInput(text: string): string | null {
  const match = MONEY_INPUT.exec(text.trim());
  if (!match) return null;
  const [, sign, wholeText, cents = ""] = match;
  const whole = wholeText.replaceAll(",", "");
  if (whole === "" && cents === "") return null;
  const digits = whole.replace(/^0+(?=\d)/, "") || "0";
  if (digits.length > MAX_WHOLE_DIGITS) return null;
  const value = `${digits}.${cents.padEnd(2, "0")}`;
  return sign && value !== "0.00" ? `-${value}` : value;
}

// Building an Intl formatter is slow, and a chart table formats hundreds of values per render.
const moneyFormatters = new Map<string, Intl.NumberFormat>();
function moneyFormatter(
  currency: string,
  wholeDollars: boolean,
  signed: boolean,
) {
  const key = `${currency}:${wholeDollars}:${signed}`;
  let formatter = moneyFormatters.get(key);
  if (!formatter) {
    formatter = new Intl.NumberFormat(undefined, {
      style: "currency",
      currency,
      minimumFractionDigits: wholeDollars ? 0 : 2,
      maximumFractionDigits: 2,
      signDisplay: signed ? "exceptZero" : "auto",
    });
    moneyFormatters.set(key, formatter);
  }
  return formatter;
}

type MoneyOptions = {
  /** Debts are stored as positive balances and shown with a minus. */
  debt?: boolean;
  /** Always show the cents, as transaction amounts and month totals do. */
  cents?: boolean;
  /** "+" for money in, "-" for money out, both with cents (a transaction amount). */
  signed?: boolean;
};

/**
 * Formats an API amount ("8450.00") for display in the user's locale. Whole amounts drop the cents
 * ("$8,450"), as the mockups show, unless `cents` or `signed` is set.
 */
export function formatMoney(
  amount: string,
  currency: string,
  { debt = false, cents = false, signed = false }: MoneyOptions = {},
): string {
  const value = Number(amount);
  const wholeDollars = Number.isInteger(value) && !cents && !signed;
  return moneyFormatter(currency, wholeDollars, signed).format(
    debt && value !== 0 ? -Math.abs(value) : value,
  );
}

/**
 * An amount to the dollar ("$292,605"), for a big number, a row, or a peer strip; tables keep the
 * cents. Reports, Home, and Ranks all use it.
 */
export const wholeMoney = (amount: string | undefined, currency: string) =>
  formatMoney(String(Math.round(Number(amount ?? 0))), currency);

/** "2026-11-28" as a local date (new Date("2026-11-28") would be UTC midnight). */
function localDate(isoDate: string): Date {
  const [year, month, day] = isoDate.split("-").map(Number);
  return new Date(year, month - 1, day);
}

const dateFormatter = new Intl.DateTimeFormat(undefined, {
  dateStyle: "medium",
});

/** Formats an API date ("2026-11-28") for display in the user's locale, e.g. "Nov 28, 2026". */
export function formatDate(isoDate: string): string {
  return dateFormatter.format(localDate(isoDate));
}

const shortDateFormatter = new Intl.DateTimeFormat(undefined, {
  month: "short",
  day: "numeric",
});

/** An API date without its year ("Nov 15"), for rows under a month heading. */
export function formatShortDate(isoDate: string): string {
  return shortDateFormatter.format(localDate(isoDate));
}

/** Two API dates without their year ("Oct 5 – 11", "Oct 26 – Nov 1"); one date when they match. */
export function formatShortDateRange(from: string, to: string): string {
  return shortDateFormatter.formatRange(localDate(from), localDate(to));
}

const monthFormatter = new Intl.DateTimeFormat(undefined, {
  month: "long",
  year: "numeric",
});

/** An API month ("2026-11") in the user's locale, e.g. "November 2026". */
export function formatMonth(isoMonth: string): string {
  return monthFormatter.format(localDate(`${isoMonth}-01`));
}

const shortMonthFormatter = new Intl.DateTimeFormat(undefined, {
  month: "short",
  year: "numeric",
});

/** An API month ("2026-11") in a chart axis or a narrow column, e.g. "Nov 2026". */
export function formatShortMonth(isoMonth: string): string {
  return shortMonthFormatter.format(localDate(`${isoMonth}-01`));
}

const monthNameFormatter = new Intl.DateTimeFormat(undefined, {
  month: "short",
});
const listFormatter = new Intl.ListFormat(undefined, {
  style: "long",
  type: "conjunction",
});

/**
 * API months in a sentence, oldest first, naming a shared year once: "Oct and Nov 2026", but
 * "Dec 2026 and Jan 2027".
 */
export function formatMonthList(isoMonths: string[]): string {
  return listFormatter.format(
    isoMonths.map((month, i) =>
      isoMonths[i + 1]?.slice(0, 4) === month.slice(0, 4)
        ? monthNameFormatter.format(localDate(`${month}-01`))
        : formatShortMonth(month),
    ),
  );
}

const compactFormatters = new Map<string, Intl.NumberFormat>();

/** A chart axis tick ("$1.2K", "-$40K"). Never for an amount someone reads as the figure itself. */
export function formatMoneyCompact(value: number, currency: string): string {
  let formatter = compactFormatters.get(currency);
  if (!formatter) {
    formatter = new Intl.NumberFormat(undefined, {
      style: "currency",
      currency,
      notation: "compact",
      maximumFractionDigits: 1,
    });
    compactFormatters.set(currency, formatter);
  }
  return formatter.format(value);
}
