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
export function SourcesCard({
  peers,
  className = "",
}: {
  peers: PeersView;
  className?: string;
}) {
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
  // The dollar month, the group, any fallback named, and for couples the joint-accounts note.
  const notes = [
    ...(month ? [text.sources.adjusted(dollarMonthLabel(month))] : []),
    ...(main ? [text.sources.group(groupLabel(main))] : []),
    ...fellBack.flatMap(([what, group]) =>
      group?.fellBack ? [text.sources.fellBack(what, groupLabel(group))] : [],
    ),
    ...(couple ? [text.sources.joint] : []),
  ];
  return (
    <section
      aria-labelledby="peer-sources"
      className={`${card} @container p-6 ${className}`}
    >
      <h2 id="peer-sources" className="text-sm font-semibold text-ink/70">
        {text.sources.heading}
      </h2>
      <div
        className={`mt-3.5 grid gap-4 ${
          notes.length > 0
            ? "@min-[36rem]:grid-cols-[minmax(0,2fr)_minmax(0,3fr)] @min-[36rem]:items-start @min-[36rem]:gap-6"
            : ""
        }`}
      >
        <dl
          aria-label={text.sources.fromLabel}
          className="grid grid-cols-[auto_1fr] gap-x-4 gap-y-2 text-sm"
        >
          {from.map(([what, survey]) =>
            survey ? (
              <div key={what} className="contents">
                <dt className="text-ink/70">{what}</dt>
                <dd className="font-medium">{survey}</dd>
              </div>
            ) : null,
          )}
        </dl>
        {notes.length > 0 && (
          <div className="max-w-prose space-y-1.5 border-t border-line pt-3 text-xs leading-relaxed text-ink/70 @min-[36rem]:border-t-0 @min-[36rem]:border-l @min-[36rem]:pt-0 @min-[36rem]:pl-6">
            {notes.map((note) => (
              <p key={note}>{note}</p>
            ))}
          </div>
        )}
      </div>
    </section>
  );
}
