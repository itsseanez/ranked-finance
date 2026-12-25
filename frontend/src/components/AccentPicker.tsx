import { Check } from "lucide-react";
import { useId } from "react";
import { ACCENTS, useAccent, type Accent } from "@/lib/theme";

const text = {
  legend: "Color",
  names: {
    gold: "Gold",
    purple: "Purple",
    blue: "Blue",
    teal: "Teal",
    rose: "Rose",
  } satisfies Record<Accent, string>,
};

/** Each accent's button color (--color-accent-fill in theme.css). */
const swatches: Record<Accent, string> = {
  gold: "#b8913f",
  purple: "#5b3fd6",
  blue: "#4f6bb5",
  teal: "#0e7490",
  rose: "#be185d",
};

/**
 * The app's accent color, on native radio buttons (arrow keys move between them). The chosen one
 * has a check and its name is written out, so color is never the only signal. It sits under the
 * Light / Dark / System control in the profile menu.
 */
export function AccentPicker() {
  const [accent, choose] = useAccent();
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
            style={{ backgroundColor: swatches[option] }}
            className="grid size-9 place-items-center rounded-full border border-ink/15 has-checked:outline-2 has-checked:outline-offset-2 has-checked:outline-ink/40 has-focus-visible:outline-2 has-focus-visible:outline-offset-2 has-focus-visible:outline-ink"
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
            {accent === option && (
              <Check
                aria-hidden
                className={`size-4 ${option === "gold" ? "text-black" : "text-white"}`}
              />
            )}
          </label>
        ))}
      </div>
    </fieldset>
  );
}
