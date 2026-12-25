import { Link } from "react-router";
import { PeerTrack } from "@/components/PeerTrack";
import { badge } from "@/components/styles";
import type { SectionKey } from "@/features/reports/layout";
import type { RankLine as RankLineView } from "@/features/reports/api";
import { CompareHero } from "@/features/reports/CompareHero";
import { PeerSectionCard } from "@/features/reports/PeerSectionCard";
import {
  formatRatio,
  goToSection,
  ordinal,
  wholeMoney,
  sectionId,
  showsMedian,
  trackPosition,
} from "@/features/reports/peer-figures";
import type { SectionFrame } from "@/features/reports/SectionCard";
import { text } from "@/features/reports/text";
import { formatMoney } from "@/lib/money";
import {
  dollarMonthLabel,
  groupChip,
  groupLabel,
  rarityAmount,
  sharePercent,
  shareFor,
  standing,
  standingText,
  surveyLabel,
  usableShare,
  usePeers,
  type PeersView,
  type PercentileCardView,
} from "@/lib/peers";
import { peersText } from "@/lib/peers-text";
import { rankName } from "@/lib/plan-text";
import { useRanks, type RanksView } from "@/lib/ranks";

/**
 * One scorecard tile: what it compares, its big number (a figure or a percentile), the comparison
 * in words, the survey, and where it leads.
 */
type Row = {
  key: string;
  label: string;
  /** The tile's big number: "Gold", "77th", "$3,410", "18%", "Yes". */
  headline: string;
  /** Beside the big number, smaller: "percentile", "/mo", "of income". */
  unit?: string;
  words: string;
  /** A short difference beside the words, like "13% less" for spending against the average. */
  chip?: { text: string; good: boolean };
  survey: string;
  /** The section the row scrolls to, or the Ranks page for the rank. */
  to: SectionKey | "/ranks";
  /** 5C's track, for the rows that place the household on a percentile. */
  track?: { position: number; median: boolean };
};

const t = text.compare;

const capital = (s: string) => s.replace(/^./, (c) => c.toUpperCase());

/** Net worth or income: its percentile as the big number, on the track with the median marked. */
function percentileRow(
  key: string,
  label: string,
  view: PercentileCardView,
  to: SectionKey,
): Row {
  const p = view.percentile ?? 0;
  const s = standing(p);
  return {
    key,
    label,
    headline: ordinal(Math.min(Math.max(p, 1), 99)),
    unit: t.percentileUnit,
    words: t.percentile(s.kind, s.percent, groupLabel(view.group ?? {})),
    survey: view.source ?? "",
    to,
    track: { position: p, median: showsMedian(view.median) },
  };
}

/**
 * The tiles that can be computed, in the spec's order: Rank, Net worth, Income after tax, Compared
 * spending, Total debt, Debt-to-income, Debt payments, Saved last year, then the savings rows. A
 * tile with no figure is left out, never shown empty.
 */
function scorecardRows(
  peers: PeersView,
  ranks: RanksView | undefined,
  currency: string,
): Row[] {
  const rows: Row[] = [];
  const held = ranks?.rank;
  const share = shareFor(peers, held);
  const rankGroup = peers.rankShares?.group;
  if (held && share && rankGroup) {
    const name = rankName(held, ranks?.ladder ?? []);
    rows.push({
      key: "rank",
      label: t.rows.rank,
      headline: name,
      words: capital(
        peersText.rarity(rarityAmount(share), groupLabel(rankGroup), name),
      ),
      survey: "SCF",
      to: "/ranks",
    });
  }
  if (peers.netWorth?.percentile != null)
    rows.push(
      percentileRow("netWorth", t.rows.netWorth, peers.netWorth, "net_worth"),
    );
  if (peers.income?.percentile != null)
    rows.push(
      percentileRow("income", t.rows.income, peers.income, "income_spending"),
    );
  const spending = peers.spending;
  if (spending?.comparedMine && spending.comparedAverage) {
    // The difference is between the amounts as shown, so it matches what the tile says.
    const mine = Math.round(Number(spending.comparedMine));
    const average = Math.round(Number(spending.comparedAverage));
    const diff =
      average > 0 ? Math.round(((mine - average) / average) * 100) : 0;
    rows.push({
      key: "spending",
      label: t.rows.spending,
      headline: formatMoney(spending.comparedMine, currency),
      unit: t.perMonth,
      words: t.average(formatMoney(spending.comparedAverage, currency)),
      chip:
        diff !== 0
          ? { text: t.difference(Math.abs(diff), diff < 0), good: diff < 0 }
          : undefined,
      survey: spending.source ?? "CE",
      to: "spending",
    });
  }
  const debts = peers.debts;
  const debtGroup = debts?.group;
  if (debtGroup && debts.totalStanding)
    rows.push({
      key: "totalDebt",
      label: t.rows.totalDebt,
      headline: wholeMoney(debts.total, currency),
      words: standingText(debts.totalStanding, "debt", debtGroup),
      survey: "SCF",
      to: "debt",
      track: {
        position: trackPosition(debts.totalStanding),
        median: showsMedian(debts.totalStanding.median),
      },
    });
  const ratios = debtGroup ? debts?.ratios : undefined;
  if (debtGroup && ratios?.debtToIncomePercent)
    rows.push({
      key: "debtToIncome",
      label: t.rows.debtToIncome,
      headline: formatRatio(ratios.debtToIncomePercent),
      unit: t.ofIncome,
      words: ratios.debtToIncome
        ? standingText(ratios.debtToIncome, "ratio", debtGroup)
        : "",
      survey: "SCF",
      to: "debt",
    });
  if (debtGroup && ratios?.paymentToIncomePercent)
    rows.push({
      key: "payments",
      label: t.rows.payments,
      headline: formatRatio(ratios.paymentToIncomePercent),
      unit: t.ofIncome,
      words: usableShare(ratios.over40Share)
        ? t.over40Words(sharePercent(ratios.over40Share), groupLabel(debtGroup))
        : "",
      survey: "SCF",
      to: "debt",
    });
  const saved = peers.saved;
  if (saved?.group && saved.spentLess != null)
    rows.push({
      key: "saved",
      label: t.rows.saved,
      headline: saved.spentLess ? t.yes : t.no,
      words: usableShare(saved.share)
        ? t.savedWords(
            saved.spentLess,
            sharePercent(saved.share),
            groupLabel(saved.group),
          )
        : t.savedNoShareWords,
      survey: "SCF",
      to: "income_spending",
    });
  const assets = peers.assets;
  const assetGroup = assets?.group;
  for (const row of assetGroup ? (assets?.rows ?? []) : []) {
    if (!row.standing || !assetGroup) continue;
    const words = standingText(row.standing, "assets", assetGroup);
    rows.push({
      key: `asset-${row.item}`,
      label: text.assets.items[row.item ?? ""] ?? row.item ?? "",
      headline: wholeMoney(row.mine, currency),
      words: row.ownersOnly ? `${words} ${text.assets.owners}` : words,
      survey: "SCF",
      to: "assets",
      track: {
        position: trackPosition(row.standing),
        median: showsMedian(row.standing.median),
      },
    });
  }
  return rows;
}

/** The latest month any survey's dollars were adjusted to, as "November 2026". */
function dollarMonth(peers: PeersView): string | null {
  const months = (peers.sources ?? []).flatMap((s) =>
    s.dollarMonth ? [s.dollarMonth] : [],
  );
  const latest = months.sort().at(-1);
  return latest ? dollarMonthLabel(latest) : null;
}

/** Where each row leads, for the visually hidden "go to …" at the end of its link. */
const destinations: Record<Row["to"], string> = {
  "/ranks": t.ranksPage,
  compare: text.compare.title,
  debt: text.debt.title,
  assets: text.assets.title,
  cash_flow: text.cashFlow.title,
  spending: text.spending.title,
  income_spending: text.incomeSpending.title,
  net_worth: text.netWorth.title,
};

function RowContent({ row, link }: { row: Row; link: boolean }) {
  const rank = row.key === "rank";
  return (
    <>
      <span className="flex items-baseline justify-between gap-3">
        <span data-row-label className="text-sm font-medium text-ink/70">
          {row.label}
        </span>
        <span aria-hidden className="text-[11px] font-medium text-ink/50">
          {row.survey}
        </span>
      </span>{" "}
      <span className="flex items-baseline gap-1.5">
        <span
          className={`text-[1.75rem] leading-tight font-semibold tracking-tight tabular-nums ${rank ? "text-accent" : ""}`}
        >
          {row.headline}
        </span>
        {row.unit && <span className="text-sm text-ink/70">{row.unit}</span>}
      </span>{" "}
      {row.track && (
        <PeerTrack
          position={row.track.position}
          median={row.track.median}
          className="w-full"
        />
      )}
      {(row.words || row.chip) && (
        <span className="flex flex-wrap items-center gap-x-2 gap-y-1 text-sm text-ink/80">
          {row.words && <span>{row.words}</span>}
          {row.chip && (
            <span
              className={`${badge} ${row.chip.good ? "border-gain/30 text-gain" : "border-warn/40 text-warn"}`}
            >
              {row.chip.text}
            </span>
          )}
        </span>
      )}
      <span className="sr-only">
        {" "}
        {row.survey}
        {link && `, ${t.goTo(destinations[row.to])}`}
      </span>
    </>
  );
}

const tileBase = "flex h-full flex-col gap-2 p-4 sm:p-5";
const tileClass = (rank: boolean) =>
  `${tileBase} ${rank ? "bg-accent-tint" : "bg-card"}`;
const linkTileClass = (rank: boolean) =>
  `${tileClass(rank)} ${rank ? "hover:bg-accent-track" : "hover:bg-ink/[0.03]"} focus-visible:relative focus-visible:z-10 focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-accent`;

/**
 * The How you compare scorecard: one row per comparison that can be computed, each in words (and
 * on 5C's track where it's a percentile), each leading to its section, or to Ranks for the rank.
 * It ends with the surveys behind it. Canada shows 5C's one line instead.
 */
export function CompareSection({
  frame,
  onGoTo = (key) => goToSection(sectionId(key)),
  currency = "USD",
  rankLine,
}: {
  frame?: SectionFrame;
  /** The report's rank line; the hero leads the card with it, whatever the peers load does. */
  rankLine?: RankLineView;
  /** Goes to a tile's section; the page switches to its tab first. Scrolls on this page alone. */
  onGoTo?: (section: SectionKey) => void;
  currency?: string;
}) {
  const peers = usePeers();
  const ranks = useRanks();
  const data = peers.data;
  const group = data?.requested;
  const subtitle =
    data && !data.usOnly && group ? t.subtitle(groupChip(group)) : undefined;
  return (
    <PeerSectionCard title={t.title} subtitle={subtitle} frame={frame}>
      {rankLine && <CompareHero line={rankLine} />}
      {peers.isPending ? (
        <p className="text-sm text-ink/70">{t.loading}</p>
      ) : !data ? (
        <p role="alert" className="text-sm text-warn">
          {t.loadFailed}
        </p>
      ) : data.usOnly ? (
        <p className="text-[15px] text-ink/70">{peersText.usOnly}</p>
      ) : (
        <Scorecard
          peers={data}
          ranks={ranks.data}
          currency={currency}
          onGoTo={onGoTo}
        />
      )}
    </PeerSectionCard>
  );
}

function Scorecard({
  peers,
  ranks,
  currency,
  onGoTo,
}: {
  peers: PeersView;
  ranks: RanksView | undefined;
  currency: string;
  onGoTo: (section: SectionKey) => void;
}) {
  const rows = scorecardRows(peers, ranks, currency);
  // Flows (income, spending, saving) need 3 complete months; balances compare from the start. The
  // server sends no flows then, while dollar balances still compare.
  const comparesDollars =
    peers.netWorth != null ||
    peers.debts?.group != null ||
    peers.assets?.group != null;
  // With nothing else to compare either, too little history is still the reason, so the line
  // shows rather than "Nothing to compare yet".
  const fewMonths =
    (comparesDollars || rows.length === 0) &&
    !peers.income &&
    !peers.spending &&
    !peers.saved;
  const surveys = (peers.sources ?? []).map((s) =>
    surveyLabel(s.source, s.surveyYear),
  );
  const month = dollarMonth(peers);
  return (
    <div className="flex flex-col gap-4">
      {fewMonths && <p className="text-sm text-ink/70">{t.fewMonths}</p>}
      {rows.length === 0 ? (
        !fewMonths && <p className="text-sm text-ink/70">{t.empty}</p>
      ) : (
        <ul
          aria-label={t.rowsLabel}
          className="grid gap-px overflow-hidden rounded-xl border border-line bg-line @xl:grid-cols-2 @4xl:grid-cols-3 @7xl:grid-cols-4"
        >
          {rows.map((row) => (
            <li key={row.key} className="bg-card">
              {row.to === "/ranks" ? (
                <Link to="/ranks" className={linkTileClass(true)}>
                  <RowContent row={row} link />
                </Link>
              ) : (
                <a
                  href={`#${sectionId(row.to)}`}
                  onClick={(e) => {
                    e.preventDefault();
                    onGoTo(row.to as SectionKey);
                  }}
                  className={linkTileClass(row.key === "rank")}
                >
                  <RowContent row={row} link />
                </a>
              )}
            </li>
          ))}
        </ul>
      )}
      <div className="flex flex-wrap items-center gap-x-4 gap-y-1 border-t border-line pt-3 text-xs text-ink/70">
        {rows.some((r) => r.track) && (
          <span className="flex items-center gap-3">
            <span className="flex items-center gap-1.5">
              <span
                aria-hidden
                className="size-2.5 rounded-full border-2 border-accent bg-accent"
              />
              {t.keyYou}
            </span>
            <span className="flex items-center gap-1.5">
              <span aria-hidden className="h-3 w-0.5 bg-ink/60" />
              {t.keyMedian}
            </span>
          </span>
        )}
        <span>{t.when}</span>
        {surveys.length > 0 && (
          <details className="open:basis-full">
            <summary className="cursor-pointer list-none underline decoration-ink/30 underline-offset-2 hover:text-ink focus-visible:rounded focus-visible:outline-2 focus-visible:outline-accent">
              {t.sourcesToggle}
            </summary>
            <p className="mt-1">
              {t.sources(
                [surveys.join(", "), month && t.dollars(month)]
                  .filter(Boolean)
                  .join(" · "),
              )}
            </p>
          </details>
        )}
      </div>
    </div>
  );
}
