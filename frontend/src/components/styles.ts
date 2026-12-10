/** Shared looks for buttons and form controls, used by every feature's dialogs and forms. */

export const primaryButton =
  "inline-flex h-11 items-center justify-center gap-2 rounded-xl bg-accent px-5 text-[15px] font-semibold text-white hover:bg-accent/90 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:opacity-60";
export const secondaryButton =
  "inline-flex h-11 items-center justify-center rounded-xl border border-line bg-card px-5 text-[15px] font-medium hover:bg-black/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:opacity-60";
export const dangerButton =
  "inline-flex h-11 items-center justify-center rounded-xl bg-debt px-5 text-[15px] font-semibold text-white hover:bg-debt/90 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:opacity-60";
export const inputClass =
  "h-11 w-full rounded-xl border border-line bg-card px-3 text-[15px] focus-visible:outline-2 focus-visible:outline-offset-1 focus-visible:outline-accent aria-invalid:border-debt";

/** A small pill with text (never color alone). Add a border and text color for its tone. */
export const badge =
  "inline-flex items-center gap-1 rounded-full border px-2.5 py-0.5 text-xs font-medium";

/** A compact button for inline answers on a card or a dialog row (Yes, No, Reopen). */
export const smallButton =
  "inline-flex h-8 items-center justify-center rounded-lg border border-line bg-card px-3 text-[13px] font-medium hover:bg-black/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:opacity-60";

/** A text link in the accent color: pointer, and the words themselves darken on hover. */
export const textLink =
  "cursor-pointer rounded text-sm font-medium text-accent hover:text-accent-dark focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent";
