import type { SectionKey } from "@/features/reports/layout";
import {
  formatRatio,
  ordinal,
  trackPosition,
} from "@/features/reports/peer-figures";
import { text } from "@/features/reports/text";
import { formatMoney, wholeMoney } from "@/lib/money";
import {
  figureStrip,
  markTick,
  markValue,
  percentileStrip,
  type PercentilePoints,
  type Strip,
} from "@/lib/peer-strip";
import { peersText } from "@/lib/peers-text";
import {
  groupLabel,
  sharePercent,
  standing,
  standingText,
  usableShare,
  type PeerStandingView,
  type PeersView,
  type PercentileCardView,
} from "@/lib/peers";

export type CompareGroupKey = "wealth" | "income_spending" | "debt";
/** Green good, red bad, grey around the middle of the group (the maintainer's rule, Dec 24, 2026). */
export type Tone = "good" | "bad" | "neutral";
/** Every row with a visual draws the shared peer strip (peer cut points spec). */
export type Visual = { kind: "strip" } & Strip;
export type CompareRow = {
  key: string;
  label: string;
  visual: Visual | null;
  /** The verdict's top line: "68th", "12% less", "Less than 61%", "Yes", "None". */
  value: string;
  /** Under it: "percentile", "than the average", "of the group", "like 40% of them". */
  words: string;
  tone: Tone;
  /**
   * The figures behind the visual, in words, since the visual is hidden from screen readers:
   * "You $12,000; median $40,000; 10th $0, 90th $180,000". Empty when the verdict says it.
   */
  figures: string;
  /** The full sentence, shown when the row opens. */
  detail: string;
  survey: string;
  to: SectionKey;
};
export type CompareGroup = { key: CompareGroupKey; rows: CompareRow[] };

const t = text.compare;
const v = t.verdict;

/** Higher is better (percentiles, assets): 60 and up is good, 40 and down is bad. */
const higherTone = (position: number): Tone =>
  position >= 60 ? "good" : position <= 40 ? "bad" : "neutral";
/** Lower is better (debt and the ratios): the same bands, the other way round. */
const lowerTone = (position: number): Tone =>
  position <= 40 ? "good" : position >= 60 ? "bad" : "neutral";

/** A strip as a row's visual, with its figures in words. */
function asRow(strip: Strip | null): {
  visual: Visual | null;
  figures: string;
} {
  return strip
    ? { visual: { kind: "strip", ...strip }, figures: strip.figures }
    : { visual: null, figures: "" };
}

/** A standing's verdict for a less/more comparison: "Less than 61%", "of the group". */
function standingVerdict(s: PeerStandingView): {
  value: string;
  words: string;
} {
  const percent = s.percent ?? 0;
  if (s.kind === "none") return { value: v.none, words: v.like(percent) };
  return {
    value: s.kind === "less" ? v.less(percent) : v.more(percent),
    words: v.ofGroup,
  };
}

/** A percentile row's strip: your amount and the group's 10th, median, and 90th. */
function strip(
  position: number,
  points: PercentilePoints,
  format: (raw: string) => string,
) {
  return asRow(percentileStrip(position, points, format));
}

function percentileRow(
  key: string,
  label: string,
  view: PercentileCardView,
  to: SectionKey,
  currency: string,
): CompareRow {
  const p = view.percentile ?? 0;
  const s = standing(p);
  return {
    key,
    label,
    ...strip(p, view, (raw) => wholeMoney(raw, view.currency ?? currency)),
    value: ordinal(Math.min(Math.max(p, 1), 99)),
    words: v.percentile,
    tone: higherTone(p),
    detail: t.percentile(s.kind, s.percent, groupLabel(view.group ?? {})),
    survey: view.source ?? "",
    to,
  };
}

/**
 * The payments strip with its 40% mark, when the server has the figure (`over40Position`; debt-to-
 * income passes none and is never marked): on a curve row where 40% falls on its axis; on a line
 * row where the server says 40% falls among the group.
 */
export function paymentsStrip(strip: Strip, over40Position?: number): Strip {
  const mark = peersText.strip.over40;
  if (over40Position == null) return strip;
  return strip.curve
    ? markValue(strip, 40, mark.amount, mark.caption)
    : markTick(strip, over40Position, mark.amount, mark.caption);
}

/**
 * A debt ratio row: your ratio on the group's strip when there's a standing; with no standing,
 * just the ratio "of income".
 */
function ratioRow(
  key: string,
  label: string,
  percent: string,
  s: PeerStandingView | undefined,
  detail: string,
  over40Position?: number,
): CompareRow {
  const base = { key, label, detail, survey: "SCF", to: "debt" as const };
  if (!s)
    return {
      ...base,
      visual: null,
      figures: "",
      value: formatRatio(percent),
      words: t.ofIncome,
      tone: "neutral",
    };
  return {
    ...base,
    ...standingVerdict(s),
    ...asRow(
      paymentsStrip(
        percentileStrip(trackPosition(s), { ...s, mine: percent }, formatRatio),
        over40Position,
      ),
    ),
    tone: lowerTone(trackPosition(s)),
  };
}

function wealthRows(peers: PeersView, currency: string): CompareRow[] {
  const rows: CompareRow[] = [];
  if (peers.netWorth?.percentile != null)
    rows.push(
      percentileRow(
        "netWorth",
        t.rows.netWorth,
        peers.netWorth,
        "net_worth",
        currency,
      ),
    );
  const group = peers.assets?.group;
  for (const item of group ? (peers.assets?.rows ?? []) : []) {
    const s = item.standing;
    if (!s || !group) continue;
    const position = trackPosition(s);
    const sentence = standingText(s, "assets", group);
    rows.push({
      key: `asset-${item.item}`,
      label: text.assets.items[item.item ?? ""] ?? item.item ?? "",
      ...strip(position, { ...s, mine: item.mine }, (raw) =>
        wholeMoney(raw, currency),
      ),
      ...(s.kind === "none"
        ? { value: v.none, words: v.like(s.percent ?? 0) }
        : { value: ordinal(position), words: v.percentile }),
      tone: higherTone(position),
      detail: item.ownersOnly ? `${sentence} ${text.assets.owners}` : sentence,
      survey: "SCF",
      to: "assets",
    });
  }
  return rows;
}

function flowRows(peers: PeersView, currency: string): CompareRow[] {
  const rows: CompareRow[] = [];
  if (peers.income?.percentile != null)
    rows.push(
      percentileRow(
        "income",
        t.rows.income,
        peers.income,
        "income_spending",
        currency,
      ),
    );
  const spending = peers.spending;
  if (spending?.comparedMine && spending.comparedAverage) {
    // The difference is between the amounts as shown, so it matches what the row says.
    const mine = Math.round(Number(spending.comparedMine));
    const average = Math.round(Number(spending.comparedAverage));
    const diff =
      average > 0 ? Math.round(((mine - average) / average) * 100) : 0;
    const money = (n: number) => formatMoney(String(n), currency);
    rows.push({
      key: "spending",
      label: t.rows.spending,
      ...asRow(
        figureStrip(
          spending.comparedMine,
          spending.comparedAverage,
          "average",
          (raw) => formatMoney(raw, currency),
        ),
      ),
      value: diff === 0 ? v.same : t.difference(Math.abs(diff), diff < 0),
      words: v.thanAverage,
      tone: diff < 0 ? "good" : diff > 0 ? "bad" : "neutral",
      detail: t.spendingDetail(money(mine), money(average)),
      survey: spending.source ?? "CE",
      to: "spending",
    });
  }
  const saved = peers.saved;
  if (saved?.group && saved.spentLess != null)
    rows.push({
      key: "saved",
      label: t.rows.saved,
      visual: null,
      figures: "",
      value: saved.spentLess ? t.yes : t.no,
      words: usableShare(saved.share) ? v.share(sharePercent(saved.share)) : "",
      tone: saved.spentLess ? "good" : "bad",
      detail: usableShare(saved.share)
        ? t.savedWords(
            saved.spentLess,
            sharePercent(saved.share),
            groupLabel(saved.group),
          )
        : t.savedNoShareWords,
      survey: "SCF",
      to: "income_spending",
    });
  return rows;
}

function debtRows(peers: PeersView, currency: string): CompareRow[] {
  const rows: CompareRow[] = [];
  const debts = peers.debts;
  const group = debts?.group;
  if (!group) return rows;
  const total = debts.totalStanding;
  if (total)
    rows.push({
      key: "totalDebt",
      label: t.rows.totalDebt,
      ...strip(
        trackPosition(total),
        { ...total, mine: debts.total ?? "0" },
        (raw) => wholeMoney(raw, currency),
      ),
      ...standingVerdict(total),
      tone: lowerTone(trackPosition(total)),
      detail: standingText(total, "debt", group),
      survey: "SCF",
      to: "debt",
    });
  const ratios = debts.ratios;
  if (ratios?.debtToIncomePercent)
    rows.push(
      ratioRow(
        "debtToIncome",
        t.rows.debtToIncome,
        ratios.debtToIncomePercent,
        ratios.debtToIncome,
        ratios.debtToIncome
          ? standingText(ratios.debtToIncome, "ratio", group)
          : "",
      ),
    );
  if (ratios?.paymentToIncomePercent)
    rows.push(
      ratioRow(
        "payments",
        t.rows.payments,
        ratios.paymentToIncomePercent,
        ratios.paymentToIncome,
        [
          ratios.paymentToIncome &&
            standingText(ratios.paymentToIncome, "ratio", group),
          usableShare(ratios.over40Share) &&
            t.over40Words(sharePercent(ratios.over40Share), groupLabel(group)),
        ]
          .filter(Boolean)
          .join(". "),
        ratios.over40Position,
      ),
    );
  return rows;
}

/**
 * How you compare as groups of one-line rows: Wealth, Income & spending, Debt, each only when it
 * has a row. A row shows only when its figure exists (spec, Non-goals).
 */
export function compareGroups(
  peers: PeersView,
  currency: string,
): CompareGroup[] {
  const groups: CompareGroup[] = [
    { key: "wealth", rows: wealthRows(peers, currency) },
    { key: "income_spending", rows: flowRows(peers, currency) },
    { key: "debt", rows: debtRows(peers, currency) },
  ];
  return groups.filter((g) => g.rows.length > 0);
}
