import type { CSSProperties } from "react";
import { ChevronRight } from "lucide-react";
import { Link } from "react-router";
import { PeerRarityLine } from "@/components/PeerRarityLine";
import { RankBannerArt } from "@/components/RankBannerArt";
import { RankMedal } from "@/components/RankMedal";
import { card } from "@/components/styles";
import type { RankLine as RankLineView } from "@/features/reports/api";
import { text } from "@/features/reports/text";
import { formatDate } from "@/lib/money";
import { rankName } from "@/lib/plan-text";
import { rankBanners, useRanks } from "@/lib/ranks";

/**
 * The top of How you compare: the rank held today, how rare it is among households like this one
 * (U.S. only, when the peers data has a share), then every rank earned or dropped inside the
 * report's range. It took over the rank card (spec, Decided: Hero).
 */
export function CompareHero({ line }: { line: RankLineView }) {
  // Rank names are data; the ladder has them (and shares its cache with Home and Ranks).
  const ranks = useRanks().data;
  const ladder = ranks?.ladder ?? [];
  const name = (key: string | undefined) => rankName(key, ladder);
  const held = line.held ?? null;
  const changes = line.changes ?? [];
  const banner = held ? rankBanners[held] : undefined;
  return (
    <section
      aria-label={text.rank.label}
      // The held rank's banner colors, like the Ranks page (rank-banner in theme.css: a pale tint
      // in light mode, a deep tone in dark mode); the plain card with no rank.
      className={`${card} relative isolate flex flex-wrap items-center gap-x-10 gap-y-4 overflow-hidden px-5 py-5 sm:px-6 ${banner ? "rank-banner border-transparent" : ""}`}
      style={
        banner
          ? ({
              "--banner-light": banner.light,
              "--banner-dark": banner.dark,
            } as CSSProperties)
          : undefined
      }
    >
      <RankBannerArt rank={held} />
      <div className="flex min-w-0 flex-1 items-center gap-4">
        <RankMedal rank={held} size="lg" />
        <div className="flex min-w-0 flex-col gap-0.5">
          <Link
            to="/ranks"
            className="group flex w-fit items-center gap-1 rounded-md text-lg leading-snug font-semibold focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
          >
            {held ? text.rank.held(name(held)) : text.rank.unranked}
            <ChevronRight
              aria-hidden
              className="size-4 text-ink/50 transition-transform group-hover:translate-x-0.5 motion-reduce:transition-none"
            />
          </Link>
          {/* The household's rank in both views, so the rarity is too. At risk, it's among
              households at the rank it would fall to, or lower. */}
          <PeerRarityLine
            rank={ladder.find((r) => r.key === held)}
            view={ranks}
            className="text-sm text-ink/70"
          />
        </div>
      </div>
      {changes.length === 0 ? (
        <p className="text-sm text-ink/60 sm:ml-auto sm:text-right">
          {text.rank.noChanges}
        </p>
      ) : (
        <ul
          aria-label={text.rank.changesLabel}
          className="flex flex-col gap-2 sm:ml-auto"
        >
          {changes.map((change, i) => {
            const date = change.date ? formatDate(change.date) : "";
            const label =
              change.kind === "dropped"
                ? text.rank.dropped(
                    change.rank ? name(change.rank) : null,
                    date,
                  )
                : text.rank.earned(name(change.rank), date);
            return (
              <li key={i} className="flex items-center gap-2 text-sm">
                <RankMedal rank={change.rank ?? null} size="sm" />
                <span className={change.kind === "dropped" ? "text-debt" : ""}>
                  {label}
                </span>
              </li>
            );
          })}
        </ul>
      )}
    </section>
  );
}
