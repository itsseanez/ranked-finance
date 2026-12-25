import { useId, type CSSProperties, type ReactNode } from "react";
import { rankColors } from "@/lib/ranks";

type RankMedalProps = {
  /** The rank key; null draws the empty, outlined coin of an unranked person. */
  rank: string | null;
  size?: "sm" | "md" | "lg";
  /** A locked rank is drawn as an outline; the state word beside it carries the meaning. */
  faint?: boolean;
};

const sizes = { sm: "size-6", md: "size-9", lg: "size-11" };

/** "x,y x,y …" for a star centred on 16,16 with `points` tips. */
function star(points: number, outer: number, inner: number): string {
  return Array.from({ length: points * 2 }, (_, i) => {
    const r = i % 2 === 0 ? outer : inner;
    const a = (Math.PI * i) / points - Math.PI / 2;
    return `${(16 + r * Math.cos(a)).toFixed(2)},${(16 + r * Math.sin(a)).toFixed(2)}`;
  }).join(" ");
}

/** A regular hexagon on 16,16, point up. */
function hexagonAt(r: number): string {
  return Array.from({ length: 6 }, (_, i) => {
    const a = (Math.PI / 3) * i - Math.PI / 2;
    return `${(16 + r * Math.cos(a)).toFixed(2)},${(16 + r * Math.sin(a)).toFixed(2)}`;
  }).join(" ");
}
const hexagon = hexagonAt(15);

const smallStar = star(5, 6.2, 2.6);
/** Legend's shield: a little narrow to make room for its wings. */
const legendShield =
  "M16 3 L25.4 6.6 V14.8 C25.4 20.8 21.2 25.6 16 27.8 C10.8 25.6 6.6 20.8 6.6 14.8 V6.6 Z";
const legendLeftHalf = "M16 3 L6.6 6.6 V14.8 C6.6 20.8 10.8 25.6 16 27.8 Z";
/** Legend's wings, grown: three feathers a side. */
const wing3 = [
  "6.9,6.6 0.4,3.6 1.3,6.8 6.9,9.2",
  "6.9,9.9 0.2,8.6 1.2,11.6 6.9,12.6",
  "6.9,13.3 1.4,13.6 2.8,16.2 7.2,15.8",
];
const mirror = (points: string) =>
  points
    .split(" ")
    .map((pt) => {
      const [x, y] = pt.split(",").map(Number);
      return `${(32 - x).toFixed(2)},${y}`;
    })
    .join(" ");
/** A chevron band `half` wide each side of the middle, its point at (16, y + 4.2). */
const chevronAt = (y: number, half: number) =>
  `${16 - half},${y} 16,${y + 4.2} ${16 + half},${y} ${16 + half},${y + 3} 16,${y + 7.2} ${16 - half},${y + 3}`;
/** Legend's crown jewel, set at the top of the shield. */
const jewel = "16,0.4 18.6,3.3 16,6.4 13.4,3.3";

/** Legend's winged shield: three feathers a side, three chevrons, a crown jewel. */
const winged: Partial<
  Record<Family, { wing: string[]; chevrons: string[]; jewel: boolean }>
> = {
  shield3: {
    wing: wing3,
    chevrons: [chevronAt(7.2, 6.2), chevronAt(12.2, 5.8), chevronAt(17.2, 4.8)],
    jewel: true,
  },
};

/** Iron to Platinum (and the unranked coin): a crest shape with an inner rim and a mon mark. Gold
 * alone keeps the round coin. */
type Crest = "coin" | "square" | "octagon" | "hishi" | "plate";
type Family = Crest | "gem" | "katana" | "kabuto" | "shield3";

const circlePath = (r: number) =>
  `M${16 - r} 16 A${r} ${r} 0 1 0 ${16 + r} 16 A${r} ${r} 0 1 0 ${16 - r} 16 Z`;
const polyPath = (points: string) => `M${points.split(" ").join(" L")} Z`;
const roundedSquare = (half: number, r: number) => {
  const [a, b] = [16 - half, 16 + half];
  return `M${a + r} ${a} H${b - r} Q${b} ${a} ${b} ${a + r} V${b - r} Q${b} ${b} ${b - r} ${b} H${a + r} Q${a} ${b} ${a} ${b - r} V${a + r} Q${a} ${a} ${a + r} ${a} Z`;
};
const octagon = (r: number) =>
  polyPath(
    Array.from({ length: 8 }, (_, i) => {
      const a = (Math.PI / 4) * i + Math.PI / 8;
      return `${(16 + r * Math.cos(a)).toFixed(2)},${(16 + r * Math.sin(a)).toFixed(2)}`;
    }).join(" "),
  );
const hishi = (half: number) =>
  `M16 ${16 - half} L${16 + half} 16 L16 ${16 + half} L${16 - half} 16 Z`;

/** Each crest's outline and the inner rim inside it (Platinum's plate has none). */
const crests: Record<Crest, { outer: string; inner: string | null }> = {
  coin: { outer: circlePath(14.5), inner: circlePath(11) },
  square: { outer: roundedSquare(13.6, 4.6), inner: roundedSquare(10.2, 2.8) },
  octagon: { outer: octagon(14.9), inner: octagon(11.2) },
  hishi: { outer: hishi(15.2), inner: hishi(11.4) },
  plate: { outer: polyPath(hexagon), inner: null },
};
const isCrest = (family: Family): family is Crest => family in crests;

/** The emblem climbs with the ladder, so a tier reads from its shape as well as its color. */
const families: Record<string, Family> = {
  iron: "square",
  bronze: "octagon",
  silver: "hishi",
  gold: "coin",
  platinum: "plate",
  diamond: "gem",
  master: "katana",
  grandmaster: "kabuto",
  legend: "shield3",
};

/** The emblem's outline (filled with the medal's gradient, or stroked when faint). */
function body(family: Family, paint: { fill: string; className: string }) {
  const props = {
    fill: paint.fill,
    className: paint.className,
    strokeWidth: 1,
    strokeLinejoin: "round" as const,
  };
  if (isCrest(family)) return <path d={crests[family].outer} {...props} />;
  switch (family) {
    case "gem":
      return <polygon points="8,5 24,5 30,12 16,29 2,12" {...props} />;
    case "katana":
      // A mokko, the four-lobed shape of a classic katana guard; the swords are inlaid in black.
      return <path d={mokko} {...props} />;
    case "kabuto":
      // The samurai war helmet: crescent horns, ribbed dome, peak, and the flared neck guard.
      return (
        <>
          <path d={kuwagata} {...props} />
          <path d={dome} {...props} />
          <path d={peak} {...props} />
          {neckGuard.map((d) => (
            <path key={d} d={d} {...props} />
          ))}
        </>
      );
    case "shield3": {
      const w = winged[family]!;
      return (
        <>
          {[...w.wing, ...w.wing.map(mirror)].map((points) => (
            <polygon key={points} points={points} {...props} />
          ))}
          <path d={legendShield} {...props} />
          {w.jewel && <polygon points={jewel} {...props} />}
        </>
      );
    }
  }
}

/**
 * The marks on Iron to Platinum: Japanese mon (family crest) motifs that climb in prestige,
 * matching the samurai ranks above them. Iron's bamboo (humble, steady growth), Bronze's shuriken
 * (the student's first weapon), Silver's sakura, Gold's kiku (the imperial chrysanthemum), and
 * and Platinum's sensu (the folding fan of
 * a samurai house).
 */
function monMark(rank: string | null): ReactNode {
  switch (rank) {
    case "iron":
      return (
        <>
          <rect x={14.6} y={8.4} width={2.8} height={4.2} rx={0.9} />
          <rect x={14.6} y={13.3} width={2.8} height={4.4} rx={0.9} />
          <rect x={14.6} y={18.4} width={2.8} height={5.2} rx={0.9} />
          <path d="M17.6 13.1 C20.2 11.3 22.3 10.6 23.9 10.9 C22.7 12.6 20.4 13.7 17.6 13.1 Z" />
          <path d="M14.4 18.2 C11.9 16.6 9.9 16 8.3 16.3 C9.5 17.9 11.7 18.9 14.4 18.2 Z" />
        </>
      );
    case "bronze":
      return <path d={shuriken} fillRule="evenodd" />;
    case "silver":
      return (
        <>
          {[0, 72, 144, 216, 288].map((r) => (
            <path key={r} d={sakuraPetal} transform={`rotate(${r} 16 16)`} />
          ))}
        </>
      );
    case "gold":
      return (
        <>
          {Array.from({ length: 16 }, (_, i) => (
            <ellipse
              key={i}
              cx={16}
              cy={10.6}
              rx={1.15}
              ry={3.1}
              transform={`rotate(${i * 22.5} 16 16)`}
            />
          ))}
          <circle cx={16} cy={16} r={2.4} />
        </>
      );
    case "platinum":
      // A sensu (folding fan): seven slats opening from a pivot, a small rivet at its base.
      return (
        <>
          {fanSlats.map((d) => (
            <path key={d} d={d} />
          ))}
          <circle cx={16} cy={20.6} r={1.2} />
        </>
      );
    default:
      // The unranked empty coin keeps a plain star.
      return <polygon points={smallStar} />;
  }
}

/** Platinum's fan: seven slats between 160° and 20° above the pivot, a hair apart. */
const fanSlats = Array.from({ length: 7 }, (_, i) => {
  const [cx, cy, inner, outer] = [16, 20.6, 2.6, 8.8];
  const span = 140 / 7;
  const from = (-160 + i * span + 0.9) * (Math.PI / 180);
  const to = (-160 + (i + 1) * span - 0.9) * (Math.PI / 180);
  const pt = (r: number, a: number) =>
    `${(cx + r * Math.cos(a)).toFixed(2)} ${(cy + r * Math.sin(a)).toFixed(2)}`;
  return `M${pt(inner, from)} L${pt(outer, from)} A${outer} ${outer} 0 0 1 ${pt(outer, to)} L${pt(inner, to)} A${inner} ${inner} 0 0 0 ${pt(inner, from)} Z`;
});
/** Bronze's shuriken: a four-point throwing star with a hole through its middle. */
const shuriken = `M${star(4, 8.4, 2.6)
  .split(" ")
  .join(" L")} Z M16 14.4 A1.6 1.6 0 1 0 16.01 14.4 Z`;
/** One sakura petal pointing up from the middle, with the notch at its tip. */
const sakuraPetal =
  "M16 15.4 C14.1 13.6 13.4 11 14.4 9.4 C15 8.7 15.6 9.1 16 9.9 C16.4 9.1 17 8.7 17.6 9.4 C18.6 11 17.9 13.6 16 15.4 Z";

/** One katana lying along the middle, its tip to the right; the two cross at ±36°. */
const blade = "M11 15 C17 14.6 23 13.6 29.4 11.4 C24 14.6 18 16.3 11 17 Z";
const swords = [
  "rotate(-36 16 16)",
  "translate(32 0) scale(-1 1) rotate(-36 16 16)",
];
/** Master's plate: a mokko, the four-lobed outline of a classic tsuba (katana guard). */
const mokko =
  "M16 1.5 C21.5 1.5 23.5 5.5 23 9 C26.5 8.5 30.5 10.5 30.5 16 C30.5 21.5 26.5 23.5 23 23 C23.5 26.5 21.5 30.5 16 30.5 C10.5 30.5 8.5 26.5 9 23 C5.5 23.5 1.5 21.5 1.5 16 C1.5 10.5 5.5 8.5 9 9 C8.5 5.5 10.5 1.5 16 1.5 Z";
/** A crossed sword drawn smaller, to sit inside the plate. */
const swordOnPlate = (transform: string) =>
  `translate(16 16) scale(0.78) translate(-16 -16) ${transform}`;

/** The kabuto's parts: crescent horns (kuwagata), dome, peak, and a three-plate neck guard. */
const kuwagata =
  "M16 12.6 C11 11.8 7.4 7.8 7.2 1.8 C9.3 6.4 12.6 9 16 9.4 C19.4 9 22.7 6.4 24.8 1.8 C24.6 7.8 21 11.8 16 12.6 Z";
const dome =
  "M7.6 19.2 C7.6 13.6 11.4 10.6 16 10.6 C20.6 10.6 24.4 13.6 24.4 19.2 Z";
const peak = "M6.4 19.4 H25.6 L24.2 21.4 H7.8 Z";
const neckGuard = [
  "M7.6 22 H24.4 L27.8 24.8 H4.2 Z",
  "M4 25.4 H28 L29.8 28 H2.2 Z",
  "M2 28.6 H30 L30.8 30.4 H1.2 Z",
];
/** The dome's ribs (suji), inlaid in black. */
const ribs = [
  "M16 11.2 V19",
  "M12.3 19 C12.3 15.6 13.4 12.8 15.2 11.5",
  "M19.7 19 C19.7 15.6 18.6 12.8 16.8 11.5",
];

/** The rims cut clean through a lit coin or plate, so the card shows through them. */
function cutouts(family: Family, rank: string | null): ReactNode {
  // Gold's rim is drawn white with its kiku instead (see mark), so Gold reads all white.
  if (rank === "gold") return null;
  // The inner rim, a thin line cut through so the card shows.
  const rimLine = { fill: "none", stroke: "#000", strokeWidth: 1.1 };
  const inner = isCrest(family) ? crests[family].inner : null;
  return inner ? <path d={inner} {...rimLine} strokeLinejoin="round" /> : null;
}

/**
 * The black inlays on the top ranks (like black lacquer): Master's crossed swords, Grandmaster's
 * helmet ribs, Legend's chevrons. Drawn solid in black on a lit emblem.
 */
function inlays(family: Family): ReactNode {
  const w = winged[family];
  const bands = w?.chevrons.map((points) => (
    <polygon key={points} points={points} />
  ));
  const text =
    family === "katana" ? (
      <>
        {swords.map((transform) => (
          <g key={transform} transform={swordOnPlate(transform)}>
            <path d={blade} />
            <ellipse cx={10.4} cy={16} rx={1} ry={2.9} />
            <rect x={3} y={14.7} width={7} height={2.6} rx={1} />
          </g>
        ))}
      </>
    ) : family === "kabuto" ? (
      <g
        fill="none"
        stroke="currentColor"
        strokeWidth={1.1}
        strokeLinecap="round"
      >
        {ribs.map((d) => (
          <path key={d} d={d} />
        ))}
      </g>
    ) : null;
  if (!bands && !text) return null;
  return (
    // Black in light mode, white in dark mode (rank-medal-inlay in theme.css).
    <g
      className="rank-medal-inlay"
      fill="currentColor"
      stroke="currentColor"
      strokeWidth={0}
    >
      {bands}
      {text}
    </g>
  );
}

/** What sits on the emblem: a mon motif, facets, or highlights. Drawn in the glyph color. */
function mark(family: Family, rank: string | null, faint: boolean): ReactNode {
  const line = {
    fill: "none",
    stroke: "currentColor",
    strokeLinecap: "round" as const,
    strokeLinejoin: "round" as const,
  };
  if (isCrest(family))
    return (
      <>
        {/* The inner rim: cut through when lit (see cutouts), drawn when locked. Gold's is drawn
            solid in its mark color (white), so its whole mark is white in both themes. */}
        {!faint && rank === "gold" && crests[family].inner && (
          <path
            d={crests[family].inner ?? undefined}
            {...line}
            strokeWidth={1.1}
          />
        )}
        {faint && crests[family].inner && (
          <path
            d={crests[family].inner ?? undefined}
            {...line}
            strokeWidth={1}
            opacity={0.45}
          />
        )}
        <g
          fill={faint ? "none" : "currentColor"}
          stroke="currentColor"
          strokeWidth={faint ? 1.1 : 0.3}
          strokeLinejoin="round"
        >
          {monMark(rank)}
        </g>
      </>
    );
  switch (family) {
    case "gem":
      // A cut stone: each facet catches the light differently, so it reads solid, not drawn.
      return faint ? (
        <g {...line} strokeWidth={1}>
          <path d="M2 12 H30" />
          <path d="M8 5 L11 12 L16 5 L21 12 L24 5" />
          <path d="M11 12 L16 29 L21 12" />
        </g>
      ) : (
        <g stroke="none">
          <polygon points="8,5 2,12 11,12" fill="#fff" opacity={0.18} />
          <polygon points="8,5 16,5 11,12" fill="#fff" opacity={0.5} />
          <polygon points="16,5 11,12 21,12" fill="#fff" opacity={0.3} />
          <polygon points="16,5 24,5 21,12" fill="#fff" opacity={0.55} />
          <polygon points="24,5 21,12 30,12" fill="#fff" opacity={0.22} />
          <polygon points="2,12 11,12 16,29" fill="#000" opacity={0.18} />
          <polygon points="11,12 21,12 16,29" fill="#fff" opacity={0.12} />
          <polygon points="21,12 30,12 16,29" fill="#000" opacity={0.3} />
          <path
            d="M2 12 H30 M8 5 L11 12 L16 5 L21 12 L24 5 M11 12 L16 29 L21 12"
            {...line}
            strokeWidth={0.6}
            opacity={0.35}
          />
        </g>
      );
    case "katana":
      // Lit, the swords are inlaid in black (see inlays); locked, they are drawn.
      return faint ? (
        <>
          {swords.map((transform) => (
            <g
              key={transform}
              transform={swordOnPlate(transform)}
              {...line}
              strokeWidth={1}
            >
              <path d={blade} />
              <ellipse cx={10.4} cy={16} rx={1} ry={2.9} />
              <rect x={3} y={14.7} width={7} height={2.6} rx={1} />
            </g>
          ))}
        </>
      ) : null;
    case "kabuto":
      // Light on the dome's left and the horns; locked, the ribs are drawn.
      return (
        <>
          {!faint && (
            <g fill="#fff" stroke="none">
              <path
                d="M7.6 19.2 C7.6 13.6 11.4 10.6 16 10.6 V19.2 Z"
                opacity={0.2}
              />
              <path d={kuwagata} opacity={0.22} />
            </g>
          )}
          {faint && (
            <g {...line} strokeWidth={1}>
              {ribs.map((d) => (
                <path key={d} d={d} />
              ))}
            </g>
          )}
        </>
      );
    case "shield3": {
      // Winged: the lit left half and top feathers, Legend's jewel catching the
      // light, and (lit) the chevrons inlaid in black (see inlays); locked, they are drawn.
      const w = winged[family]!;
      return (
        <>
          {!faint && (
            <g fill="#fff" stroke="none">
              <path d={legendLeftHalf} opacity={0.14} />
              <polygon points={w.wing[0]} opacity={0.3} />
              <polygon points={mirror(w.wing[0])} opacity={0.3} />
              {w.jewel && (
                <polygon points="16,0.4 13.4,3.3 16,6.4" opacity={0.45} />
              )}
            </g>
          )}
          {/* Legend's black chevrons get a fine gold edge. */}
          {!faint && w.jewel && (
            <g
              fill="none"
              stroke="#a07a35"
              strokeWidth={0.7}
              strokeLinejoin="round"
            >
              {w.chevrons.map((points) => (
                <polygon key={points} points={points} />
              ))}
            </g>
          )}
          {faint &&
            w.chevrons.map((points) => (
              <polygon
                key={points}
                points={points}
                fill="none"
                stroke="currentColor"
                strokeWidth={1.25}
                strokeLinejoin="round"
              />
            ))}
        </>
      );
    }
  }
}

/** How much each emblem grows to fill a crest: the marks are small inside their own plates. */
const emblemScale: Record<string, number> = {
  iron: 2.15,
  bronze: 2.2,
  silver: 2.15,
  gold: 2.15,
  platinum: 2.3,
  diamond: 1.35,
  master: 1.45,
  grandmaster: 1.25,
  legend: 2,
};

/**
 * A rank's emblem alone, without its plate, centered on 0,0 for a crest to mount. It takes the
 * parent's `fill`; `flat` leaves out the inner shading, for its shadow and its line drawing.
 */
export function RankEmblem({
  rank,
  flat = false,
}: {
  rank: string | null;
  flat?: boolean;
}) {
  return (
    <g
      transform={`scale(${emblemScale[rank ?? ""] ?? 1.75}) translate(-16 -16)`}
    >
      {emblem(rank, flat)}
    </g>
  );
}

function emblem(rank: string | null, flat: boolean): ReactNode {
  switch (rank) {
    case "diamond":
      return (
        <>
          <polygon points="8,5 24,5 30,12 16,29 2,12" />
          {!flat && mark("gem", rank, false)}
        </>
      );
    case "master":
      return swords.map((transform) => (
        <g key={transform} transform={transform}>
          <path d={blade} />
          <ellipse cx={10.4} cy={16} rx={1} ry={2.9} />
          <rect x={3} y={14.7} width={7} height={2.6} rx={1} />
        </g>
      ));
    case "grandmaster":
      return (
        <>
          {[kuwagata, dome, peak, ...neckGuard].map((d) => (
            <path key={d} d={d} />
          ))}
          {!flat &&
            ribs.map((d) => (
              <path
                key={d}
                d={d}
                fill="none"
                className="rank-crest-inlay"
                strokeWidth={1.2}
              />
            ))}
        </>
      );
    case "legend":
      return winged.shield3?.chevrons.map((points) => (
        <polygon key={points} points={points} />
      ));
    default:
      return monMark(rank);
  }
}

/**
 * A rank's insignia: a crest for Iron to Silver (square, octagon, hishi), Gold's round coin (the only circle), and a
 * hexagonal plate for Platinum, each with a
 * mon motif (bamboo, shuriken, sakura, kiku, sensu), a cut gem with shaded facets for Diamond, crossed katanas inlaid
 * in black on a four-lobed tsuba for Master and a kabuto (the samurai war helmet) for Grandmaster, the samurai master of lore, and a
 * winged cream shield with three black chevrons and a crown jewel for Legend. Lit
 * from above with a soft gradient (`.rank-medal` in theme.css; toned down in dark mode).
 * Decorative: the rank's name is always written next to it.
 */
export function RankMedal({
  rank,
  size = "md",
  faint = false,
}: RankMedalProps) {
  const id = useId();
  const family = (rank && families[rank]) || "coin";
  const color = rank ? rankColors[rank] : "var(--color-medal-iron)";
  // Unranked: Iron's coin as an outline in Iron's color. Locked: the rank's shape as a grey outline.
  const outline = rank == null || faint;
  // useId's ":r0:"-style ids aren't valid inside url(#…), so keep only safe characters.
  const base = `medal-${id.replace(/[^a-zA-Z0-9_-]/g, "")}`;
  const gradient = `${base}-fill`;
  const holes = outline ? null : cutouts(family, rank);
  const mask = `${base}-cut`;
  const sheen = `${base}-sheen`;
  return (
    <svg
      aria-hidden
      viewBox="0 0 32 32"
      className={`rank-medal shrink-0 ${sizes[size]} ${rank ? `rank-medal-${rank}` : ""} ${faint ? "rank-medal-faint" : rank == null ? "rank-medal-empty" : ""}`}
      style={{ "--medal": color } as CSSProperties}
    >
      {!outline && (
        <defs>
          {family === "shield3" ? (
            // Legend alone isn't one metal: warm cream, ivory at the top to champagne below.
            <linearGradient id={gradient} x1="0" y1="0" x2="0.35" y2="1">
              <stop offset="0" stopColor="#FFF9EA" />
              <stop offset="0.55" stopColor="#F1E2BF" />
              <stop offset="1" stopColor="#DCC28C" />
            </linearGradient>
          ) : (
            <linearGradient id={gradient} x1="0" y1="0" x2="0" y2="1">
              <stop offset="0" className="rank-medal-top" />
              <stop offset="1" className="rank-medal-bottom" />
            </linearGradient>
          )}
          {/* A soft sheen from the top, fading out by the middle: lit from above. */}
          <linearGradient id={sheen} x1="0" y1="0" x2="0" y2="1">
            <stop offset="0" stopColor="#fff" stopOpacity={0.42} />
            <stop offset="0.5" stopColor="#fff" stopOpacity={0} />
          </linearGradient>
          {holes && (
            <mask
              id={mask}
              maskUnits="userSpaceOnUse"
              x={0}
              y={0}
              width={32}
              height={32}
            >
              <rect width={32} height={32} fill="#fff" />
              <g fill="#000">{holes}</g>
            </mask>
          )}
        </defs>
      )}
      <g mask={holes ? `url(#${mask})` : undefined}>
        {body(family, {
          fill: outline ? "none" : `url(#${gradient})`,
          className: "rank-medal-edge",
        })}
        {!outline && body(family, { fill: `url(#${sheen})`, className: "" })}
        {!outline && inlays(family)}
        <g className="rank-medal-mark">{mark(family, rank, outline)}</g>
      </g>
    </svg>
  );
}
