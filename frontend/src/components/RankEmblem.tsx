import type { ReactNode } from "react";

/** "x,y x,y …" for a star centred on 16,16 with `points` tips. */
function star(points: number, outer: number, inner: number): string {
  return Array.from({ length: points * 2 }, (_, i) => {
    const r = i % 2 === 0 ? outer : inner;
    const a = (Math.PI * i) / points - Math.PI / 2;
    return `${(16 + r * Math.cos(a)).toFixed(2)},${(16 + r * Math.sin(a)).toFixed(2)}`;
  }).join(" ");
}

const smallStar = star(5, 6.2, 2.6);
/** A chevron band `half` wide each side of the middle, its point at (16, y + 4.2). */
const chevronAt = (y: number, half: number) =>
  `${16 - half},${y} 16,${y + 4.2} ${16 + half},${y} ${16 + half},${y + 3} 16,${y + 7.2} ${16 - half},${y + 3}`;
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

/**
 * Grandmaster's kabuto, the samurai war helmet, face on: crescent horns, dome, brim, and the cheek
 * guards either side of a face mask. It narrows toward the chin, as the shield does.
 */
const kabuto = [
  "M16 13 C10.6 12.2 6.2 8.4 5 2 C7.8 6.6 11.4 9 16 9.4 C20.6 9 24.2 6.6 27 2 C25.8 8.4 21.4 12.2 16 13 Z",
  "M7.6 18.4 C7.8 15.6 9 13.6 10.8 12.4 C12.4 13.4 14.2 14 16 14.2 C17.8 14 19.6 13.4 21.2 12.4 C23 13.6 24.2 15.6 24.4 18.4 Z",
  "M5.8 19.5 H26.2 L24.8 22 H7.2 Z",
  "M7.2 23.1 H11.8 V29 L6 26 Z",
  "M24.8 23.1 H20.2 V29 L26 26 Z",
  "M13 23.1 H19 V28.4 L16 31 L13 28.4 Z",
];

/** How much each emblem grows to fill the shield. */
const scale: Record<string, number> = {
  iron: 2.1,
  bronze: 2.15,
  silver: 2.1,
  gold: 2.1,
  platinum: 2.2,
  diamond: 1.3,
  master: 1.42,
  grandmaster: 1.4,
  legend: 2,
};

/** A rank's emblem alone, centered on 0,0 for RankCrest to mount. Takes the parent's `fill`. */
export function RankEmblem({ rank }: { rank: string | null }) {
  return (
    <g transform={`scale(${scale[rank ?? ""] ?? 2.1}) translate(-16 -16)`}>
      {emblem(rank)}
    </g>
  );
}

function emblem(rank: string | null): ReactNode {
  switch (rank) {
    case "diamond":
      // A cut stone: the crown's three facets, then the pavilion's, with gaps where they meet.
      return (
        <>
          <path d="M8.6 5 H14.4 L10.6 11.2 H3.6 Z" />
          <path d="M16 5.6 L19.6 11.2 H12.4 Z" />
          <path d="M17.6 5 H23.4 L28.4 11.2 H21.4 Z" />
          <path d="M3.4 12.6 H10.4 L14.4 25.8 Z" />
          <path d="M11.9 12.6 H20.1 L16 27.4 Z" />
          <path d="M21.6 12.6 H28.6 L17.6 25.8 Z" />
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
      return kabuto.map((d) => <path key={d} d={d} />);
    case "legend":
      return [7.2, 12.2, 17.2].map((y, i) => (
        <polygon key={y} points={chevronAt(y, 6.2 - i * 0.6)} />
      ));
    default:
      return monMark(rank);
  }
}
