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

/** What sits on the emblem: a star, facets, chevrons. Drawn in the glyph color. */
function mark(family: Family, faint: boolean): ReactNode {
  const line = {
    fill: "none",
    stroke: "currentColor",
    strokeLinecap: "round" as const,
    strokeLinejoin: "round" as const,
  };
  switch (family) {
    case "coin":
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
          <polygon
            points={smallStar}
            fill={faint ? "none" : "currentColor"}
            stroke="currentColor"
            strokeWidth={faint ? 1.25 : 0.75}
            strokeLinejoin="round"
          />
        </>
      );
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
      return (
        <g {...line} strokeWidth={1.1} opacity={0.75}>
          <path d="M2 12 H30" />
          <path d="M8 5 L12 12 L16 5 L20 12 L24 5" />
          <path d="M12 12 L16 29 L20 12" />
        </g>
      );
    case "shield1":
      return <path d="M10 13 L16 17.5 L22 13" {...line} strokeWidth={2.2} />;
    case "shield2":
      return (
        <g {...line} strokeWidth={2.2}>
          <path d="M10 10.5 L16 15 L22 10.5" />
          <path d="M10 16.5 L16 21 L22 16.5" />
        </g>
      );
    case "seal":
      return (
        <>
          <circle
            cx={16}
            cy={16}
            r={8.5}
            {...line}
            strokeWidth={1}
            opacity={0.5}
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
  }
}

/**
 * A rank's insignia: a struck coin for Iron to Gold, a hexagonal plate for Platinum, a cut gem for
 * Diamond, a shield with one or two chevrons for Master and Grandmaster, and a starburst seal for
 * Legend. Lit from above with a soft gradient (`.rank-medal` in theme.css; toned down in dark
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
  const gradient = `medal-${id.replace(/[^a-zA-Z0-9_-]/g, "")}-fill`;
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
        </defs>
      )}
      {body(family, {
        fill: outline ? "none" : `url(#${gradient})`,
        className: "rank-medal-edge",
      })}
      <g className="rank-medal-mark">{mark(family, outline)}</g>
    </svg>
  );
}
