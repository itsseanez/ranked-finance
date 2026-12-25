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
import { groupLabel, standing, type PeersView } from "@/lib/peers";

/**
 * Net worth today against households like this one: 5C's percentile (SIPP) on the shared
 * strip, with the group's 10th, median, and 90th.
 * No card or another home currency leaves the part out.
 */
export function NetWorthPeers({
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
        const card = peers.netWorth;
        // No percentile is no claim, so the part is left out.
        const percentile = card?.percentile;
        if (currency !== "USD" || !card || percentile == null) return null;
        const group = card.group ?? {};
        const s = standing(percentile);
        return (
          <div className="flex flex-col gap-3">
            <TileGrid columns={1}>
              <StatTile
                label={text.compare.rows.netWorth}
                headline={ordinal(Math.min(Math.max(percentile, 1), 99))}
                unit={text.compare.percentileUnit}
              >
                <TileStrip
                  strip={percentileStrip(percentile, card, (raw) =>
                    wholeMoney(raw, currency),
                  )}
                  className="w-full max-w-xl"
                />
                <p className="text-sm text-ink/80">
                  {text.netWorthPeers.line(
                    s.kind,
                    s.percent,
                    groupLabel(group),
                    card.source ?? "SIPP",
                  )}
                </p>
                {showsMedian(card.median) && (
                  <p className="text-sm text-ink/70">
                    {text.peerPart.typical(formatMoney(card.median, currency))}
                  </p>
                )}
              </StatTile>
            </TileGrid>
            <PeerCaption
              kind="today"
              group={group}
              className="text-xs text-ink/70"
            />
          </div>
        );
      }}
    </PeerPart>
  );
}
