/**
 * The words in a donut's hole: the total, or while a slice is hovered that slice's name, amount,
 * and share, so hovering never covers the total with a popup. Hidden from screen readers: the
 * list beside the donut has every figure.
 */
export function DonutCentre({
  label,
  amount,
  share,
  size = "base",
}: {
  label: string;
  amount: string;
  share?: string;
  size?: "base" | "lg";
}) {
  return (
    <figcaption
      aria-hidden
      className="pointer-events-none absolute inset-0 grid place-content-center px-[18%] text-center"
    >
      <span className="truncate text-xs text-ink/70">{label}</span>
      <span
        className={`font-semibold tabular-nums ${size === "lg" ? "text-lg" : "text-base"}`}
      >
        {amount}
      </span>
      {share && (
        <span className="text-xs text-ink/70 tabular-nums">{share}</span>
      )}
    </figcaption>
  );
}
