import { Star } from "lucide-react";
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
  const color = rank ? rankColors[rank] : "#57534E";
  return (
    <span
      aria-hidden
      className={`inline-flex shrink-0 items-center justify-center rounded-full ${sizes[size]} ${faint ? "opacity-40" : ""}`}
      style={
        rank
          ? { backgroundColor: color }
          : { border: `2px solid ${color}`, backgroundColor: "transparent" }
      }
    >
      <Star
        className={stars[size]}
        style={rank ? { color: "#fff" } : { color }}
        strokeWidth={2}
        fill="none"
      />
    </span>
  );
}
