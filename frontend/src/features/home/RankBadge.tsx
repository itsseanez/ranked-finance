import { Link } from "react-router";
import { text } from "@/features/home/text";
import { RankMedal } from "@/features/home/RankMedal";
import { nextRank, percentTo, type RanksView } from "@/lib/ranks";

/** The rank beside net worth: medal, name, and how close the next rank is. Links to /ranks. */
export function RankBadge({ view }: { view: RanksView }) {
  const next = nextRank(view);
  const percent = percentTo(view);
  const current = (view.ladder ?? []).find((r) => r.key === view.rank);
  return (
    <Link
      to="/ranks"
      aria-label={text.ranks.rankLink}
      className="inline-flex items-center gap-2 rounded-full border border-line bg-card py-1 pr-4 pl-1.5 text-sm hover:bg-black/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
    >
      <RankMedal rank={view.rank ?? null} size="sm" />
      <span className="font-semibold">
        {current?.name ?? text.ranks.unranked}
      </span>
      {view.atRisk && (
        <span className="font-medium text-warn">{text.ranks.atRisk}</span>
      )}
      {!view.atRisk && next && (
        <span className="text-ink/70">
          {percent != null
            ? text.ranks.percentTo(percent, next.name ?? "")
            : text.ranks.nextIs(next.name ?? "")}
        </span>
      )}
      {!view.atRisk && percent != null && (
        <progress
          className="rank-bar h-1.5 w-16"
          max={100}
          value={percent}
          aria-label={text.ranks.progressLabel(next?.name ?? "")}
        />
      )}
    </Link>
  );
}
