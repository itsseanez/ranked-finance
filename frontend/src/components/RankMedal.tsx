import { Star } from "lucide-react";
import type { CSSProperties } from "react";
import { rankColors } from "@/lib/ranks";

type RankMedalProps = {
  /** The rank key; null draws the empty, outlined medal of an unranked person. */
  rank: string | null;
  size?: "sm" | "md" | "lg";
  /** A locked rank is drawn faint; the state word beside it carries the meaning. */
  faint?: boolean;
};

const sizes = { sm: "size-6", md: "size-9", lg: "size-11" };
const stars = { sm: "size-3.5", md: "size-5", lg: "size-6" };

/** A small circle with a star. Decorative: the rank's name is always written next to it. */
export function RankMedal({
  rank,
  size = "md",
  faint = false,
}: RankMedalProps) {
  const color = rank ? rankColors[rank] : "var(--color-medal-iron)";
  // Legend's medal is the ink color, so its star is the card color; every other star is white.
  const star = rank === "legend" ? "var(--color-card)" : "#fff";
  if (!rank) {
    return (
      <span
        aria-hidden
        className={`inline-flex shrink-0 items-center justify-center rounded-full ${sizes[size]} ${faint ? "opacity-40" : ""}`}
        style={{ border: `2px solid ${color}` }}
      >
        <Star
          className={stars[size]}
          style={{ color }}
          strokeWidth={2}
          fill="none"
        />
      </span>
    );
  }
  // rank-medal (styles/theme.css): solid with a white star in light mode, tonal in dark mode. The
  // colors travel as CSS variables so the dark variants can be mixed from them.
  return (
    <span
      aria-hidden
      className={`rank-medal inline-flex shrink-0 items-center justify-center rounded-full ${sizes[size]} ${faint ? "rank-medal-faint opacity-40" : ""}`}
      style={{ "--medal": color, "--medal-star": star } as CSSProperties}
    >
      <Star
        className={`rank-medal-star ${stars[size]}`}
        strokeWidth={2}
        fill="none"
      />
    </span>
  );
}
