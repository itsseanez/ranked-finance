import type { CSSProperties } from "react";
import type { LucideIcon } from "lucide-react";

const sizes = {
  sm: { tile: "size-7 rounded-[8px]", icon: "size-4" },
  md: { tile: "size-8 rounded-[9px]", icon: "size-[17px]" },
  lg: { tile: "size-9 rounded-[10px]", icon: "size-[18px]" },
};

/**
 * An icon on a tonal tile: a faint tint of the item's color with a hairline ring, the glyph in the
 * color itself (deepened in light mode, lifted in dark mode; see `.icon-tile` in theme.css). Quiet
 * enough to sit on the monochrome cards, so color is a signal rather than a sticker. Decorative:
 * whatever it sits beside names the item in text.
 */
export function IconTile({
  Icon,
  color,
  size = "md",
}: {
  Icon: LucideIcon;
  /** The item's color, `#rrggbb` (its category group, debt or asset type). */
  color: string;
  size?: keyof typeof sizes;
}) {
  const s = sizes[size];
  return (
    <span
      aria-hidden
      className={`icon-tile grid shrink-0 place-items-center ${s.tile}`}
      style={{ "--tile": color } as CSSProperties}
    >
      <Icon className={s.icon} strokeWidth={1.75} />
    </span>
  );
}
