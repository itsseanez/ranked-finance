import {
  Banknote,
  BriefcaseBusiness,
  CalendarDays,
  Car,
  Clock,
  HandCoins,
  Percent,
  type LucideIcon,
} from "lucide-react";
import { badge } from "@/components/styles";

/** The small capitals over each card on the Plan page and Settings, Income. */
export const cardHeading =
  "text-xs font-semibold tracking-wider text-ink/70 uppercase";

/** A fact in a pill: a word, no state. */
export const quietPill = `${badge} whitespace-nowrap border-line bg-ink/[0.03] text-ink/75`;
/** Good news in a pill, always with words. */
export const gainPill = `${badge} border-gain/30 bg-gain/[0.08] text-gain-strong tabular-nums`;
/** textLink at caption size. */
export const smallLink =
  "rounded text-xs font-medium text-accent underline decoration-accent-line underline-offset-4 hover:text-accent-dark focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent";
/** The square behind a leading icon. */
export const iconTile =
  "grid size-9 shrink-0 place-items-center rounded-xl border border-line bg-accent-tint text-ink/80";

const typeIcons: Record<string, LucideIcon> = {
  salary: BriefcaseBusiness,
  hourly: Clock,
  tips: HandCoins,
  commission: Percent,
  per_diem: CalendarDays,
  gig: Car,
};
export const payTypeIcon = (type: string | undefined): LucideIcon =>
  typeIcons[type ?? ""] ?? Banknote;
