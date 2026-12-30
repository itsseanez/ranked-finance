import { useQuery } from "@tanstack/react-query";
import { apiFetch } from "@/lib/api-client";
import type { components } from "@/lib/api-schema";
import {
  ageBands,
  householdTypes,
  peersText,
  personTypes,
} from "@/lib/peers-text";
import { peersQueryKey } from "@/lib/query-keys";

export type PeersView = components["schemas"]["PeersResponse"];
export type GroupView = components["schemas"]["GroupView"];
export type SpendingView = components["schemas"]["PeerSpendingView"];
export type DebtsView = components["schemas"]["DebtsView"];
export type AssetsView = components["schemas"]["AssetsView"];
export type SavedView = components["schemas"]["SavedView"];
export type PeerStandingView = components["schemas"]["PeerStandingView"];
export type PercentileCardView = components["schemas"]["PercentileCardView"];

/** How the household compares with U.S. households like it (`GET /api/v1/peers`). */
export function usePeers() {
  return useQuery({
    queryKey: peersQueryKey,
    queryFn: () => apiFetch<PeersView>("/api/v1/peers"),
  });
}

export type Rarity =
  { kind: "oneIn"; n: number } | { kind: "percent"; percent: number };

/**
 * How rare a share is, in words people read easily: under half reads "about 1 in N" (N = round(1 /
 * share)), half and over reads "about X%". The share is the server's decimal string ("0.21500").
 * With `fewer` ("fewer than 1 in N") N rounds down, so it never claims rarer than the share. The
 * small addition keeps a whole 1 / share whole (1 / 0.00032 is 3124.9999999999995).
 */
export function rarity(share: string, fewer = false): Rarity {
  const value = Number(share);
  if (value < 0.5) {
    const n = 1 / value;
    return { kind: "oneIn", n: fewer ? Math.floor(n + 1e-9) : Math.round(n) };
  }
  return { kind: "percent", percent: Math.round(value * 100) };
}

/** A share as a whole percent ("0.83371" -> 83); a tiny share rounds to 0, which the text words. */
export const sharePercent = (share: string): number =>
  Math.round(Number(share) * 100);

/** A share the page can show: a positive number. */
export const usableShare = (share: string | undefined): share is string =>
  share != null && Number(share) > 0;

/**
 * "about 1 in 5" or "about 83% of", to lead a sentence's group; "fewer than 1 in 5" with `fewer`.
 */
export function rarityAmount(share: string, fewer = false): string {
  const r = rarity(share, fewer);
  if (r.kind === "percent") return peersText.percentOf(r.percent);
  return fewer ? peersText.fewerThanOneIn(r.n) : peersText.oneIn(r.n);
}

/**
 * Where a percentile puts the household, capped so it never claims the extremes: 1 to 99 reads
 * "higher than about p%" (at most 99), and 0 (below the lowest cut point) reads "lower than about
 * 99%".
 */
export function standing(p: number): {
  kind: "higher" | "lower";
  percent: number;
} {
  if (p >= 1) return { kind: "higher", percent: Math.min(p, 99) };
  return { kind: "lower", percent: 99 };
}

const capital = (s: string) => s.replace(/^./, (c) => c.toUpperCase());

/** The group's parts: who, the age band (or none for all ages), and whether it's person-level. */
function parts(g: GroupView) {
  const band = g.ageBand && g.ageBand !== "all" ? ageBands[g.ageBand] : null;
  const person = g.unit === "person";
  const type = g.householdType ?? "all";
  const who = (person ? personTypes : householdTypes)[type] ?? type;
  return { band, person, type, who };
}

/**
 * A group as it reads inside a sentence: "couples 35–44", "single women under 35", "all
 * households 35–44", "all U.S. households", "single men under 35 living with parents".
 */
export function groupLabel(g: GroupView): string {
  const { band, person, type, who } = parts(g);
  if (!band && type === "all")
    return person ? peersText.allAdultsWithParents : peersText.allHouseholds;
  const base = band ? `${who} ${band}` : who;
  return person ? `${base} ${peersText.withParents}` : base;
}

/** A group as a name on its own (the chip, the group-change line): "Couples, 35–44". */
export function groupChip(g: GroupView): string {
  const { band, person, type, who } = parts(g);
  if (!band && type === "all") return capital(groupLabel(g));
  return capital(
    [who, band, person ? peersText.withParents : null]
      .filter(Boolean)
      .join(", "),
  );
}

/**
 * A group as separate chips, for How you compare's heading: ["Single men", "Under 35", "Living with
 * parents"], ["Couples", "35–44"], or one chip for a group with no parts ("All U.S. households").
 */
export function groupChips(g: GroupView): string[] {
  const { band, person, type, who } = parts(g);
  if (!band && type === "all") return [capital(groupLabel(g))];
  return [who, band, person ? peersText.withParents : null]
    .filter((part): part is string => Boolean(part))
    .map(capital);
}

/** This year in the given IANA zone (the household's), or the browser's when there's none. */
export function yearIn(timeZone: string | null | undefined, now = new Date()) {
  return Number(
    new Intl.DateTimeFormat("en-US", {
      year: "numeric",
      timeZone: timeZone ?? undefined,
    }).format(now),
  );
}

/**
 * A survey's dollar month ("2026-11-01") as "November 2026". It's a plain date, so it's read and
 * formatted in UTC and never moves a month in a zone west of UTC.
 */
export function dollarMonthLabel(isoDate: string, locale?: string): string {
  const [year, month] = isoDate.split("-").map(Number);
  return new Intl.DateTimeFormat(locale, {
    month: "long",
    year: "numeric",
    timeZone: "UTC",
  }).format(Date.UTC(year, month - 1, 1));
}

/** A survey edition by name: "2025 Survey of Consumer Finances", "2025 SIPP". */
export const surveyLabel = (source?: string, year?: number): string =>
  `${year ?? ""} ${peersText.sources[source ?? ""] ?? source ?? ""}`.trim();

/** The survey the rank shares come from (the SCF), as named in the response's sources. */
export function rankShareSurvey(peers: PeersView | undefined): string | null {
  const scf = peers?.sources?.find((s) => s.source === "SCF");
  return scf ? surveyLabel(scf.source, scf.surveyYear) : null;
}

/** Two groups are the same comparison group. */
export const sameGroup = (a?: GroupView, b?: GroupView) =>
  a?.ageBand === b?.ageBand &&
  a?.householdType === b?.householdType &&
  a?.unit === b?.unit;

/**
 * A peer share for a rank key, if the server sent a usable one, with the group it was measured in:
 * the share's own when it widened past the household's group, else the view's.
 */
export function rankShareFor(
  peers: PeersView | undefined,
  rank: string | undefined,
): { share: string; group: GroupView } | undefined {
  const s = peers?.rankShares?.shares?.find((x) => x.rank === rank);
  const group = s?.group ?? peers?.rankShares?.group;
  return s && usableShare(s.share) && group
    ? { share: s.share, group }
    : undefined;
}

/**
 * The top step of each unit's curve, which the server's list can't show (it sends only the steps
 * the survey supports): 36 months (Gold), 100 years (the others). Matches the pipeline's
 * (tools/peer-data/peerdata/scf.py).
 */
const DEPTH_CAP = { months: 36, years: 100 };

/** A step of a depth or savings curve, chosen for the household's amount. */
type SavedStep = {
  share: string;
  group: GroupView;
  step: number;
  unit: "months" | "years";
  fewer: boolean;
};

/**
 * How rare the household's own amount is: the share holding `rank` with at least that many months
 * (Gold) or years (Diamond to Legend) saved. `step` is the household's whole number, at most the
 * cap, in the rank's own `unit`. `group` is the one that step was measured in. When no group
 * supports the step the highest supported one below it stands in, with its group and `fewer` set
 * ("fewer than 1 in N"). Undefined below the rank's lowest step: those shares count people with
 * more saved than you.
 */
export function depthFor(
  peers: PeersView | undefined,
  rank: string | undefined,
  saved: { value: number; unit: "months" | "years" },
): SavedStep | undefined {
  const unit = rank === "gold" ? "months" : "years";
  // A years rank held with under a year saved is measured in months, so it's below every step.
  if (saved.unit !== unit) return undefined;
  const depth = peers?.rankShares?.depth?.find((d) => d.rank === rank);
  return stepFor(depth, saved.value, unit);
}

/**
 * Of the households at `rank` or lower, how many have saved the household's amount, for one about to
 * fall to that rank: a Legend whose emergency fund slipped falls to Silver with 6 years saved.
 * `source` is the rank the amount was measured by. Steps are chosen like `depthFor`'s, and an amount
 * past the top step reads `fewer`, because the sentence is about your amount and not the step's.
 */
export function savingsFor(
  peers: PeersView | undefined,
  rank: string | undefined,
  saved: { value: number; unit: "months" | "years" },
  source: string | undefined,
): SavedStep | undefined {
  // The survey's months are of cash, Gold's measure. A years rank under one year reads in months
  // of investments, which is a different thing.
  if (saved.unit === "months" && source !== "gold") return undefined;
  const curve = peers?.rankShares?.savings?.find(
    (c) => c.rank === rank && c.unit === saved.unit,
  );
  const step = stepFor(curve, saved.value, saved.unit);
  return step && { ...step, fewer: step.fewer || saved.value > step.step };
}

/** The curve's step for an amount: its own, or the highest supported one below it (`fewer`). */
function stepFor(
  depth:
    | { group?: GroupView; steps?: components["schemas"]["DepthStepView"][] }
    | undefined,
  value: number,
  unit: "months" | "years",
): SavedStep | undefined {
  const steps = (depth?.steps ?? [])
    .filter((s) => s.value != null && usableShare(s.share))
    .sort((a, b) => a.value! - b.value!);
  if (!depth?.group || steps.length === 0) return undefined;
  const step = Math.min(value, DEPTH_CAP[unit]);
  const exact = steps.find((s) => s.value === step);
  const chosen = exact ?? [...steps].reverse().find((s) => s.value! <= step);
  if (!chosen) return undefined;
  return {
    share: chosen.share!,
    group: chosen.group ?? depth.group,
    step,
    unit,
    fewer: !exact,
  };
}

/**
 * A standing as a sentence: "No debt, like 30% of couples 35–44", "Less debt than about 80% of
 * couples 35–44", "More than about 72% of couples 35–44". The percent is the server's, never
 * capped here.
 */
export function standingText(
  s: PeerStandingView,
  subject: "debt" | "assets" | "ratio",
  group: GroupView,
): string {
  const t = peersText.standing;
  const percent = s.percent ?? 0;
  const who = groupLabel(group);
  if (s.kind === "none") {
    const none =
      subject === "debt"
        ? t.noDebt
        : subject === "assets"
          ? t.noAssets
          : t.noRatio;
    return `${none}, ${t.likePercent(percent, who)}`;
  }
  const lead =
    s.kind === "less"
      ? subject === "debt"
        ? t.lessDebt
        : subject === "assets"
          ? t.lessAssets
          : t.lessRatio
      : subject === "debt"
        ? t.moreDebt
        : subject === "ratio"
          ? t.moreRatio
          : t.more;
  return `${lead} ${t.aboutPercent(percent, who)}`;
}

/** The element id of a Reports section; Reports sets it and Home's link scrolls to it. */
export const reportSectionId = (key: string) => `report-section-${key}`;

/**
 * The Reports tab that holds each section. A copy of `features/reports/tabs.ts` (lib can't import
 * a feature); keep the two in step.
 */
const TAB_OF_SECTION: Record<string, string> = {
  income_spending: "cash_flow",
  spending: "spending",
  income: "income",
  cash_flow: "cash_flow",
  net_worth: "net_worth",
  compare: "compare",
  debt: "net_worth",
  assets: "net_worth",
};

/** The link to a Reports section: its tab, then the section, which scrolls there once loaded. */
export const reportsSectionHref = (key: string) =>
  `/reports?tab=${TAB_OF_SECTION[key] ?? "cash_flow"}#${reportSectionId(key)}`;
