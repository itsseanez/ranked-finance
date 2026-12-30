/**
 * The height of the shell's top row: the rail's logo and the side panel's tab switch (All / Assets
 * / Debts) each sit in a row this tall, both starting at the top of the screen with their contents
 * centered, so their vertical centers always line up. Change it here and both move together.
 */
export const shellHeaderRow = "flex h-[76px] shrink-0 items-center";

/**
 * From this width the shell shows its rail and columns; below it is the phone layout, with a top
 * bar. Card layouts split web and phone at the same width, so both read it from here.
 */
export const DESKTOP_MEDIA_QUERY = "(min-width: 900px)";
