/**
 * The app's wordmark: "Ranked" in the text color and "Finance." in the accent color, set in Sora
 * ExtraBold (800) and slightly tight (`font-logo`, self-hosted). The caller sets the size. `compact` is "RF." for the 72px rail. Screen readers
 * hear "Ranked Finance." either way. The browser-tab icon (public/favicon.svg) is the same "RF." mark
 * as outlined paths, so it needs no font.
 */
export function Wordmark({
  className = "",
  compact = false,
}: {
  className?: string;
  compact?: boolean;
}) {
  if (compact) {
    return (
      <span
        className={`font-logo font-extrabold tracking-[-0.03em] whitespace-nowrap ${className}`}
      >
        <span aria-hidden>
          R<span className="text-accent-line">F.</span>
        </span>
        <span className="sr-only">Ranked Finance.</span>
      </span>
    );
  }
  return (
    <span
      className={`font-logo font-extrabold tracking-[-0.03em] whitespace-nowrap ${className}`}
    >
      Ranked <span className="text-accent-line">Finance.</span>
    </span>
  );
}
