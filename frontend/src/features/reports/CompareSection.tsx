import { Link } from "react-router";
import { PeerTrack } from "@/components/PeerTrack";
import type { SectionKey } from "@/features/reports/layout";
import { PeerSectionCard } from "@/features/reports/PeerSectionCard";
import {
  formatRatio,
  goToSection,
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

/** One scorecard row: what it compares, in words, from which survey, and where it leads. */
type Row = {
  key: string;
  label: string;
  words: string;
  survey: string;
  /** The section the row scrolls to, or the Ranks page for the rank. */
  to: SectionKey | "/ranks";
  /** 5C's track, for the rows that place the household on a percentile. */
  track?: { position: number; median: boolean };
};

const t = text.compare;

/** Net worth or income on the track: its percentile, with the median marked unless it's $0. */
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
    words: t.percentile(s.kind, s.percent, groupLabel(view.group ?? {})),
    survey: view.source ?? "",
    to,
    track: { position: p, median: showsMedian(view.median) },
  };
}

/**
 * The rows that can be computed, in the spec's order: Rank, Net worth, Income after tax, Compared
 * spending, Total debt, Debt-to-income, Debt payments, Saved last year, then the savings rows. A
 * row with no figure is left out, never shown empty.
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
  if (held && share && rankGroup)
    rows.push({
      key: "rank",
      label: t.rows.rank,
      words: peersText.rarityLine(
        rankName(held, ranks?.ladder ?? []),
        peersText.rarity(
          rarityAmount(share),
          groupLabel(rankGroup),
          rankName(held, ranks?.ladder ?? []),
        ),
      ),
      survey: "SCF",
      to: "/ranks",
    });
  if (peers.netWorth?.percentile != null)
    rows.push(
      percentileRow("netWorth", t.rows.netWorth, peers.netWorth, "net_worth"),
    );
  if (peers.income?.percentile != null)
    rows.push(
      percentileRow("income", t.rows.income, peers.income, "income_spending"),
    );
  const spending = peers.spending;
  if (spending?.comparedMine && spending.comparedAverage)
    rows.push({
      key: "spending",
      label: t.rows.spending,
      words: t.spending(
        formatMoney(spending.comparedMine, currency),
        formatMoney(spending.comparedAverage, currency),
      ),
      survey: spending.source ?? "CE",
      to: "spending",
    });
  const debts = peers.debts;
  const debtGroup = debts?.group;
  if (debtGroup && debts.totalStanding)
    rows.push({
      key: "totalDebt",
      label: t.rows.totalDebt,
      words: standingText(debts.totalStanding, "debt", debtGroup),
      survey: "SCF",
      to: "debt",
    });
  const ratios = debtGroup ? debts?.ratios : undefined;
  if (debtGroup && ratios?.debtToIncomePercent) {
    const percent = formatRatio(ratios.debtToIncomePercent);
    rows.push({
      key: "debtToIncome",
      label: t.rows.debtToIncome,
      words: ratios.debtToIncome
        ? t.ratio(
            percent,
            standingText(ratios.debtToIncome, "ratio", debtGroup),
          )
        : t.payments(percent, null),
      survey: "SCF",
      to: "debt",
    });
  }
  if (debtGroup && ratios?.paymentToIncomePercent)
    rows.push({
      key: "payments",
      label: t.rows.payments,
      words: t.payments(
        formatRatio(ratios.paymentToIncomePercent),
        usableShare(ratios.over40Share)
          ? t.over40(sharePercent(ratios.over40Share), groupLabel(debtGroup))
          : null,
      ),
      survey: "SCF",
      to: "debt",
    });
  const saved = peers.saved;
  if (saved?.group && saved.spentLess != null)
    rows.push({
      key: "saved",
      label: t.rows.saved,
      words: usableShare(saved.share)
        ? t.saved(
            saved.spentLess,
            sharePercent(saved.share),
            groupLabel(saved.group),
          )
        : t.savedNoShare(saved.spentLess),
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
  return (
    <>
      <span data-row-label className="font-medium">
        {row.label}
      </span>{" "}
      <span className="flex min-w-0 flex-col gap-1.5 sm:flex-row sm:items-center sm:gap-4">
        {row.track && (
          <PeerTrack
            position={row.track.position}
            median={row.track.median}
            className="w-full shrink-0 sm:w-36"
          />
        )}
        <span className="min-w-0">{row.words}</span>
      </span>{" "}
      <span className="text-xs font-medium text-ink/70 sm:text-right">
        {row.survey}
      </span>
      {link && (
        <span className="sr-only">, {t.goTo(destinations[row.to])}</span>
      )}
    </>
  );
}

const rowClass =
  "grid gap-x-4 gap-y-1 py-3 text-[15px] sm:grid-cols-[11rem_1fr_3rem] sm:items-center";
const linkClass = `${rowClass} -mx-2 rounded-xl px-2 hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-offset-0 focus-visible:outline-accent`;

/**
 * The How you compare scorecard: one row per comparison that can be computed, each in words (and
 * on 5C's track where it's a percentile), each leading to its section, or to Ranks for the rank.
 * It ends with the surveys behind it. Canada shows 5C's one line instead.
 */
export function CompareSection({
  frame,
  shown,
  currency = "USD",
}: {
  frame?: SectionFrame;
  /** The sections on the page: a row whose section is hidden doesn't link. All when omitted. */
  shown?: SectionKey[];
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
          shown={shown}
        />
      )}
    </PeerSectionCard>
  );
}

function Scorecard({
  peers,
  ranks,
  currency,
  shown,
}: {
  peers: PeersView;
  ranks: RanksView | undefined;
  currency: string;
  shown?: SectionKey[];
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
  const links = (to: Row["to"]) =>
    to === "/ranks" || shown == null || shown.includes(to);
  return (
    <div className="flex flex-col gap-4">
      {fewMonths && <p className="text-sm text-ink/70">{t.fewMonths}</p>}
      {rows.length === 0 ? (
        !fewMonths && <p className="text-sm text-ink/70">{t.empty}</p>
      ) : (
        <ul
          aria-label={t.rowsLabel}
          className="flex flex-col divide-y divide-line"
        >
          {rows.map((row) => (
            <li key={row.key}>
              {row.to === "/ranks" ? (
                <Link to="/ranks" className={linkClass}>
                  <RowContent row={row} link />
                </Link>
              ) : links(row.to) ? (
                <a
                  href={`#${sectionId(row.to)}`}
                  onClick={(e) => {
                    e.preventDefault();
                    goToSection(sectionId(row.to));
                  }}
                  className={linkClass}
                >
                  <RowContent row={row} link />
                </a>
              ) : (
                <div className={rowClass}>
                  <RowContent row={row} link={false} />
                </div>
              )}
            </li>
          ))}
        </ul>
      )}
      <div className="space-y-1 border-t border-line pt-3 text-xs text-ink/70">
        <p>{t.when}</p>
        {rows.some((r) => r.track) && <p>{t.trackKey}</p>}
        {surveys.length > 0 && (
          <p>
            {t.sources(
              [surveys.join(", "), month && t.dollars(month)]
                .filter(Boolean)
                .join(" · "),
            )}
          </p>
        )}
      </div>
    </div>
  );
}
