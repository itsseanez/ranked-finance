import { Monitor, Moon, Sun, type LucideIcon } from "lucide-react";
import { SegmentedControl } from "@/components/SegmentedControl";
import { useThemeChoice, type ThemeChoice } from "@/lib/theme";

const text = {
  legend: "Theme",
  options: { light: "Light", dark: "Dark", system: "System" },
};

const options: { value: ThemeChoice; icon: LucideIcon }[] = [
  { value: "light", icon: Sun },
  { value: "dark", icon: Moon },
  { value: "system", icon: Monitor },
];

/**
 * Light, Dark, or System (match the OS): a three-part control on native radio buttons (so arrow
 * keys move between them), shown as icons with each label kept as its accessible name and tooltip,
 * and a white pill on the current choice. It sits in the profile menu (the rail's and the phone
 * menu's).
 */
export function ThemeToggle() {
  const [choice, choose] = useThemeChoice();

  return (
    <SegmentedControl
      legend={text.legend}
      className="w-full"
      value={choice}
      onChange={choose}
      iconOnly
      options={options.map(({ value, icon }) => ({
        value,
        icon,
        label: text.options[value],
      }))}
    />
  );
}
