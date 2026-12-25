import type { CSSProperties } from "react";
import { rankEngravings } from "@/components/rank-engravings";
import { rankAccent } from "@/lib/ranks";

/**
 * A rank banner's watermark: the engraving from the rank's own crest, oversized and faint, running
 * off the right edge. Put it first inside a `rank-banner` that is `relative isolate
 * overflow-hidden`; it sits behind everything else. Decorative.
 */
export function RankBannerArt({ rank }: { rank: string | null | undefined }) {
  const engraving = rankEngravings[rank ?? ""];
  if (!engraving) return null;
  return (
    <svg
      viewBox="0 0 100 100"
      className="rank-own rank-banner-art pointer-events-none absolute top-1/2 -right-24 -z-10 size-96 -translate-y-1/2"
      style={{ "--rank-accent": rankAccent(rank) } as CSSProperties}
      fill="none"
      strokeWidth="0.3"
      aria-hidden
    >
      <path d={engraving} />
    </svg>
  );
}
