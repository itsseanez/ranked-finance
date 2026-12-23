import { Monitor, Moon, Sun, type LucideIcon } from "lucide-react";
import { SegmentedControl } from "@/components/SegmentedControl";
import { useThemeChoice, type ThemeChoice } from "@/lib/theme";

const text = {
  legend: "Theme",
  options: { light: "Light", dark: "Dark", system: "Match system" },
};

const options: { value: ThemeChoice; icon: LucideIcon }[] = [
  { value: "light", icon: Sun },
  { value: "dark", icon: Moon },
  { value: "system", icon: Monitor },
];

/**
 * Light, Dark, or Match system: a three-part control on native radio buttons (so arrow keys move
 * between them), with a white pill on the current choice. It sits in the profile menu (the rail's
 * and the phone menu's).
 */
export function ThemeToggle() {
  const [choice, choose] = useThemeChoice();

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
