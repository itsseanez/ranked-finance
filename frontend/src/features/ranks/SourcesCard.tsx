import { card } from "@/components/styles";
import { text } from "@/features/ranks/text";
import {
  dollarMonthLabel,
  groupLabel,
  rankShareSurvey,
  surveyLabel,
  type GroupView,
  type PeersView,
} from "@/lib/peers";

/** The latest dollar month any source was adjusted to ("2026-11-01"), or null. */
function dollarMonth(peers: PeersView): string | null {
  const months = (peers.sources ?? []).flatMap((s) =>
    s.dollarMonth ? [s.dollarMonth] : [],
  );
  return months.sort().at(-1) ?? null;
}

/**
 * "Where these numbers come from": which survey edition feeds each number, the dollar month, the
 * group used (and any fallback, named), and for couples the joint-accounts note.
 */
export function SourcesCard({ peers }: { peers: PeersView }) {
  const rankSurvey = rankShareSurvey(peers);
  const from: [string, string | null][] = [
    [text.sources.fromWhat.rankShares, rankSurvey],
    [
      text.sources.fromWhat.netWorth,
      peers.netWorth
        ? surveyLabel(peers.netWorth.source, peers.netWorth.surveyYear)
        : null,
    ],
    [
      text.sources.fromWhat.income,
      peers.income
        ? surveyLabel(peers.income.source, peers.income.surveyYear)
        : null,
    ],
  ];
  const month = dollarMonth(peers);
  const main = peers.rankShares?.group ?? peers.requested;
  const fellBack: [string, GroupView | undefined][] = [
    [text.sources.fellBackWhat.rankShares, peers.rankShares?.group],
    [text.sources.fellBackWhat.netWorth, peers.netWorth?.group],
    [text.sources.fellBackWhat.income, peers.income?.group],
  ];
  const couple = peers.requested?.householdType === "couple";
  return (
    <section aria-labelledby="peer-sources" className={`${card} p-6`}>
      <h2 id="peer-sources" className="text-sm font-semibold text-ink/70">
        {text.sources.heading}
      </h2>
      <div className="mt-2 space-y-2 text-sm">
        {from.map(([what, survey]) =>
          survey ? <p key={what}>{text.sources.from(what, survey)}</p> : null,
        )}
        {month && <p>{text.sources.adjusted(dollarMonthLabel(month))}</p>}
        {main && <p>{text.sources.group(groupLabel(main))}</p>}
        {fellBack.map(([what, group]) =>
          group?.fellBack ? (
            <p key={what}>{text.sources.fellBack(what, groupLabel(group))}</p>
          ) : null,
        )}
        {couple && <p>{text.sources.joint}</p>}
      </div>
    </section>
  );
}
