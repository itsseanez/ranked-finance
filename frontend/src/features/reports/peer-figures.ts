import { formatMoney } from "@/lib/money";
import { reportSectionId, type PeerStandingView } from "@/lib/peers";

/**
 * Where a standing puts the household's dot on 5C's percentile track (low values on the left).
 * "More than about X%" sits at X; "less than about X%" at 100 − X; zero ("none") sits at the left
 * end, where the group's zeros are. The track keeps it between 1 and 99.
 */
export function trackPosition(s: PeerStandingView): number {
  const percent = s.percent ?? 0;
  if (s.kind === "none") return 1;
  return s.kind === "less" ? 100 - percent : percent;
}

/**
 * A median worth marking: present and not zero. Many groups' medians are $0 (most households hold
 * no taxable investments), and a tick or "typical $0" there would read as a typical balance.
 */
export const showsMedian = (median: string | undefined): median is string =>
  median != null && Number(median) !== 0;

const ratioFormat = new Intl.NumberFormat(undefined, {
  style: "percent",
  maximumFractionDigits: 0,
});

/** A ratio the server sent as a percent ("18.0", "1000.00") as text: "18%", "1,000%". */
export const formatRatio = (percent: string): string =>
  ratioFormat.format(Number(percent) / 100);

const listFormat = new Intl.ListFormat(undefined, {
  style: "long",
  type: "conjunction",
});

/** Names or words joined for a sentence: "Alex", "Alex and Sam", "HSA, crypto, and other assets". */
export const joinList = (items: string[]): string => listFormat.format(items);

/**
 * Scrolls to a Reports section and moves focus there, so a keyboard user lands where they went.
 * Smooth unless the person asked for reduced motion.
 */
export function goToSection(id: string) {
  const target = document.getElementById(id);
  if (!target) return;
  const reduce = window.matchMedia?.(
    "(prefers-reduced-motion: reduce)",
  ).matches;
  target.scrollIntoView?.({
    behavior: reduce ? "auto" : "smooth",
    block: "start",
  });
  target.focus({ preventScroll: true });
}

/** The element id of a Reports section, which the scorecard and Home link to. */
export const sectionId = reportSectionId;

const ordinalRules = new Intl.PluralRules("en-US", { type: "ordinal" });
const ordinalSuffix: Record<string, string> = {
  one: "st",
  two: "nd",
  few: "rd",
  other: "th",
};

/** A percentile as an ordinal: 1 → "1st", 22 → "22nd", 77 → "77th". */
export const ordinal = (n: number): string =>
  `${n}${ordinalSuffix[ordinalRules.select(n)] ?? "th"}`;

/** A balance to the dollar for a big number or a row ("$292,605"); the tables keep the cents. */
export const wholeMoney = (amount: string | undefined, currency: string) =>
  formatMoney(String(Math.round(Number(amount ?? 0))), currency);
