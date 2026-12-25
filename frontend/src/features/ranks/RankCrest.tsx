import { useId, type CSSProperties } from "react";
import { rankEngravings } from "@/components/rank-engravings";
import { RankEmblem } from "@/components/RankMedal";
import { crests, frame, type Plate } from "@/features/ranks/crest-shapes";

const lit = (value: number) => ({ "--lit": value }) as CSSProperties;

const outlines = (plates: Plate[]) =>
  plates.map(({ outline }) => outline).join("");
const maskArea = {
  y: -8,
  width: 120,
  height: 120,
  fill: "#fff",
  stroke: "none",
};
const maskBox = {
  maskUnits: "userSpaceOnUse",
  x: 0,
  y: -8,
  width: 120,
  height: 120,
} as const;

/** A beveled piece of metal: its lit edges around a polished face. */
function MetalPlate({ plate, metal }: { plate: Plate; metal: string }) {
  return (
    <g>
      {plate.facets.map(({ d, lit: value }) => (
        <path key={d} d={d} className="rank-crest-facet" style={lit(value)} />
      ))}
      <path d={plate.face} fill={metal} />
      <path
        d={plate.outline}
        fill="none"
        strokeWidth="1"
        strokeLinejoin="round"
        className="rank-crest-outline"
      />
    </g>
  );
}

/**
 * A rank's badge, like a rank insignia in a game: a faceted metal shield with the rank's emblem
 * raised on engraved enamel. Each rank adds to the one below it (guards, wings, armor, a crown; see
 * crest-shapes.ts). Until it's `earned` it is only a line drawing. Decorative: the rank's name is
 * always written beside it. Colors come from `.rank-own` in theme.css.
 */
export function RankCrest({
  rank,
  earned,
}: {
  rank: string | null;
  earned: boolean;
}) {
  // useId's own characters aren't all valid inside url(#…).
  const id = `crest-${useId().replace(/[^a-zA-Z0-9_-]/g, "")}`;
  // A rank this build doesn't know gets Iron's plain shield.
  const crest = crests[rank ?? ""] ?? crests.iron;
  const wide = crest.behind.length > 2;
  const box = {
    // The first three have no wings, so they're drawn a little closer up.
    viewBox: wide ? "0 -8 120 120" : "9 -3 102 102",
    className: `rank-crest rank-crest-${rank} size-20 shrink-0 @min-[30rem]:size-[7.5rem] ${earned ? "rank-crest-struck" : "rank-crest-drawing"}`,
    "aria-hidden": true,
  };
  if (!earned)
    return (
      <svg {...box} fill="none" strokeWidth="1.2" strokeLinejoin="round">
        {/* Each layer hides the lines of the one behind it, as solid metal would. */}
        <mask id={`${id}-behind`} {...maskBox}>
          <rect {...maskArea} />
          <path d={frame.outline} fill="#000" stroke="none" />
        </mask>
        <mask id={`${id}-frame`} {...maskBox}>
          <rect {...maskArea} />
          <path d={outlines(crest.front)} fill="#000" stroke="none" />
        </mask>
        <g mask={`url(#${id}-frame)`}>
          <path d={outlines(crest.behind)} mask={`url(#${id}-behind)`} />
          <path d={frame.outline + frame.enamel} />
        </g>
        <path d={outlines(crest.front)} />
        <g transform="translate(60 45.6)" strokeWidth="0.8">
          <RankEmblem rank={rank} flat />
        </g>
      </svg>
    );
  const metal = `url(#${id}-metal)`;
  return (
    <svg {...box}>
      <defs>
        <linearGradient id={`${id}-metal`} x1="0.2" y1="0" x2="0.6" y2="1">
          <stop offset="0" className="rank-crest-top" />
          <stop offset="0.45" className="rank-crest-mid" />
          <stop offset="1" className="rank-crest-low" />
        </linearGradient>
        <linearGradient id={`${id}-emblem`} x1="0" y1="0" x2="0" y2="1">
          <stop offset="0.1" className="rank-crest-emblem-top" />
          <stop offset="1" className="rank-crest-emblem-low" />
        </linearGradient>
        <clipPath id={`${id}-enamel`}>
          <path d={frame.enamel} />
        </clipPath>
        <clipPath id={`${id}-band`}>
          <path d={frame.band} />
        </clipPath>
      </defs>
      {crest.behind.map((plate) => (
        <MetalPlate key={plate.outline} plate={plate} metal={metal} />
      ))}
      <path d={frame.outline} fill={metal} />
      {/* A glint across the flat of the frame, cut off where the enamel starts. */}
      <g clipPath={`url(#${id}-band)`} fill="#fff">
        <path d="M30 44L74 6H84L30 56Z" opacity="0.45" />
        <path d="M52 96L92 40V50L58 96Z" opacity="0.3" />
      </g>
      {frame.facets.map(({ d, lit: value }) => (
        <path key={d} d={d} className="rank-crest-facet" style={lit(value)} />
      ))}
      <g clipPath={`url(#${id}-enamel)`}>
        <path d={frame.enamel} className="rank-crest-enamel" />
        <path
          d={rankEngravings[rank ?? ""]}
          transform="translate(10 -3)"
          fill="none"
          strokeWidth="0.5"
          className="rank-crest-engraving"
        />
        {/* The enamel's shine: its upper left half catches the light. */}
        <path d="M30 10H78L42 84L30 60Z" fill="#fff" opacity="0.07" />
      </g>
      <path
        d={`${frame.outline}${frame.enamel}`}
        fill="none"
        strokeWidth="1"
        strokeLinejoin="round"
        className="rank-crest-outline"
      />
      {crest.front.map((plate) => (
        <MetalPlate key={plate.outline} plate={plate} metal={metal} />
      ))}
      <g transform="translate(60 48)" className="rank-crest-emblem-side">
        <RankEmblem rank={rank} flat />
      </g>
      <g transform="translate(60 45.6)" fill={`url(#${id}-emblem)`}>
        <RankEmblem rank={rank} />
      </g>
    </svg>
  );
}
