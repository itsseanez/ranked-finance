import { useId, type CSSProperties } from "react";
import { crests, enamel, shield } from "@/components/crest-shapes";
import { rankEngravings } from "@/components/rank-engravings";
import { RankEmblem } from "@/components/RankEmblem";
import { rankAccent, rankBanners, type RankLook } from "@/lib/ranks";

const sizes = {
  sm: "size-7",
  md: "size-9",
  lg: "size-12",
  xl: "size-20",
};

/** The warm metals, whose light side is golden rather than chalky. */
const warm = new Set(["bronze", "gold", "legend"]);
const area = { x: 0, y: -8, width: 120, height: 120 };

/**
 * A rank's badge, the same one everywhere: a flat shield in the rank's color with its emblem on
 * enamel. Each rank adds to the one below it (guards, wings, armor, a crown; see crest-shapes.ts).
 * Until it is `filled` (see rankLook), or with no rank at all, it is only a line drawing, grey while
 * the rank is still out of reach. Decorative: the rank's name is
 * always written beside it. Colors are in theme.css (`rank-crest`).
 */
export function RankCrest({
  rank,
  size = "md",
  sizeClass,
  look = "filled",
}: {
  rank: string | null;
  size?: keyof typeof sizes;
  sizeClass?: string;
  look?: RankLook;
}) {
  // useId's own characters aren't all valid inside url(#…).
  const id = `crest-${useId().replace(/[^a-zA-Z0-9_-]/g, "")}`;
  // No rank, or one this build doesn't know, gets Iron's plain shield.
  const { pairs, crown, gem } = crests[rank ?? ""] ?? crests.iron;
  const solid = look === "filled" && rank != null;
  const small = size === "sm" || size === "md";
  const banner = rankBanners[rank ?? ""] ?? rankBanners.iron;
  const right = `url(#${id}-right)`;
  /** A part on the center line, its right half in the shade. */
  const folded = (d: string) => (
    <>
      <path d={d} className="rank-crest-light" />
      <path d={d} className="rank-crest-base" clipPath={right} />
    </>
  );
  return (
    <svg
      // The first three have no wings, so they're drawn a little closer up.
      viewBox={pairs.length > 2 ? "0 -8 120 120" : "10 -3 100 100"}
      className={`rank-crest shrink-0 ${sizeClass ?? sizes[size]} ${rank && warm.has(rank) ? "rank-crest-warm" : ""} ${solid ? "" : "rank-crest-drawing"}`}
      style={
        {
          "--rank-accent":
            look === "hidden" ? "var(--color-locked)" : rankAccent(rank),
          "--crest-enamel": banner.dark,
        } as CSSProperties
      }
      aria-hidden
    >
      <clipPath id={`${id}-right`}>
        <rect {...area} x={60} />
      </clipPath>
      <clipPath id={`${id}-enamel`}>
        <path d={enamel} />
      </clipPath>
      {/* Each layer cuts a clean gap out of the one behind it. */}
      <mask id={`${id}-behind`} maskUnits="userSpaceOnUse" {...area}>
        <rect {...area} className="rank-crest-keep" />
        <path d={shield} className="rank-crest-cut" />
      </mask>
      <mask id={`${id}-under`} maskUnits="userSpaceOnUse" {...area}>
        <rect {...area} className="rank-crest-keep" />
        {gem && <path d={gem} className="rank-crest-cut" />}
      </mask>
      <g mask={`url(#${id}-under)`}>
        <g mask={`url(#${id}-behind)`}>
          {pairs.map(({ d, tone }) => (
            <path key={d} d={d} className={`rank-crest-${tone}`} />
          ))}
          {crown && folded(crown)}
        </g>
        {folded(shield)}
        <path d={enamel} className="rank-crest-enamel" />
        {solid && !small && (
          <g clipPath={`url(#${id}-enamel)`}>
            <path
              d={rankEngravings[rank]}
              transform="translate(10 -3)"
              className="rank-crest-engraving"
            />
          </g>
        )}
      </g>
      {gem && folded(gem)}
      <g transform="translate(60 45)" className="rank-crest-emblem">
        <RankEmblem rank={rank} />
      </g>
    </svg>
  );
}
