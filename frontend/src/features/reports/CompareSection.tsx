import { useId } from "react";
import { card } from "@/components/styles";
import type { RankLine as RankLineView } from "@/features/reports/api";
import { compareGroups } from "@/features/reports/compare-rows";
import { CompareGroups } from "@/features/reports/CompareGroups";
import { CompareHero } from "@/features/reports/CompareHero";
import type { SectionKey } from "@/features/reports/layout";
import { goToSection, sectionId } from "@/features/reports/peer-figures";
import type { SectionFrame } from "@/features/reports/SectionCard";
import { text } from "@/features/reports/text";
import {
  dollarMonthLabel,
  groupChips,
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

/** A line on its own card, for the states with no rows (loading, failed, Canada, too new). */
const lineCard = `${card} px-5 py-4 text-sm text-ink/70`;

/**
 * How you compare: a heading with the group, then separate cards (the maintainer's call, Dec 24,
 * 2026): the rank first (from the report, so it shows whatever the peers load
 * does), then the comparisons in grouped one-line rows, then the surveys behind them. Canada shows
 * 5C's one line instead of the rows (spec, Decided).
 */
export function CompareSection({
  onGoTo = (key) => goToSection(sectionId(key)),
  currency = "USD",
  rankLine,
}: {
  /** Accepted like every section's frame; How you compare has no view to control. */
  frame?: SectionFrame;
  /** Goes to a row's section; the page switches to its tab first. Scrolls on this page alone. */
  onGoTo?: (section: SectionKey) => void;
  currency?: string;
  /** The report's rank line; the hero leads the card with it, whatever the peers load does. */
  rankLine?: RankLineView;
}) {
  const peers = usePeers();
  const headingId = useId();
  const data = peers.data;
  const group = data?.requested;
  const chips = data && !data.usOnly && group ? groupChips(group) : [];
  return (
    <section
      aria-labelledby={headingId}
      className="flex min-w-0 flex-col gap-4"
    >
      <div className="flex flex-col gap-2.5">
        <h2 id={headingId} className="text-lg font-semibold">
          {t.title}
        </h2>
        {/* The group as chips (like the How you compare mockup), then what's compared. */}
        {chips.length > 0 && (
          <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
            <div className="flex flex-wrap items-center gap-2">
              <span className="text-sm text-ink/70">{t.comparedWith}</span>
              <ul
                aria-label={t.comparedWith}
                className="flex flex-wrap gap-1.5"
              >
                {chips.map((chip) => (
                  <li
                    key={chip}
                    className="inline-flex h-8 items-center rounded-full border border-line bg-card px-3 text-sm font-medium"
                  >
                    {chip}
                  </li>
                ))}
              </ul>
            </div>
            <span className="text-sm text-ink/60 sm:ml-auto">{t.scope}</span>
          </div>
        )}
      </div>
      {rankLine && <CompareHero line={rankLine} />}
      {peers.isPending ? (
        <p className={lineCard}>{t.loading}</p>
      ) : !data ? (
        <p role="alert" className={`${card} px-5 py-4 text-sm text-warn`}>
          {t.loadFailed}
        </p>
      ) : data.usOnly ? (
        <p className={lineCard}>{peersText.usOnly}</p>
      ) : (
        <Comparisons peers={data} currency={currency} onGoTo={onGoTo} />
      )}
    </section>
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
      {fewMonths && <p className={lineCard}>{t.fewMonths}</p>}
      {rows.length === 0 ? (
        !fewMonths && <p className={lineCard}>{t.empty}</p>
      ) : (
        <CompareGroups groups={groups} onGoTo={onGoTo} />
      )}
      {/* The surveys under the cards, visible without a click (spec, Anti-goals). */}
      <div className="flex flex-wrap items-center gap-x-4 gap-y-1 px-1 text-xs text-ink/70">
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
