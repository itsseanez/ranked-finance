import { PeerCaption } from "@/components/PeerCaption";
import {
  ordinal,
  showsMedian,
  wholeMoney,
} from "@/features/reports/peer-figures";
import { StatTile, TileGrid, TileStrip } from "@/features/reports/PeerVisuals";
import { PeerPart, type PeerContext } from "@/features/reports/PeerPart";
import { text } from "@/features/reports/text";
import type { ReportParams } from "@/features/reports/url-state";
import { formatMoney } from "@/lib/money";
import { percentileStrip } from "@/lib/peer-strip";
import {
  groupLabel,
  sameGroup,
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

/**
 * Income after tax against households like this one (5C's CPS percentile, moved into context),
 * then whether the household spent less than it brought in, beside the share of the group that did
 * (SCF). Each names its group; the caption says the window.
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
        const { saved } = peers;
        // A card without a percentile makes no claim, so it's left out.
        const percentile = peers.income?.percentile;
        const income = percentile != null ? peers.income : undefined;
        if (!income && !saved)
          // With nothing else that flows either, too little history is the reason.
          return peers.spending ? null : (
            <p className="text-sm text-ink/70">{text.compare.fewMonths}</p>
          );
        const caption = "text-xs text-ink/70";
        // One caption when both lines describe the same group and months.
        const oneCaption =
          income &&
          saved &&
          sameGroup(income.group, saved.group) &&
          income.monthsUsed === saved.monthsUsed;
        return (
          <div className="flex flex-col gap-3">
            <TileGrid columns={income && saved?.spentLess != null ? 2 : 1}>
              {income && percentile != null && (
                <StatTile
                  label={t.incomeLabel}
                  headline={ordinal(Math.min(Math.max(percentile, 1), 99))}
                  unit={text.compare.percentileUnit}
                >
                  <TileStrip
                    strip={percentileStrip(percentile, income, (raw) =>
                      wholeMoney(raw, currency),
                    )}
                  />
                  <p className="text-sm text-ink/80">
                    {incomeWords(income, percentile)}
                  </p>
                  {showsMedian(income.median) && (
                    <p className="text-sm text-ink/70">
                      {text.peerPart.typicalYearly(
                        formatMoney(income.median, currency),
                      )}
                    </p>
                  )}
                  {/* Each tile names its own group when the two differ (CPS has person-level
                      groups, the SCF only households). */}
                  {!oneCaption && (
                    <PeerCaption
                      kind="flows"
                      group={income.group ?? {}}
                      monthsUsed={income.monthsUsed}
                      className={caption}
                    />
                  )}
                </StatTile>
              )}
              {saved && saved.spentLess != null && (
                <StatTile
                  label={t.savedLabel}
                  headline={
                    saved.spentLess ? text.compare.yes : text.compare.no
                  }
                >
                  <p className="text-sm text-ink/80">
                    {usableShare(saved.share)
                      ? t.saved(
                          saved.spentLess,
                          sharePercent(saved.share),
                          groupLabel(saved.group ?? {}),
                        )
                      : t.savedNoShare(saved.spentLess)}
                  </p>
                  {!oneCaption && (
                    <PeerCaption
                      kind="flows"
                      group={saved.group ?? {}}
                      monthsUsed={saved.monthsUsed}
                      className={caption}
                    />
                  )}
                </StatTile>
              )}
            </TileGrid>
            {oneCaption && income && (
              <PeerCaption
                kind="flows"
                group={income.group ?? {}}
                monthsUsed={income.monthsUsed}
                className={caption}
              />
            )}
          </div>
        );
      }}
    </PeerPart>
  );
}
