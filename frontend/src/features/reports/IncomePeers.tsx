import { PeerCaption } from "@/components/PeerCaption";
import { PeerFigure } from "@/features/reports/PeerFigure";
import { PeerPart, type PeerContext } from "@/features/reports/PeerPart";
import { text } from "@/features/reports/text";
import type { ReportParams } from "@/features/reports/url-state";
import { formatMoney } from "@/lib/money";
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

/** "Income after tax: higher than about 52% of couples 35–44 (CPS)". */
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
          <div className="flex flex-col gap-4">
            {income && percentile != null && (
              <div className="flex flex-col gap-1.5">
                <PeerFigure
                  percentile={percentile}
                  median={income.median}
                  words={incomeWords(income, percentile)}
                  typical={(m) =>
                    text.peerPart.typicalYearly(formatMoney(m, currency))
                  }
                />
                {!oneCaption && (
                  <PeerCaption
                    kind="flows"
                    group={income.group ?? {}}
                    monthsUsed={income.monthsUsed}
                    className={caption}
                  />
                )}
              </div>
            )}
            {saved && saved.spentLess != null && (
              <div className="flex flex-col gap-1.5">
                <p className="text-[15px]">
                  {usableShare(saved.share)
                    ? t.saved(
                        saved.spentLess,
                        sharePercent(saved.share),
                        groupLabel(saved.group ?? {}),
                      )
                    : t.savedNoShare(saved.spentLess)}
                </p>
                <PeerCaption
                  kind="flows"
                  group={saved.group ?? {}}
                  monthsUsed={saved.monthsUsed}
                  className={caption}
                />
              </div>
            )}
          </div>
        );
      }}
    </PeerPart>
  );
}
