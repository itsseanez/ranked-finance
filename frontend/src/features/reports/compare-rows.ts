import type { SectionKey } from "@/features/reports/layout";
import {
  formatRatio,
  ordinal,
  showsMedian,
  trackPosition,
  wholeMoney,
} from "@/features/reports/peer-figures";
import { text } from "@/features/reports/text";
import { formatMoney } from "@/lib/money";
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
export type Visual =
  | {
      kind: "strip";
      position: number;
      median: boolean;
      /** Read on the strip, when known: over your dot ("$20,000") and under the median tick. */
      youAmount?: string;
      medianAmount?: string;
    }
  | {
      kind: "bars";
      /** Formatted: "$3,410", "$12,000", "18%". */
      mine: string;
      theirs: string;
      theirsLabel: "average" | "median";
      /** 0–100, each a share of the larger of the two, so both sit on one scale. */
      mineWidth: number;
      theirsWidth: number;
    };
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
   * "You $12,000, median $40,000", or "You $12,000" with no median. Empty when the verdict says it.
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

/** You against the group on one scale; nothing to draw when both are zero. */
function bars(
  mine: number,
  theirs: number,
  format: (n: number) => string,
  theirsLabel: "average" | "median",
): Visual | null {
  const max = Math.max(mine, theirs);
  if (!(max > 0)) return null;
  return {
    kind: "bars",
    mine: format(mine),
    theirs: format(theirs),
    theirsLabel,
    mineWidth: Math.round((100 * mine) / max),
    theirsWidth: Math.round((100 * theirs) / max),
  };
}

/**
 * Your figure against the group's (`theirs`, when there is one): the bars, and the same figures
 * in words.
 */
function compared(
  mine: number,
  theirs: string | undefined,
  format: (n: number) => string,
  theirsLabel: "average" | "median",
): { visual: Visual | null; figures: string } {
  const visual =
    theirs != null ? bars(mine, Number(theirs), format, theirsLabel) : null;
  return {
    visual,
    figures:
      visual?.kind === "bars"
        ? t.figures(
            visual.mine,
            text.compare.bars[theirsLabel].toLowerCase(),
            visual.theirs,
          )
        : t.figures(format(mine)),
  };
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

/**
 * A percentile strip with the amounts it can name: the median when it's worth marking (never $0)
 * and your own amount when the peers data has it. The figures say the same in words.
 */
function strip(
  position: number,
  medianRaw: string | undefined,
  mineRaw: string | undefined,
  currency: string,
): { visual: Visual; figures: string } {
  const median = showsMedian(medianRaw);
  const youAmount = mineRaw != null ? wholeMoney(mineRaw, currency) : undefined;
  const medianAmount = median ? wholeMoney(medianRaw, currency) : undefined;
  return {
    visual: { kind: "strip", position, median, youAmount, medianAmount },
    figures: youAmount
      ? medianAmount
        ? t.figures(youAmount, t.bars.median.toLowerCase(), medianAmount)
        : t.figures(youAmount)
      : medianAmount
        ? t.medianFigure(medianAmount)
        : "",
  };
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
    ...strip(p, view.median, undefined, view.currency ?? currency),
    value: ordinal(Math.min(Math.max(p, 1), 99)),
    words: v.percentile,
    tone: higherTone(p),
    detail: t.percentile(s.kind, s.percent, groupLabel(view.group ?? {})),
    survey: view.source ?? "",
    to,
  };
}

/**
 * A debt ratio row: you vs the group's median when there's a standing with one; with no standing,
 * just the ratio "of income".
 */
function ratioRow(
  key: string,
  label: string,
  percent: string,
  s: PeerStandingView | undefined,
  detail: string,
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
    ...compared(
      Number(percent),
      s.median,
      (n) => formatRatio(String(n)),
      "median",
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
      ...strip(position, s.median, item.mine, currency),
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
      ...compared(
        Number(spending.comparedMine),
        spending.comparedAverage,
        (n) => formatMoney(n.toFixed(2), currency),
        "average",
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
      ...compared(
        Number(debts.total ?? 0),
        total.median,
        (n) => wholeMoney(String(n), currency),
        "median",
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
