import { Fragment, useId } from "react";
import { PeerGroupChips } from "@/components/PeerGroupChips";
import { card } from "@/components/styles";
import type { RankLine as RankLineView } from "@/features/reports/api";
import { cardElementId } from "@/features/reports/cards";
import { CardSlot } from "@/features/reports/CardSlot";
import { compareGroups } from "@/features/reports/compare-rows";
import { CompareGroupCard } from "@/features/reports/CompareGroupCard";
import { CompareHero } from "@/features/reports/CompareHero";
import type { SectionKey } from "@/features/reports/layout";
import { goToSection, sectionId } from "@/features/reports/peer-figures";
import type { SectionFrame } from "@/features/reports/SectionCard";
import { text } from "@/features/reports/text";
import { defaultCards, shownKeys, type CardState } from "@/lib/card-layouts";
import {
  dollarMonthLabel,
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
 * How you compare: a heading with the group, then separate cards in the order `cards` gives (the
 * rank first by default; the maintainer's call, Dec 24, 2026), then the surveys behind them. The
 * rank comes from the report, so it shows whatever the peers load does. Canada shows 5C's one line
 * instead of the comparisons (spec, Decided).
 */
export function CompareSection({
  onGoTo = (key) => goToSection(sectionId(key)),
  currency = "USD",
  rankLine,
  cards = defaultCards("reports.compare"),
}: {
  /** Accepted like every section's frame; How you compare has no view to control. */
  frame?: SectionFrame;
  /** Goes to a row's section; the page switches to its tab first. Scrolls on this page alone. */
  onGoTo?: (section: SectionKey) => void;
  currency?: string;
  /** The report's rank line, for the rank card. */
  rankLine?: RankLineView;
  /** The cards in order; hidden ones are left out. */
  cards?: CardState[];
}) {
  const peers = usePeers();
  const headingId = useId();
  const data = peers.data;
  const group = data?.requested;
  const chips = Boolean(data && !data.usOnly && group);
  const shown = shownKeys(cards);
  const comparisons = shown.filter((key) => key !== "rank");
  const groups =
    data && !data.usOnly
      ? compareGroups(data, currency).filter((g) => comparisons.includes(g.key))
      : [];
  return (
    <section
      aria-labelledby={headingId}
      className="flex min-w-0 flex-col gap-4"
    >
      <div className="flex flex-col gap-2.5">
        <h2 id={headingId} className="text-lg font-semibold">
          {t.title}
        </h2>
        {group && chips && <PeerGroupChips group={group} end={t.scope} />}
      </div>
      {shown.map((key) => {
        const comparison = groups.find((g) => g.key === key);
        return (
          <Fragment key={key}>
            {/* What stands in for the comparisons, or qualifies them, leads the first one. */}
            {key === comparisons[0] && (
              <ComparisonsLine
                failed={!data && !peers.isPending}
                peers={data}
                hasRows={groups.length > 0}
                comparesFlows={comparisons.includes("income_spending")}
              />
            )}
            <CardSlot id={cardElementId("compare", key)}>
              {key === "rank"
                ? rankLine && <CompareHero line={rankLine} />
                : comparison && (
                    <CompareGroupCard group={comparison} onGoTo={onGoTo} />
                  )}
            </CardSlot>
          </Fragment>
        );
      })}
      {data && !data.usOnly && <Surveys peers={data} />}
    </section>
  );
}

/** The one line for loading, a failure, Canada, too little history, or nothing to compare. */
function ComparisonsLine({
  failed,
  peers,
  hasRows,
  comparesFlows,
}: {
  failed: boolean;
  peers: PeersView | undefined;
  /** Whether any comparison on the page has a row. */
  hasRows: boolean;
  /** Whether the income and spending comparison is on the page. */
  comparesFlows: boolean;
}) {
  if (failed)
    return (
      <p role="alert" className={`${card} px-5 py-4 text-sm text-warn`}>
        {t.loadFailed}
      </p>
    );
  if (!peers) return <p className={lineCard}>{t.loading}</p>;
  if (peers.usOnly) return <p className={lineCard}>{peersText.usOnly}</p>;
  // Flows (income, spending, saving) need 3 complete months; balances compare from the start. The
  // server sends no flows then, while dollar balances still compare.
  const comparesDollars =
    peers.netWorth != null ||
    peers.debts?.group != null ||
    peers.assets?.group != null;
  // With nothing else to compare either, too little history is still the reason, so the line
  // shows rather than "Nothing to compare yet".
  const fewMonths =
    ((comparesDollars && comparesFlows) || !hasRows) &&
    !peers.income &&
    !peers.spending &&
    !peers.saved;
  if (fewMonths) return <p className={lineCard}>{t.fewMonths}</p>;
  return hasRows ? null : <p className={lineCard}>{t.empty}</p>;
}

/** The surveys under the cards, visible without a click (spec, Anti-goals). */
function Surveys({ peers }: { peers: PeersView }) {
  const surveys = (peers.sources ?? []).map((s) =>
    surveyLabel(s.source, s.surveyYear),
  );
  const month = dollarMonth(peers);
  return (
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
  );
}
