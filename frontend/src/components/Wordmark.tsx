/**
 * The app's wordmark: "Ranked" in the text color and "Finance." in the accent purple, bold and
 * slightly tight. The caller sets the size. Screen readers hear "Ranked Finance." The crown mark
 * is only the browser-tab icon (public/favicon.svg), never shown in the app.
 */
export function Wordmark({ className = "" }: { className?: string }) {
  return (
    <span
      className={`font-bold tracking-[-0.02em] whitespace-nowrap ${className}`}
    >
      Ranked <span className="text-accent">Finance.</span>
    </span>
  );
}
