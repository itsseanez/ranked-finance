import { RankMedal } from "@/components/RankMedal";

/** One woven ring: a wavy line around the dial, repeated `strands` times, each turned a little. */
type Weave = { radius: number; swing: number; waves: number; strands: number };

/** A closed curve around 50,50 whose distance from the middle swings in and out. */
function wave({ radius, swing, waves }: Weave): string {
  const steps = waves * 10;
  const points = Array.from({ length: steps }, (_, i) => {
    const a = (2 * Math.PI * i) / steps;
    const r = radius + swing * Math.cos(waves * a);
    return `${(50 + r * Math.cos(a)).toFixed(2)} ${(50 + r * Math.sin(a)).toFixed(2)}`;
  });
  return `M${points.join("L")}Z`;
}

const ring = (waves: number, strands: number): Weave => ({
  radius: 34.2,
  swing: 3,
  waves,
  strands,
});
const rosette = (waves: number, strands: number): Weave => ({
  radius: 20,
  swing: 10.4,
  waves,
  strands,
});

/** The engraving gets finer and fuller with each rank, so the later ones look harder won. */
const engravings: Record<string, Weave[]> = {
  iron: [{ radius: 34.2, swing: 1.3, waves: 48, strands: 2 }],
  bronze: [ring(20, 2)],
  silver: [ring(24, 3)],
  gold: [ring(24, 3), rosette(8, 3)],
  platinum: [ring(24, 4), rosette(6, 5)],
  diamond: [ring(28, 4), rosette(8, 5)],
  master: [ring(28, 4), rosette(12, 5)],
  grandmaster: [ring(32, 4), rosette(10, 7)],
  legend: [ring(36, 4), rosette(12, 8)],
};
const drawn = Object.fromEntries(
  Object.entries(engravings).map(([rank, weaves]) => [
    rank,
    weaves.map((weave) => ({ ...weave, d: wave(weave) })),
  ]),
);

/**
 * A rank's badge: a struck coin with a milled edge and an enamel dial, engraved with guilloché, the
 * woven line work of banknotes, stock certificates, and watch dials. Until it's `earned`
 * it is only the engraver's drawing, and earning the rank strikes it in metal. Decorative: the rank's name is
 * always written beside it. Colors come from `.rank-own` in theme.css.
 */
export function RankCoin({
  rank,
  earned,
}: {
  rank: string | null;
  earned: boolean;
}) {
  return (
    <span
      className={`rank-coin relative grid size-[72px] shrink-0 place-items-center rounded-full @min-[30rem]:size-24 ${earned ? "rank-coin-struck" : "rank-coin-drawing"}`}
    >
      {earned && (
        <span className="rank-coin-dial absolute inset-[9%] rounded-full" />
      )}
      <svg
        viewBox="0 0 100 100"
        className="absolute inset-0"
        fill="none"
        aria-hidden
      >
        {/* The milled edge: 120 short cuts across the rim. */}
        <circle
          cx="50"
          cy="50"
          r="47.8"
          pathLength="240"
          strokeDasharray="1 1"
          strokeWidth="3"
          className="rank-coin-mill"
        />
        <circle
          cx="50"
          cy="50"
          r="40.5"
          strokeWidth="0.9"
          className="rank-coin-lip"
        />
        <g className="rank-coin-engraving" strokeWidth="0.5">
          {(drawn[rank ?? ""] ?? []).flatMap(({ d, waves, strands }, w) =>
            Array.from({ length: strands }, (_, i) => (
              <path
                key={`${w}-${i}`}
                d={d}
                transform={`rotate(${(360 / waves / strands) * i} 50 50)`}
              />
            )),
          )}
        </g>
      </svg>
      <RankMedal rank={rank} size="lg" faint={!earned} />
    </span>
  );
}
