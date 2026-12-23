import { Link } from "react-router";
import { text } from "@/features/home/text";
import { RankMedal } from "@/components/RankMedal";
import { nextRank, percentTo, type RanksView } from "@/lib/ranks";

/**
 * The rank beside net worth: medal, name, and how close the next rank is. Links to /ranks. `label`
 * ("Household rank" in Just me) says whose rank it is.
 */
export function RankBadge({
  view,
  label,
}: {
  view: RanksView;
  label?: string;
}) {
  const next = nextRank(view);
  const percent = percentTo(view);
  const current = (view.ladder ?? []).find((r) => r.key === view.rank);
  return (
    <Link
      to="/ranks"
      className="inline-flex items-center gap-2 rounded-full border border-line bg-card py-1 pr-4 pl-1.5 text-sm hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
    >
      <RankMedal rank={view.rank ?? null} size="sm" />
      {label && <span className="text-ink/70">{label}</span>}
      <span className="font-semibold">
        {current?.name ?? text.ranks.unranked}
      </span>
      {view.atRisk && (
        <span className="font-medium text-warn">{text.ranks.atRisk}</span>
      )}
      {!view.atRisk && next && (
        <span className="text-ink/70">{text.ranks.tailFor(view)}</span>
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
