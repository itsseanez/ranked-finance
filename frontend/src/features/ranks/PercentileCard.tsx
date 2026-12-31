import { Figures } from "@/components/Figures";
import { PeerTrack } from "@/components/PeerTrack";
import { card } from "@/components/styles";
import { text } from "@/features/ranks/text";
import { formatMoney, wholeMoney } from "@/lib/money";
import { percentileStrip } from "@/lib/peer-strip";
import { peersText } from "@/lib/peers-text";
import {
  groupLabel,
  standing,
  surveyLabel,
  type PercentileCardView,
} from "@/lib/peers";

/**
 * One "where you stand" card: the household's percentile on the shared peer strip ("You $X" over
 * the dot, the group's 10th, median, and 90th under it), as on Reports and Home. The strip's
 * figures are in words for screen readers, and a visually hidden table holds the same figures.
 */
export function PercentileCard({
  id,
  title,
  what,
  view,
  notes = [],
  className = "",
}: {
  id: string;
  title: string;
  /** The measure inside a sentence: "net worth". */
  what: string;
  view: PercentileCardView;
  /** Notes under the card's figures, like what income means here. */
  notes?: string[];
  className?: string;
}) {
  const p = view.percentile ?? 0;
  const s = standing(p);
  const group = groupLabel(view.group ?? {});
  const median = formatMoney(view.median ?? "0", view.currency ?? "USD");
  const survey = surveyLabel(view.source, view.surveyYear);
  const currency = view.currency ?? "USD";
  // Whole dollars on the strip, as on Reports and Home.
  const strip = percentileStrip(p, view, (raw) => wholeMoney(raw, currency));
  return (
    <section
      aria-labelledby={id}
      className={`${card} flex flex-col p-6 ${className}`}
    >
      <div className="flex flex-wrap items-center justify-between gap-2">
        <h2 id={id} className="text-base font-semibold">
          {title}
        </h2>
        <p className="inline-flex items-center rounded-full border border-line bg-ink/[0.03] px-2.5 py-0.5 text-xs font-semibold whitespace-nowrap tabular-nums">
          {text.cards.percentile(p)}
        </p>
      </div>
      <div className="mt-4 mb-3">
        <PeerTrack
          position={strip.position}
          labels={{ you: peersText.strip.you(strip.youAmount) }}
          ticks={strip.ticks}
          curve={strip.curve}
        />
        <span className="sr-only">{strip.figures}</span>
      </div>
      <p className="max-w-prose text-[15px] leading-relaxed">
        <Figures text={text.cards.standing(what, s.kind, s.percent, group)} />
      </p>
      <p className="mt-1.5 text-sm text-ink/70 tabular-nums">
        <Figures text={text.cards.detail(median, survey)} />
      </p>
      {notes.length > 0 && (
        <div className="mt-auto pt-4">
          <div className="space-y-1 border-t border-line pt-3 text-xs leading-relaxed text-ink/70">
            {notes.map((note) => (
              <p key={note}>{note}</p>
            ))}
          </div>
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
