import { PeerCaption } from "@/components/PeerCaption";
import { PeerFigure } from "@/features/reports/PeerFigure";
import { PeerPart, type PeerContext } from "@/features/reports/PeerPart";
import { text } from "@/features/reports/text";
import type { ReportParams } from "@/features/reports/url-state";
import { formatMoney } from "@/lib/money";
import { groupLabel, standing, type PeersView } from "@/lib/peers";

/**
 * Net worth today against households like this one: 5C's percentile (SIPP) with its median marker.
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
        if (currency !== "USD" || !card) return null;
        const group = card.group ?? {};
        const s = standing(card.percentile ?? 0);
        return (
          <div className="flex flex-col gap-3">
            <PeerFigure
              percentile={card.percentile ?? 0}
              median={card.median}
              words={text.netWorthPeers.line(
                s.kind,
                s.percent,
                groupLabel(group),
                card.source ?? "SIPP",
              )}
              typical={(m) => text.peerPart.typical(formatMoney(m, currency))}
            />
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
