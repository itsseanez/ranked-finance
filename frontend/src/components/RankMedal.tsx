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
const burst = star(8, 15, 11.5);
const shieldPath =
  "M16 2 L28 6 V15 C28 22 22.6 27.4 16 30 C9.4 27.4 4 22 4 15 V6 Z";

type Family = "coin" | "plate" | "gem" | "shield1" | "shield2" | "seal";

/** The emblem climbs with the ladder, so a tier reads from its shape as well as its color. */
const families: Record<string, Family> = {
  iron: "coin",
  bronze: "coin",
  silver: "coin",
  gold: "coin",
  platinum: "plate",
  diamond: "gem",
  master: "shield1",
  grandmaster: "shield2",
  legend: "seal",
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
    case "shield1":
    case "shield2":
      return <path d={shieldPath} {...props} />;
    case "seal":
      return <polygon points={burst} {...props} />;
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

/** A shield shrunk toward its middle: the inner bevel, like a coin's rim. */
const innerShield = "translate(16 16) scale(0.74) translate(-16 -15.6)";

/** A filled chevron band, its point at (16, y + 5). */
const chevron = (y: number) =>
  `8.5,${y} 16,${y + 5} 23.5,${y} 23.5,${y + 3.6} 16,${y + 8.6} 8.5,${y + 3.6}`;

/** Where Master's one and Grandmaster's two chevrons sit. */
const chevronBands: Partial<Record<Family, number[]>> = {
  shield1: [11.2],
  shield2: [8.4, 15.4],
};

/** The seal's eight rays: each tip with the two inner corners beside it. */
const burstPoints = burst.split(" ");
const rays = Array.from({ length: 8 }, (_, i) => [
  burstPoints[i * 2],
  burstPoints[(i * 2 + 15) % 16],
  burstPoints[i * 2 + 1],
]);
/** Gold's crown, the top of the coins. */
const crown = "9.6,20.6 9,12.4 12.9,15.6 16,10.2 19.1,15.6 23,12.4 22.4,20.6";
/** Legend's summit, the top of the climb: two peaks, the higher one left of center. */
const summit = "8.8,20.4 14.2,11.4 16.9,15.6 18.7,13.1 23.2,20.4";

/** Shapes cut clean through a lit emblem, so the card shows through them. */
function cutouts(family: Family): ReactNode {
  if (family === "seal") return <polygon points={summit} />;
  const bands = chevronBands[family];
  return bands?.map((y) => <polygon key={y} points={chevron(y)} />) ?? null;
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
          {/* The raised rim of a struck coin. */}
          <circle
            cx={16}
            cy={16}
            r={11}
            {...line}
            strokeWidth={1}
            opacity={0.45}
          />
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
          <polygon
            points={innerHexagon}
            {...line}
            strokeWidth={1}
            opacity={0.45}
          />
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
    case "shield1":
    case "shield2": {
      const bands = chevronBands[family] ?? [];
      return (
        <>
          {/* Light falls on the left half; the right stays in the shield's own color. */}
          {!faint && (
            <path
              d="M16 2 L4 6 V15 C4 22 9.4 27.4 16 30 Z"
              fill="#fff"
              opacity={0.12}
              stroke="none"
            />
          )}
          <path
            d={shieldPath}
            transform={innerShield}
            {...line}
            strokeWidth={1}
            vectorEffect="non-scaling-stroke"
            opacity={0.45}
          />
          {/* Lit, the chevrons are cut through the shield (see cutouts); locked, they're drawn. */}
          {faint &&
            bands.map((y) => (
              <polygon
                key={y}
                points={chevron(y)}
                fill="none"
                stroke="currentColor"
                strokeWidth={1.25}
                strokeLinejoin="round"
              />
            ))}
        </>
      );
    }
    case "seal":
      // A radiant seal: each ray split into a lit side and a shaded side, like a compass rose, a
      // fine ring, and (lit) the summit cut through the middle (see cutouts).
      return faint ? (
        <>
          <circle
            cx={16}
            cy={16}
            r={8}
            {...line}
            strokeWidth={1}
            opacity={0.6}
          />
          <polygon
            points={summit}
            fill="none"
            stroke="currentColor"
            strokeWidth={1.25}
            strokeLinejoin="round"
          />
        </>
      ) : (
        <>
          <g stroke="none">
            {rays.map(([tip, left, right], i) => (
              <g key={i}>
                <polygon
                  points={`16,16 ${tip} ${left}`}
                  fill="#fff"
                  opacity={0.28}
                />
                <polygon
                  points={`16,16 ${tip} ${right}`}
                  fill="#000"
                  opacity={0.22}
                />
              </g>
            ))}
          </g>
          <circle
            cx={16}
            cy={16}
            r={8.6}
            {...line}
            strokeWidth={0.9}
            opacity={0.55}
          />
        </>
      );
  }
}

/**
 * A rank's insignia: a struck coin for Iron to Gold (one, two, three pips, then Gold's crown), a
 * hexagonal plate for Platinum, a cut gem with shaded facets for Diamond, a bevelled shield with one
 * or two chevrons cut through it for Master and Grandmaster, and a faceted starburst seal with a
 * summit cut through it for Legend (the top of the climb). Lit from above with a soft gradient (`.rank-medal` in theme.css; toned down in dark
 * mode). Decorative: the rank's name is always written next to it.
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
          <linearGradient id={gradient} x1="0" y1="0" x2="0" y2="1">
            <stop offset="0" className="rank-medal-top" />
            <stop offset="1" className="rank-medal-bottom" />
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
        <g className="rank-medal-mark">{mark(family, rank, outline)}</g>
      </g>
    </svg>
  );
}
