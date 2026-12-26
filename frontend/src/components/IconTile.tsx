const sizes = {
  sm: { tile: "size-7 rounded-[8px]", picture: "size-[18px]" },
  md: { tile: "size-8 rounded-[9px]", picture: "size-[21px]" },
  lg: { tile: "size-9 rounded-[10px]", picture: "size-[23px]" },
};

/**
 * A color picture on a tile in the theme's tint, so it changes with the rank or chosen theme.
 * Decorative: whatever it sits beside names the item in text.
 */
export function IconTile({
  picture,
  size = "md",
}: {
  /** From categoryLook or picture(). */
  picture: string;
  size?: keyof typeof sizes;
}) {
  const s = sizes[size];
  return (
    <span
      aria-hidden
      className={`grid shrink-0 place-items-center bg-accent-tint ${s.tile}`}
    >
      <img src={picture} alt="" draggable={false} className={s.picture} />
    </span>
  );
}
