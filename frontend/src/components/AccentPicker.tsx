import { Check } from "lucide-react";
import { useId, type ReactNode } from "react";
import { RankCrest } from "@/components/RankCrest";
import { rankAccent, unlockedRanks, useRanks } from "@/lib/ranks";
import { ACCENTS, useAccent, type Accent, type RankTheme } from "@/lib/theme";

const text = {
  legend: "Color",
  unlocked: "Colors you've unlocked",
  names: {
    rank: "Your rank",
    mono: "Mono",
    purple: "Purple",
    blue: "Blue",
    rose: "Rose",
  } satisfies Record<(typeof ACCENTS)[number], string>,
};

/** Each theme's button color (--color-accent-fill in theme.css); your rank's shows its badge. */
const swatches: Record<(typeof ACCENTS)[number], string> = {
  rank: "var(--color-card)",
  mono: "linear-gradient(135deg, #171717 50%, #ffffff 50%)",
  purple: "#5b3fd6",
  blue: "#0969da",
  rose: "#d02670",
};

type Option = {
  value: Accent;
  name: string;
  color: string;
  badge?: ReactNode;
};

/**
 * The app's color theme, on native radio buttons (arrow keys move between them). The chosen one
 * has a check and its name is written out, so color is never the only signal. "Your rank",
 * the default, takes the household's rank's colors and changes with it. Under the themes are the
 * colors of the ranks the household has held; a rank it hasn't isn't shown at all. It sits under
 * the Light / Dark / System control in the profile menu.
 */
export function AccentPicker() {
  const [accent, choose] = useAccent();
  const ranks = useRanks().data;
  const group = useId();
  const themes = ACCENTS.map((value): Option => ({
    value,
    name: text.names[value],
    color: swatches[value],
    badge:
      value === "rank" ? (
        <RankCrest rank={ranks?.rank ?? null} size="sm" />
      ) : undefined,
  }));
  const unlocked = unlockedRanks(ranks).map((rank): Option => ({
    value: `rank-${rank}` satisfies RankTheme,
    name: ranks?.ladder?.find((r) => r.key === rank)?.name ?? rank,
    color: rankAccent(rank),
  }));
  // A rank color this household hasn't unlocked is dropped for "Your rank" (see followRank).
  const chosen =
    [...themes, ...unlocked].find((option) => option.value === accent) ??
    themes[0];
  const swatch = ({ value, name, color, badge }: Option) => (
    <label
      key={value}
      title={name}
      style={{ background: color }}
      className="relative grid size-7 place-items-center rounded-full border border-ink/15 has-checked:outline-2 has-checked:outline-offset-2 has-checked:outline-ink/40 has-focus-visible:outline-2 has-focus-visible:outline-offset-2 has-focus-visible:outline-ink"
    >
      <input
        type="radio"
        name={group}
        value={value}
        checked={chosen.value === value}
        onChange={() => choose(value)}
        aria-label={name}
        className="sr-only"
      />
      {badge && (
        <span className="col-start-1 row-start-1 grid scale-75 place-items-center">
          {badge}
        </span>
      )}
      {chosen.value === value && (
        // On its own dark disc, so it shows on every swatch.
        <span
          aria-hidden
          className={`grid size-4 place-items-center rounded-full bg-black text-white ${badge ? "absolute -right-1.5 -bottom-1.5" : ""}`}
        >
          <Check className="size-3" strokeWidth={3} />
        </span>
      )}
    </label>
  );
  return (
    <fieldset>
      <legend className="sr-only">{text.legend}</legend>
      <p
        aria-hidden
        className="mb-1.5 flex justify-between text-sm text-ink/70"
      >
        <span>{text.legend}</span>
        <span>{chosen.name}</span>
      </p>
      <div className="flex flex-wrap gap-3">{themes.map(swatch)}</div>
      {unlocked.length > 0 && (
        <>
          <p className="mt-3 mb-1.5 text-sm text-ink/70">{text.unlocked}</p>
          <div className="flex flex-wrap gap-3">{unlocked.map(swatch)}</div>
        </>
      )}
    </fieldset>
  );
}
