import { Check } from "lucide-react";
import { useId } from "react";
import { ColorWheel } from "@/components/ColorWheel";
import { ACCENTS, useAccent, type Accent } from "@/lib/theme";

const text = {
  legend: "Color",
  names: {
    gold: "Gold",
    mono: "Mono",
    purple: "Purple",
    blue: "Blue",
    rose: "Rose",
    custom: "Custom",
  } satisfies Record<Accent, string>,
};

/** Each accent's button color (--color-accent-fill in theme.css). */
const swatches: Record<Accent, string> = {
  gold: "#b8913f",
  mono: "linear-gradient(135deg, #0a0a0a 50%, #fafafa 50%)",
  purple: "#5b3fd6",
  blue: "#4f6bb5",
  rose: "#be185d",
  custom: "conic-gradient(#f00, #ff0, #0f0, #0ff, #00f, #f0f, #f00)",
};

/**
 * The app's accent color, on native radio buttons (arrow keys move between them). The chosen one
 * has a check and its name is written out, so color is never the only signal. Custom opens a color
 * wheel. It sits under the
 * Light / Dark / System control in the profile menu.
 */
export function AccentPicker() {
  const { accent, custom, choose, chooseCustom } = useAccent();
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
            className="grid size-7 place-items-center rounded-full border border-ink/15 has-checked:outline-2 has-checked:outline-offset-2 has-checked:outline-ink/40 has-focus-visible:outline-2 has-focus-visible:outline-offset-2 has-focus-visible:outline-ink"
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
              // On its own dark disc, so it shows on every swatch.
              <span
                aria-hidden
                className="grid size-4 place-items-center rounded-full bg-black text-white"
              >
                <Check className="size-3" strokeWidth={3} />
              </span>
            )}
          </label>
        ))}
      </div>
      {accent === "custom" && (
        <div className="mt-4">
          <ColorWheel value={custom} onChange={chooseCustom} />
        </div>
      )}
    </fieldset>
  );
}
