import { PeerCaption } from "@/components/PeerCaption";
import { ordinal } from "@/features/reports/peer-figures";
import { TileGrid, TileStrip } from "@/features/reports/PeerVisuals";
import { PeerPart, type PeerContext } from "@/features/reports/PeerPart";
import { text } from "@/features/reports/text";
import type { ReportParams } from "@/features/reports/url-state";
import { wholeMoney } from "@/lib/money";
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
              {/* Wide: the percentile and its sentence on the left, the strip beside them. The
                  strip carries the median, so there's no separate "Typical" line. */}
              <div className="@container bg-card">
                <div className="grid gap-4 p-4 sm:p-5 @2xl:grid-cols-[minmax(0,18rem)_minmax(0,1fr)] @2xl:items-center @2xl:gap-10">
                  <div className="flex flex-col gap-2">
                    <span className="text-sm font-medium text-ink/70">
                      {text.compare.rows.netWorth}
                    </span>
                    <span className="flex items-baseline gap-1.5">
                      <span className="text-[1.75rem] leading-tight font-semibold tracking-tight tabular-nums">
                        {ordinal(Math.min(Math.max(percentile, 1), 99))}
                      </span>
                      <span className="text-sm text-ink/70">
                        {text.compare.percentileUnit}
                      </span>
                    </span>
                    <p className="text-sm text-ink/80">
                      {text.netWorthPeers.line(
                        s.kind,
                        s.percent,
                        groupLabel(group),
                        card.source ?? "SIPP",
                      )}
                    </p>
                  </div>
                  <TileStrip
                    strip={percentileStrip(percentile, card, (raw) =>
                      wholeMoney(raw, currency),
                    )}
                  />
                </div>
              </div>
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
