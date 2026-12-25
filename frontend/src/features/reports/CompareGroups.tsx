import { ChevronDown } from "lucide-react";
import { useId, useState } from "react";
import { PeerTrack } from "@/components/PeerTrack";
import { card } from "@/components/styles";
import type {
  CompareGroup,
  CompareRow,
  Tone,
  Visual,
} from "@/features/reports/compare-rows";
import type { SectionKey } from "@/features/reports/layout";
import { sectionId } from "@/features/reports/peer-figures";
import { text } from "@/features/reports/text";
import { peersText } from "@/lib/peers-text";

const t = text.compare;

/** The section title a row's link names: "See Net worth →". */
const sectionTitles: Record<SectionKey, string> = {
  compare: t.title,
  debt: text.debt.title,
  assets: text.assets.title,
  cash_flow: text.cashFlow.title,
  spending: text.spending.title,
  income_spending: text.incomeSpending.title,
  net_worth: text.netWorth.title,
};

/** Verdict colors: always with words beside them. */
const toneClass: Record<Tone, string> = {
  good: "text-gain",
  bad: "text-debt",
  neutral: "text-ink/70",
};

function Bars({ visual }: { visual: Extract<Visual, { kind: "bars" }> }) {
  const lines = [
    {
      label: t.bars.you,
      amount: visual.mine,
      width: visual.mineWidth,
      you: true,
    },
    {
      label: visual.theirsLabel === "average" ? t.bars.average : t.bars.median,
      amount: visual.theirs,
      width: visual.theirsWidth,
      you: false,
    },
  ];
  return (
    <div aria-hidden className="flex flex-col gap-1 text-xs text-ink/70">
      {lines.map((line) => (
        <div
          key={line.label}
          className="grid grid-cols-[3.75rem_1fr] items-center gap-2"
        >
          <span className="truncate">{line.label}</span>
          <span className="flex min-w-0 items-center gap-2">
            {/* Both bars fill the same track, so their widths share one scale. */}
            <span className="min-w-0 flex-1">
              <span
                // A zero still shows as a sliver so the line reads as a bar.
                className={`block h-2 min-w-0.5 rounded-full ${line.you ? "bg-accent" : "bg-ink/30"}`}
                style={{ width: `${line.width}%` }}
              />
            </span>
            <span className="w-20 text-right whitespace-nowrap tabular-nums">
              {line.amount}
            </span>
          </span>
        </div>
      ))}
    </div>
  );
}

function RowVisual({ visual }: { visual: Visual }) {
  return visual.kind === "strip" ? (
    // "You" over the dot and "Median" under the tick, each with its amount when known.
    <PeerTrack
      position={visual.position}
      median={visual.median}
      labels={{
        you: visual.youAmount ? t.onStrip.you(visual.youAmount) : t.bars.you,
        median: visual.medianAmount
          ? t.onStrip.median(visual.medianAmount)
          : t.bars.median,
      }}
      className="w-full"
    />
  ) : (
    <Bars visual={visual} />
  );
}

function Row({
  row,
  onGoTo,
}: {
  row: CompareRow;
  onGoTo: (section: SectionKey) => void;
}) {
  const [open, setOpen] = useState(false);
  const detailId = useId();
  const verdict = `${row.label}, ${row.value} ${row.words}`.trim();
  const name = row.figures ? `${verdict}; ${row.figures}` : verdict;
  return (
    <li className="border-t border-line first:border-t-0">
      <button
        type="button"
        aria-expanded={open}
        aria-controls={detailId}
        aria-label={name}
        onClick={() => setOpen((o) => !o)}
        className="grid w-full grid-cols-[minmax(0,1fr)_auto_auto] items-center gap-x-4 gap-y-2 rounded-lg px-3 py-3 text-left [grid-template-areas:'label_verdict_chevron'_'visual_visual_visual'] hover:bg-card/70 focus-visible:outline-2 focus-visible:outline-accent @2xl:grid-cols-[11rem_minmax(0,1fr)_10rem_auto] @2xl:[grid-template-areas:'label_visual_verdict_chevron']"
      >
        <span className="text-sm font-medium [grid-area:label]">
          {row.label}
        </span>
        <span className="min-w-0 [grid-area:visual]">
          {row.visual && <RowVisual visual={row.visual} />}
        </span>
        <span className="flex flex-col items-end text-right [grid-area:verdict]">
          <span
            className={`text-[15px] font-semibold tabular-nums ${toneClass[row.tone]}`}
          >
            {row.value}
          </span>
          {row.words && (
            <span className="text-xs text-ink/70">{row.words}</span>
          )}
        </span>
        <ChevronDown
          aria-hidden
          className={`size-4 text-ink/60 transition-transform [grid-area:chevron] motion-reduce:transition-none ${open ? "rotate-180" : ""}`}
        />
      </button>
      <div
        id={detailId}
        hidden={!open}
        className="flex flex-col gap-1 px-3 pb-3 text-sm text-ink/80"
      >
        {row.figures && <p>{row.figures}</p>}
        {row.detail && <p>{row.detail}</p>}
        <p className="flex flex-wrap items-center gap-x-4 gap-y-1 text-xs text-ink/70">
          <span>{peersText.sources[row.survey] ?? row.survey}</span>
          <a
            href={`#${sectionId(row.to)}`}
            onClick={(e) => {
              e.preventDefault();
              onGoTo(row.to);
            }}
            className="font-medium text-accent underline-offset-2 hover:underline focus-visible:rounded focus-visible:outline-2 focus-visible:outline-accent"
          >
            {t.seeSection(sectionTitles[row.to])}
          </a>
        </p>
      </div>
    </li>
  );
}

/**
 * How you compare's groups: each its own card, labelled by its heading, holding one-line rows.
 * A row is a disclosure: open, it shows its sentence, its survey, and a link to its tab.
 */
export function CompareGroups({
  groups,
  onGoTo,
}: {
  groups: CompareGroup[];
  onGoTo: (section: SectionKey) => void;
}) {
  return (
    <div className="flex flex-col gap-4">
      {groups.map((group) => (
        <Group key={group.key} group={group} onGoTo={onGoTo} />
      ))}
    </div>
  );
}

function Group({
  group,
  onGoTo,
}: {
  group: CompareGroup;
  onGoTo: (section: SectionKey) => void;
}) {
  const headingId = useId();
  return (
    <section
      aria-labelledby={headingId}
      className={`${card} px-2 pt-4 pb-1 sm:px-3`}
    >
      <h3 id={headingId} className="px-3 text-base font-semibold">
        {t.groups[group.key]}
      </h3>
      <ul>
        {group.rows.map((row) => (
          <Row key={row.key} row={row} onGoTo={onGoTo} />
        ))}
      </ul>
    </section>
  );
}
