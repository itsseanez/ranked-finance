import { useId, type CSSProperties } from "react";
import { RankMedal } from "@/components/RankMedal";
import { coinArt, dialClip, dialPath } from "@/features/ranks/coin-art";

/** Each coin's art as single strings, joined once rather than on every render. */
const drawn = Object.fromEntries(
  Object.entries(coinArt).map(([rank, art]) => [
    rank,
    {
      ...art,
      path: dialPath(art),
      clip: dialClip(art),
      lines: art.engraving.join(""),
    },
  ]),
);

/**
 * A rank's badge: a struck coin with a worked edge and an engraved enamel dial, its art taken from
 * the rank's insignia (see coin-art.ts). Until it's `earned` it is only the engraver's drawing, and
 * earning the rank strikes it in metal. Decorative: the rank's name is always written beside it.
 * Colors come from `.rank-own` in theme.css.
 */
export function RankCoin({
  rank,
  earned,
}: {
  rank: string | null;
  earned: boolean;
}) {
  // useId's own characters aren't all valid inside url(#…).
  const clipId = `coin-${useId().replace(/[^a-zA-Z0-9_-]/g, "")}`;
  // A rank this build doesn't know gets Iron's plain coin.
  const art = drawn[rank ?? ""] ?? drawn.iron;
  return (
    <span
      className={`rank-coin relative grid size-[72px] shrink-0 place-items-center rounded-full @min-[30rem]:size-24 ${earned ? "rank-coin-struck" : "rank-coin-drawing"}`}
      style={
        art.enamel
          ? ({ "--coin-dial": art.enamel } as CSSProperties)
          : undefined
      }
    >
      {earned && (
        <span
          className="rank-coin-dial absolute inset-0"
          style={{ clipPath: art.clip }}
        />
      )}
      <svg
        viewBox="0 0 100 100"
        className="absolute inset-0"
        fill="none"
        aria-hidden
      >
        <clipPath id={clipId}>
          <path d={art.path} />
        </clipPath>
        <path d={art.cuts} strokeWidth="0.9" className="rank-coin-cuts" />
        {art.raised && (
          <path d={art.raised} strokeWidth="0.5" className="rank-coin-raised" />
        )}
        <g clipPath={`url(#${clipId})`}>
          <path
            d={art.lines}
            strokeWidth="0.5"
            className="rank-coin-engraving"
          />
          {/* The dial sits below the rim, so the rim throws a little shade on it. */}
          {earned && (
            <path d={art.path} strokeWidth="5" className="rank-coin-shade" />
          )}
        </g>
        <path
          d={art.path}
          strokeWidth="1"
          strokeLinejoin="round"
          className="rank-coin-lip"
        />
      </svg>
      <RankMedal rank={rank} size="lg" faint={!earned} />
    </span>
  );
}
