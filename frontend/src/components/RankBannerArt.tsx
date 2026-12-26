import type { CSSProperties } from "react";
import { rankPatterns } from "@/components/rank-patterns";
import { rankAccent } from "@/lib/ranks";

/**
 * A rank banner's background: the rank's own pattern, oversized and faint, running off the right
 * edge and gone before it reaches most of the words. Put it first inside a `rank-banner` that is
 * `relative isolate overflow-hidden`; it sits behind everything else. Decorative.
 */
export function RankBannerArt({ rank }: { rank: string | null | undefined }) {
  const pattern = rankPatterns[rank ?? ""];
  if (!pattern) return null;
  return (
    <svg
      viewBox="0 0 100 100"
      className="rank-own rank-banner-art pointer-events-none absolute top-1/2 -right-24 -z-10 size-96 -translate-y-1/2"
      style={{ "--rank-accent": rankAccent(rank) } as CSSProperties}
      aria-hidden
    >
      <path d={pattern.front} />
      {pattern.back && <path d={pattern.back} opacity="0.5" />}
    </svg>
  );
}
