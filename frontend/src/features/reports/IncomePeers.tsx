import { Figures } from "@/components/Figures";
import { PeerCaption } from "@/components/PeerCaption";
import { ordinal } from "@/features/reports/peer-figures";
import {
  PercentileTile,
  StatTile,
  TileGrid,
} from "@/features/reports/PeerVisuals";
import { PeerPart, type PeerContext } from "@/features/reports/PeerPart";
import { text } from "@/features/reports/text";
import type { ReportParams } from "@/features/reports/url-state";
import { wholeMoney } from "@/lib/money";
import { percentileStrip } from "@/lib/peer-strip";
import {
  groupLabel,
  sharePercent,
  standing,
  usableShare,
  type PeersView,
  type PercentileCardView,
} from "@/lib/peers";

const t = text.incomePeers;

/** "Higher than about 52% of couples 35–44 (CPS)": the tile's label already says what. */
function incomeWords(income: PercentileCardView, percentile: number): string {
  const s = standing(percentile);
  return t.income(
    s.kind,
    s.percent,
    groupLabel(income.group ?? {}),
    income.source ?? "CPS",
  );
}

const caption = "text-xs text-ink/70";

/** Too little history is the reason when no flow comparison shows at all. */
const fewMonths = (
  <p className="text-sm text-ink/70">{text.compare.fewMonths}</p>
);

/**
 * Income after tax against households like this one (5C's CPS percentile, moved into context), on
 * the Income tab. It names its group, and the caption says the window. Whether the household spent
 * less than it brought in sits on Cash flow (`SavedPeers`).
 */
export function IncomePeers({
  params,
  context,
  currency,
}: {
  params: ReportParams;
  context?: PeerContext;
  currency: string;
}) {
  return (
    <PeerPart params={params} context={context}>
      {(peers: PeersView) => {
        if (currency !== "USD") return null;
        const income = peers.income;
        const percentile = income?.percentile;
        // A card without a percentile makes no claim, so it's left out.
        if (income == null || percentile == null)
          return peers.spending || peers.saved?.spentLess != null
            ? null
            : fewMonths;
        return (
          <TileGrid columns={1}>
            <PercentileTile
              label={t.incomeLabel}
              headline={ordinal(Math.min(Math.max(percentile, 1), 99))}
              unit={text.compare.percentileUnit}
              strip={percentileStrip(percentile, income, (raw) =>
                wholeMoney(raw, currency),
              )}
            >
              <p className="text-sm text-ink/80">
                <Figures text={incomeWords(income, percentile)} />
              </p>
              <PeerCaption
                kind="flows"
                group={income.group ?? {}}
                monthsUsed={income.monthsUsed}
                className={caption}
              />
            </PercentileTile>
          </TileGrid>
        );
      }}
    </PeerPart>
  );
}

/**
 * Whether the household spent less than it brought in over the last 12 months, beside the share of
 * households like it that did (SCF), under Income and spending on the Cash flow tab.
 */
export function SavedPeers({
  params,
  context,
  currency,
}: {
  params: ReportParams;
  context?: PeerContext;
  currency: string;
}) {
  return (
    <PeerPart params={params} context={context}>
      {(peers: PeersView) => {
        if (currency !== "USD") return null;
        const saved = peers.saved;
        if (saved?.spentLess == null)
          return peers.income?.percentile != null || peers.spending
            ? null
            : fewMonths;
        return (
          <TileGrid columns={1}>
            <StatTile
              label={t.savedLabel}
              headline={saved.spentLess ? text.compare.yes : text.compare.no}
            >
              <p className="text-sm text-ink/80">
                <Figures
                  text={
                    usableShare(saved.share)
                      ? t.saved(
                          saved.spentLess,
                          sharePercent(saved.share),
                          groupLabel(saved.group ?? {}),
                        )
                      : t.savedNoShare(saved.spentLess)
                  }
                />
              </p>
              <PeerCaption
                kind="flows"
                group={saved.group ?? {}}
                monthsUsed={saved.monthsUsed}
                className={caption}
              />
            </StatTile>
          </TileGrid>
        );
      }}
    </PeerPart>
  );
}
