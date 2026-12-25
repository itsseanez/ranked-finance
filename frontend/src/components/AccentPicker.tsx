import { Check } from "lucide-react";
import { useId } from "react";
import { RankCrest } from "@/components/RankCrest";
import { useRanks } from "@/lib/ranks";
import { ACCENTS, useAccent, type Accent } from "@/lib/theme";

const text = {
  legend: "Color",
  names: {
    rank: "Your rank",
    gold: "Gold",
    mono: "Mono",
    purple: "Purple",
    blue: "Blue",
    rose: "Rose",
  } satisfies Record<Accent, string>,
};

/** Each accent's button color (--color-accent-fill in theme.css); your rank's shows its badge. */
const swatches: Record<Accent, string> = {
  rank: "var(--color-card)",
  gold: "#b8913f",
  mono: "linear-gradient(135deg, #171717 50%, #ffffff 50%)",
  purple: "#5b3fd6",
  blue: "#0969da",
  rose: "#d02670",
};

/**
 * The app's color theme, on native radio buttons (arrow keys move between them). The chosen one
 * has a check and its name is written out, so color is never the only signal. "Your rank",
 * the default, takes the household's rank's colors and changes with it. It sits under the Light / Dark / System control in the profile menu.
 */
export function AccentPicker() {
  const [accent, choose] = useAccent();
  const rank = useRanks().data?.rank ?? null;
  const group = useId();
  return (
    <fieldset>
      <legend className="sr-only">{text.legend}</legend>
      <p
        aria-hidden
        className="mb-1.5 flex justify-between text-sm text-ink/70"
      >
        <span>{text.legend}</span>
        <span>{text.names[accent]}</span>
      </p>
      <div className="flex justify-between">
        {ACCENTS.map((option) => (
          <label
            key={option}
            title={text.names[option]}
            style={{ background: swatches[option] }}
            className="relative grid size-7 place-items-center rounded-full border border-ink/15 has-checked:outline-2 has-checked:outline-offset-2 has-checked:outline-ink/40 has-focus-visible:outline-2 has-focus-visible:outline-offset-2 has-focus-visible:outline-ink"
          >
            <input
              type="radio"
              name={group}
              value={option}
              checked={accent === option}
              onChange={() => choose(option)}
              aria-label={text.names[option]}
              className="sr-only"
            />
            {option === "rank" && (
              <span className="col-start-1 row-start-1 grid scale-75 place-items-center">
                <RankCrest rank={rank} size="sm" />
              </span>
            )}
            {accent === option && (
              // On its own dark disc, so it shows on every swatch.
              <span
                aria-hidden
                className={`grid size-4 place-items-center rounded-full bg-black text-white ${option === "rank" ? "absolute -right-1.5 -bottom-1.5" : ""}`}
              >
                <Check className="size-3" strokeWidth={3} />
              </span>
            )}
          </label>
        ))}
      </div>
    </fieldset>
  );
}
