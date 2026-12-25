import type { RankLine as RankLineView } from "@/features/reports/api";
import { compareGroups } from "@/features/reports/compare-rows";
import { CompareGroups } from "@/features/reports/CompareGroups";
import { CompareHero } from "@/features/reports/CompareHero";
import type { SectionKey } from "@/features/reports/layout";
import { PeerSectionCard } from "@/features/reports/PeerSectionCard";
import { goToSection, sectionId } from "@/features/reports/peer-figures";
import type { SectionFrame } from "@/features/reports/SectionCard";
import { text } from "@/features/reports/text";
import {
  dollarMonthLabel,
  groupChip,
  surveyLabel,
  usePeers,
  type PeersView,
} from "@/lib/peers";
import { peersText } from "@/lib/peers-text";

const t = text.compare;

/** The latest month any survey's dollars were adjusted to, as "November 2026". */
function dollarMonth(peers: PeersView): string | null {
  const months = (peers.sources ?? []).flatMap((s) =>
    s.dollarMonth ? [s.dollarMonth] : [],
  );
  const latest = months.sort().at(-1);
  return latest ? dollarMonthLabel(latest) : null;
}

/**
 * How you compare: the rank hero first (from the report, so it shows whatever the peers load
 * does), then the comparisons in grouped one-line rows, then the surveys behind them. Canada shows
 * 5C's one line instead of the rows (spec, Decided).
 */
export function CompareSection({
  frame,
  onGoTo = (key) => goToSection(sectionId(key)),
  currency = "USD",
  rankLine,
}: {
  frame?: SectionFrame;
  /** Goes to a row's section; the page switches to its tab first. Scrolls on this page alone. */
  onGoTo?: (section: SectionKey) => void;
  currency?: string;
  /** The report's rank line; the hero leads the card with it, whatever the peers load does. */
  rankLine?: RankLineView;
}) {
  const peers = usePeers();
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
        <Comparisons peers={data} currency={currency} onGoTo={onGoTo} />
      )}
    </PeerSectionCard>
  );
}

function Comparisons({
  peers,
  currency,
  onGoTo,
}: {
  peers: PeersView;
  currency: string;
  onGoTo: (section: SectionKey) => void;
}) {
  const groups = compareGroups(peers, currency);
  const rows = groups.flatMap((g) => g.rows);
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
        <CompareGroups groups={groups} onGoTo={onGoTo} />
      )}
      <div className="flex flex-wrap items-center gap-x-4 gap-y-1 border-t border-line pt-3 text-xs text-ink/70">
        {rows.some((r) => r.visual?.kind === "strip") && (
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
          <span>
            {t.sources(
              [surveys.join(", "), month && t.dollars(month)]
                .filter(Boolean)
                .join(" · "),
            )}
          </span>
        )}
      </div>
    </div>
  );
}
