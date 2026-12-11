import { Monitor, Moon, Sun, type LucideIcon } from "lucide-react";
import { SegmentedControl } from "@/components/SegmentedControl";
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

  return (
    <SegmentedControl
      legend={text.legend}
      iconOnly
      className="w-full"
      value={choice}
      onChange={choose}
      options={options.map(({ value, icon }) => ({
        value,
        icon,
        label: text.options[value],
      }))}
    />
  );
}
