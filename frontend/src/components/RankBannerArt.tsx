import type { CSSProperties } from "react";
import { coinArt, dialPath } from "@/components/coin-art";
import { rankAccent } from "@/lib/ranks";

/** Each coin's line drawing without its insignia, as one string. */
const drawings = Object.fromEntries(
  Object.entries(coinArt).map(([rank, art]) => [
    rank,
    {
      edge: dialPath(art) + art.cuts,
      lines: [...art.engraving, ...(art.middle ?? [])].join(""),
    },
  ]),
);

/**
 * A rank banner's watermark: the rank's own coin engraving, oversized and faint, running off the
 * right edge. Put it first inside a `rank-banner` that is `relative isolate overflow-hidden`; it
 * sits behind everything else. Decorative.
 */
export function RankBannerArt({ rank }: { rank: string | null | undefined }) {
  const drawing = drawings[rank ?? ""];
  if (!drawing) return null;
  return (
    <svg
      viewBox="0 0 100 100"
      className="rank-own rank-banner-art pointer-events-none absolute top-1/2 -right-24 -z-10 size-96 -translate-y-1/2"
      style={{ "--rank-accent": rankAccent(rank) } as CSSProperties}
      fill="none"
      aria-hidden
    >
      <path d={drawing.lines} strokeWidth="0.3" />
      <path d={drawing.edge} strokeWidth="0.5" />
    </svg>
  );
}
