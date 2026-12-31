/** Shared looks for buttons and form controls, used by every feature's dialogs and forms. */

export const primaryButton =
  "inline-flex h-11 items-center justify-center gap-2 rounded-xl bg-accent-fill px-5 text-[15px] font-semibold text-on-accent hover:bg-accent-fill/90 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:opacity-60";
export const secondaryButton =
  "inline-flex h-11 items-center justify-center rounded-xl border border-line bg-card px-5 text-[15px] font-medium hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:opacity-60";
export const dangerButton =
  "inline-flex h-11 items-center justify-center rounded-xl bg-debt-fill px-5 text-[15px] font-semibold text-white hover:bg-debt-fill/90 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:opacity-60";
const control =
  "rounded-xl border border-line bg-card px-3 text-[15px] focus-visible:outline-2 focus-visible:outline-offset-1 focus-visible:outline-accent aria-invalid:border-debt";
export const inputClass = `h-11 w-full ${control}`;
/** A select that sits in a row beside other things, as wide as its choices. */
export const compactSelect = `h-9 w-auto ${control}`;

/** A small pill with text (never color alone). Add a border and text color for its tone. */
export const badge =
  "inline-flex items-center gap-1 rounded-full border px-2.5 py-0.5 text-xs font-medium";

/** A compact button for inline answers on a card or a dialog row (Yes, No, Reopen). */
export const smallButton =
  "inline-flex h-8 items-center justify-center rounded-lg border border-line bg-card px-3 text-[13px] font-medium hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:opacity-60";

/** A text link in the accent color, underlined in gold: it's black in light mode, so the line is what marks it. */
export const textLink =
  "cursor-pointer rounded text-sm font-medium text-accent underline decoration-accent-line underline-offset-4 hover:text-accent-dark focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent";

/** A compact accent-outlined action, like the mockups' "+ Add an asset": card headers, hint actions. */
export const accentButton =
  "inline-flex h-8 shrink-0 items-center justify-center gap-1 rounded-lg border border-accent bg-card px-3 text-[13px] font-medium text-accent hover:bg-accent-tint focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:cursor-default disabled:opacity-60";

/** A borderless button that tints on hover: the accounts panel's "+" row. */
/** A header toolbar button (Reports' Saved reports, Filters, Save, Print): one height and style. */
export const toolbarButton =
  "inline-flex h-10 shrink-0 items-center justify-center gap-1.5 rounded-xl border border-line bg-card px-3.5 text-sm font-medium hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:opacity-60";
export const ghostButton =
  "inline-flex h-8 shrink-0 items-center justify-center gap-1 rounded-lg px-2 text-[13px] font-medium text-ink/70 hover:bg-ink/5 hover:text-ink focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent";

/** A dialog's back arrow and X: icon-only, a 32px target, with a visible focus ring. */
export const dialogIconButton =
  "grid size-8 shrink-0 place-items-center rounded-lg text-ink/70 hover:bg-accent-tint hover:text-ink focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:cursor-not-allowed disabled:opacity-60";

/**
 * Cards are flat: a border on the card background, never a shadow. Shadows are kept for layers
 * that float above the page (menus `shadow-lg`, dialogs and panels `shadow-xl`), so elevation
 * always means "this sits on top". cardFrame is for a card whose background changes with state.
 */
export const cardFrame = "rounded-2xl border border-line";
export const card = `${cardFrame} bg-card`;
/** An empty card that invites adding something (Home's Property & other before any asset). */
export const cardDashed =
  "rounded-2xl border border-dashed border-ink/40 bg-card";
