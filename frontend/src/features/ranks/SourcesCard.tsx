import { card } from "@/components/styles";
import { text } from "@/features/ranks/text";
import {
  dollarMonthLabel,
  groupLabel,
  type GroupView,
  type PeersView,
} from "@/lib/peers";
import { peersText } from "@/lib/peers-text";

const list = new Intl.ListFormat(undefined, {
  style: "long",
  type: "conjunction",
});

/** The latest dollar month any source was adjusted to ("2026-11-01"), or null. */
function dollarMonth(peers: PeersView): string | null {
  const months = (peers.sources ?? []).flatMap((s) =>
    s.dollarMonth ? [s.dollarMonth] : [],
  );
  return months.sort().at(-1) ?? null;
}

/**
 * "Where these numbers come from": the surveys and their editions, the dollar month, the group
 * used (and any fallback, named), what income means here, and for couples the joint-accounts note.
 */
export function SourcesCard({ peers }: { peers: PeersView }) {
  const surveys = (peers.sources ?? []).map((s) =>
    text.sources.survey(
      s.surveyYear ?? 0,
      peersText.sources[s.source ?? ""] ?? s.source ?? "",
    ),
  );
  const month = dollarMonth(peers);
  const main = peers.rankShares?.group ?? peers.requested;
  const fellBack: [string, GroupView | undefined][] = [
    [text.sources.fellBackWhat.rankShares, peers.rankShares?.group],
    [text.sources.fellBackWhat.netWorth, peers.netWorth?.group],
    [text.sources.fellBackWhat.income, peers.income?.group],
  ];
  const months = peers.income?.monthsUsed;
  const couple = peers.requested?.householdType === "couple";
  return (
    <section aria-labelledby="peer-sources" className={`${card} p-6`}>
      <h2 id="peer-sources" className="text-sm font-semibold text-ink/70">
        {text.sources.heading}
      </h2>
      <div className="mt-2 space-y-2 text-sm">
        {surveys.length > 0 && (
          <p>
            {text.sources.based(list.format(surveys))}
            {month && <> {text.sources.adjusted(dollarMonthLabel(month))}</>}
          </p>
        )}
        {main && <p>{text.sources.group(groupLabel(main))}</p>}
        {fellBack.map(([what, group]) =>
          group?.fellBack ? (
            <p key={what}>{text.sources.fellBack(what, groupLabel(group))}</p>
          ) : null,
        )}
        {peers.income && (
          <p>
            {text.sources.income}
            {months != null && months < 12 && (
              <> {text.sources.months(months)}</>
            )}
          </p>
        )}
        {couple && <p>{text.sources.joint}</p>}
      </div>
    </section>
  );
}
