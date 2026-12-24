import { card } from "@/components/styles";
import { text } from "@/features/ranks/text";
import { formatMoney } from "@/lib/money";
import {
  groupLabel,
  standing,
  surveyLabel,
  type PercentileCardView,
} from "@/lib/peers";

/**
 * One "where you stand" card: the household's percentile on a track, with the group's median
 * marked. Both markers are named in text under the track, and a visually hidden table holds the
 * same figures for screen readers.
 */
export function PercentileCard({
  id,
  title,
  what,
  view,
  notes = [],
}: {
  id: string;
  title: string;
  /** The measure inside a sentence: "net worth". */
  what: string;
  view: PercentileCardView;
  /** Notes under the card's figures, like what income means here. */
  notes?: string[];
}) {
  const p = view.percentile ?? 0;
  const s = standing(p);
  const group = groupLabel(view.group ?? {});
  const median = formatMoney(view.median ?? "0", view.currency ?? "USD");
  const survey = surveyLabel(view.source, view.surveyYear);
  // The marker never sits on the very edge, so its ring stays inside the card.
  const position = Math.min(Math.max(p, 1), 99);
  // Near an end, the "You" label lines up with the marker's edge instead of overflowing the card.
  const edge =
    position < 8
      ? "-translate-x-2"
      : position > 92
        ? "-translate-x-[calc(100%-0.5rem)]"
        : "-translate-x-1/2";
  return (
    <section aria-labelledby={id} className={`${card} p-6`}>
      <div className="flex flex-wrap items-baseline justify-between gap-2">
        <h2 id={id} className="text-base font-semibold">
          {title}
        </h2>
        <p className="text-base font-semibold">{text.cards.percentile(p)}</p>
      </div>
      <div
        aria-hidden
        className="relative mt-4 h-5 text-xs font-semibold text-accent"
      >
        <span
          className={`absolute whitespace-nowrap ${edge}`}
          style={{ left: `${position}%` }}
        >
          {text.cards.you}
        </span>
      </div>
      <div aria-hidden className="relative mb-2 h-4">
        <div className="absolute inset-x-0 top-1/2 h-1.5 -translate-y-1/2 rounded-full bg-accent-track" />
        <div className="absolute top-0 left-1/2 h-4 w-0.5 -translate-x-1/2 bg-ink/60" />
        <div
          className="absolute top-1/2 size-5 -translate-x-1/2 -translate-y-1/2 rounded-full border-2 border-accent bg-card p-0.5"
          style={{ left: `${position}%` }}
        >
          <div className="size-full rounded-full bg-accent" />
        </div>
      </div>
      <div aria-hidden className="relative mb-3 h-4 text-xs text-ink/70">
        <span className="absolute left-1/2 -translate-x-1/2 whitespace-nowrap">
          {text.cards.medianMark}
        </span>
      </div>
      <p className="max-w-prose text-[15px]">
        {text.cards.standing(what, s.kind, s.percent, group)}
      </p>
      <p className="mt-1 text-sm text-ink/70">
        {text.cards.detail(median, survey)}
      </p>
      {notes.length > 0 && (
        <div className="mt-4 space-y-1 border-t border-line pt-3 text-xs text-ink/70">
          {notes.map((note) => (
            <p key={note}>{note}</p>
          ))}
        </div>
      )}
      {/* The wrapper is the hidden 1px box: a table ignores sr-only's width and would widen the page. */}
      <div className="sr-only">
        <table>
          <caption>{text.cards.tableCaption(title)}</caption>
          <thead>
            <tr>
              <th scope="col">{text.cards.columns.percentile}</th>
              <th scope="col">{text.cards.columns.median}</th>
              <th scope="col">{text.cards.columns.survey}</th>
              <th scope="col">{text.cards.columns.group}</th>
            </tr>
          </thead>
          <tbody>
            <tr>
              <td>{text.cards.percentile(p)}</td>
              <td>{median}</td>
              <td>{survey}</td>
              <td>{group}</td>
            </tr>
          </tbody>
        </table>
      </div>
    </section>
  );
}
