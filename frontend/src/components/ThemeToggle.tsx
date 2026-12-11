import { Monitor, Moon, Sun, type LucideIcon } from "lucide-react";
import { useId } from "react";
import { useThemeChoice, type ThemeChoice } from "@/lib/theme";

const text = {
  legend: "Theme",
  options: { light: "Light", dark: "Dark", system: "Match system" },
  compact: (current: string) => `Theme: ${current}. Change theme`,
};

const options: { value: ThemeChoice; icon: LucideIcon }[] = [
  { value: "light", icon: Sun },
  { value: "dark", icon: Moon },
  { value: "system", icon: Monitor },
];

/** The order the compact button steps through. */
const cycle: Record<ThemeChoice, ThemeChoice> = {
  system: "light",
  light: "dark",
  dark: "system",
};

/**
 * Light, Dark, or Match system. Full width it's a three-part control on native radio buttons (so
 * arrow keys move between them); `compact` is one icon button that steps through the three, for
 * the collapsed sidebar.
 */
export function ThemeToggle({ compact = false }: { compact?: boolean }) {
  const [choice, choose] = useThemeChoice();
  const name = useId();

  if (compact) {
    const current = options.find((option) => option.value === choice)!;
    const label = text.compact(text.options[choice]);
    return (
      <button
        type="button"
        onClick={() => choose(cycle[choice])}
        aria-label={label}
        title={label}
        className="flex h-11 items-center rounded-[10px] px-[11px] text-ink/70 hover:bg-ink/5 hover:text-ink focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
      >
        <current.icon className="size-[18px]" aria-hidden />
      </button>
    );
  }

  const selected = options.findIndex((option) => option.value === choice);
  return (
    <fieldset className="relative flex rounded-[10px] bg-ink/5 p-1">
      <legend className="sr-only">{text.legend}</legend>
      {/* One pill behind the three options, sliding to the chosen one (a third of the width each). */}
      <span
        aria-hidden
        className="absolute inset-y-1 left-1 w-[calc((100%-0.5rem)/3)] rounded-lg bg-card shadow-sm transition-transform duration-200 ease-out motion-reduce:transition-none"
        style={{ transform: `translateX(${selected * 100}%)` }}
      />
      {options.map(({ value, icon: Icon }) => (
        <label
          key={value}
          title={text.options[value]}
          className="flex-1 cursor-pointer"
        >
          <input
            type="radio"
            name={name}
            value={value}
            checked={choice === value}
            onChange={() => choose(value)}
            aria-label={text.options[value]}
            className="peer sr-only"
          />
          <span className="relative flex h-8 items-center justify-center rounded-lg text-ink/70 peer-checked:text-ink peer-focus-visible:outline-2 peer-focus-visible:outline-offset-1 peer-focus-visible:outline-accent hover:text-ink">
            <Icon className="size-4" aria-hidden />
          </span>
        </label>
      ))}
    </fieldset>
  );
}
