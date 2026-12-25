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
const innerHexagon = hexagonAt(10.5);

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

type Family = "coin" | "plate" | "gem" | "tome" | "wreath" | "shield3";

/** The emblem climbs with the ladder, so a tier reads from its shape as well as its color. */
const families: Record<string, Family> = {
  iron: "coin",
  bronze: "coin",
  silver: "coin",
  gold: "coin",
  platinum: "plate",
  diamond: "gem",
  master: "tome",
  grandmaster: "wreath",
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
  switch (family) {
    case "coin":
      return <circle cx={16} cy={16} r={14.5} {...props} />;
    case "plate":
      return <polygon points={hexagon} {...props} />;
    case "gem":
      return <polygon points="8,5 24,5 30,12 16,29 2,12" {...props} />;
    case "tome":
      return (
        <>
          <path d={tomeCover} {...props} />
          <path d={leftPage} {...props} />
          <path d={rightPage} {...props} />
        </>
      );
    case "wreath":
      return (
        <>
          {leaves.map(([cx, cy, r]) => (
            <ellipse
              key={`${cx}-${cy}`}
              cx={cx}
              cy={cy}
              rx={1.4}
              ry={2.8}
              transform={`rotate(${r} ${cx} ${cy})`}
              {...props}
            />
          ))}
          <path d={flame} {...props} />
          <g transform={tomeInWreath}>
            <path
              d={tomeCover}
              {...props}
              strokeWidth={1 / TOME_IN_WREATH_SCALE}
            />
            <path
              d={leftPage}
              {...props}
              strokeWidth={1 / TOME_IN_WREATH_SCALE}
            />
            <path
              d={rightPage}
              {...props}
              strokeWidth={1 / TOME_IN_WREATH_SCALE}
            />
          </g>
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

/** Iron, Bronze, Silver: one, two, three raised pips, like rank insignia; Gold wears a crown. */
const pips: Record<string, [number, number][]> = {
  iron: [[16, 16]],
  bronze: [
    [12, 16],
    [20, 16],
  ],
  silver: [
    [16, 12.4],
    [12.6, 18.2],
    [19.4, 18.2],
  ],
};

/** Master's open tome: the cover behind, two pages, and three lines of text a page. */
const tomeCover =
  "M3 9.6 L4 8.4 V23.4 C8.5 22.4 13 22.6 16 24.5 C19 22.6 23.5 22.4 28 23.4 V8.4 L29 9.6 V25.4 C24 24.4 19 24.6 16 26.6 C13 24.6 8 24.4 3 25.4 Z";
const leftPage =
  "M16 9.5 C13 7.6 8.5 7.4 4 8.4 V23.4 C8.5 22.4 13 22.6 16 24.5 Z";
const rightPage =
  "M16 9.5 C19 7.6 23.5 7.4 28 8.4 V23.4 C23.5 22.4 19 22.6 16 24.5 Z";
const textLines = [12.2, 15.4, 18.6].flatMap((y) => [
  `M6.6 ${y} C9 ${y - 0.6} 11.6 ${y - 0.4} 13.6 ${y + 0.6}`,
  `M25.4 ${y} C23 ${y - 0.6} 20.4 ${y - 0.4} 18.4 ${y + 0.6}`,
]);
/** Grandmaster: the same tome, smaller, inside a laurel wreath, a flame of knowledge above. */
const tomeInWreath = "translate(16 18.2) scale(0.68) translate(-16 -17)";
const TOME_IN_WREATH_SCALE = 0.68;
const leftLeaves: [number, number, number][] = [
  [8.6, 27, -62],
  [5.8, 24.2, -40],
  [4.2, 20.6, -18],
  [3.9, 16.6, 2],
  [4.9, 12.7, 22],
  [6.8, 9.4, 42],
];
const leaves = [
  ...leftLeaves,
  ...leftLeaves.map(
    ([cx, cy, r]) => [32 - cx, cy, -r] as [number, number, number],
  ),
];
const flame = "M16 1.4 C18.7 4.3 19.1 6.6 16 9.2 C12.9 6.6 13.3 4.3 16 1.4 Z";

/** Gold's crown, the top of the coins. */
const crown = "9.6,20.6 9,12.4 12.9,15.6 16,10.2 19.1,15.6 23,12.4 22.4,20.6";

/** Shapes cut clean through a lit emblem, so the card shows through them. */
function cutouts(family: Family): ReactNode {
  // The inner rim, a thin line cut through like the chevrons.
  const rimLine = { fill: "none", stroke: "#000", strokeWidth: 1.1 };
  const rim =
    family === "coin" ? (
      <circle cx={16} cy={16} r={11} {...rimLine} />
    ) : family === "plate" ? (
      <polygon points={innerHexagon} {...rimLine} strokeLinejoin="round" />
    ) : null;
  const w = winged[family];
  const bands = w?.chevrons.map((points) => (
    <polygon key={points} points={points} />
  ));
  // The tome's lines of text, cut through the pages.
  const text =
    family === "tome" ? (
      <g fill="none" stroke="#000" strokeWidth={1.1} strokeLinecap="round">
        {textLines.map((d) => (
          <path key={d} d={d} />
        ))}
      </g>
    ) : family === "wreath" ? (
      <g
        transform={tomeInWreath}
        fill="none"
        stroke="#000"
        strokeWidth={1.1 / TOME_IN_WREATH_SCALE}
        strokeLinecap="round"
      >
        {textLines.map((d) => (
          <path key={d} d={d} />
        ))}
      </g>
    ) : null;
  return (
    <>
      {rim}
      {bands}
      {text}
    </>
  );
}

/** What sits on the emblem: pips, a star, facets, chevrons. Drawn in the glyph color. */
function mark(family: Family, rank: string | null, faint: boolean): ReactNode {
  const line = {
    fill: "none",
    stroke: "currentColor",
    strokeLinecap: "round" as const,
    strokeLinejoin: "round" as const,
  };
  switch (family) {
    case "coin": {
      const dots = rank ? pips[rank] : undefined;
      return (
        <>
          {/* The raised rim of a struck coin: cut through when lit (see cutouts), drawn when locked. */}
          {faint && (
            <circle
              cx={16}
              cy={16}
              r={11}
              {...line}
              strokeWidth={1}
              opacity={0.45}
            />
          )}
          {dots ? (
            dots.map(([cx, cy]) => (
              <circle
                key={`${cx}-${cy}`}
                cx={cx}
                cy={cy}
                r={dots.length === 1 ? 3.8 : dots.length === 2 ? 3.1 : 2.7}
                fill={faint ? "none" : "currentColor"}
                stroke="currentColor"
                strokeWidth={faint ? 1.25 : 0}
              />
            ))
          ) : (
            <polygon
              // Gold wears the crown; the unranked empty coin keeps a plain star outline.
              points={rank === "gold" ? crown : smallStar}
              fill={faint ? "none" : "currentColor"}
              stroke="currentColor"
              strokeWidth={faint ? 1.25 : 0.6}
              strokeLinejoin="round"
            />
          )}
        </>
      );
    }
    case "plate":
      return (
        <>
          {faint && (
            <polygon
              points={innerHexagon}
              {...line}
              strokeWidth={1}
              opacity={0.45}
            />
          )}
          <polygon
            points={smallStar}
            fill={faint ? "none" : "currentColor"}
            stroke="currentColor"
            strokeWidth={faint ? 1.25 : 0.75}
            strokeLinejoin="round"
          />
        </>
      );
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
    case "tome":
    case "wreath": {
      // Light on the pages (the left more than the right); lit, the text is cut through (see
      // cutouts); locked, it's drawn.
      const inWreath = family === "wreath";
      return (
        <g transform={inWreath ? tomeInWreath : undefined}>
          {!faint && (
            <g fill="#fff" stroke="none">
              <path d={leftPage} opacity={0.3} />
              <path d={rightPage} opacity={0.16} />
            </g>
          )}
          {faint && (
            <g {...line} strokeWidth={inWreath ? 1 / TOME_IN_WREATH_SCALE : 1}>
              {textLines.map((d) => (
                <path key={d} d={d} />
              ))}
            </g>
          )}
        </g>
      );
    }
    case "shield3": {
      // Winged: the lit left half and top feathers, Legend's jewel catching the
      // light, and (lit) the chevrons cut through (see cutouts); locked, the chevrons are drawn.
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
          {/* Cream is close to white paper, so Legend's cut-outs get a fine gold edge to read. */}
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

/**
 * A rank's insignia: a struck coin for Iron to Gold (one, two, three pips, then Gold's crown), a
 * hexagonal plate for Platinum, a cut gem with shaded facets for Diamond, an open tome for Master,
 * the tome in a laurel wreath under a flame of knowledge for Grandmaster (scholarly, as in lore),
 * and a winged cream shield with three chevrons and a crown jewel for Legend. Lit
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
  const holes = outline ? null : cutouts(family);
  const mask = `${base}-cut`;
  return (
    <svg
      aria-hidden
      viewBox="0 0 32 32"
      className={`rank-medal shrink-0 ${sizes[size]} ${rank === "legend" ? "rank-medal-legend" : ""} ${faint ? "rank-medal-faint" : rank == null ? "rank-medal-empty" : ""}`}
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
        <g className="rank-medal-mark">{mark(family, rank, outline)}</g>
      </g>
    </svg>
  );
}
