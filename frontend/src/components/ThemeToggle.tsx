import { SegmentedControl } from "@/components/SegmentedControl";
import { useThemeChoice, type ThemeChoice } from "@/lib/theme";

const text = {
  legend: "Theme",
  options: { light: "Light", dark: "Dark", system: "System" },
};

const choices: ThemeChoice[] = ["light", "dark", "system"];

/**
 * Light, Dark, or System (match the OS): a three-part control on native radio buttons (so arrow
 * keys move between them), with visible labels and a white pill on the current choice. It sits in
 * the profile menu (the rail's and the phone menu's).
 */
export function ThemeToggle() {
  const [choice, choose] = useThemeChoice();

  return (
    <SegmentedControl
      legend={text.legend}
      className="w-full"
      value={choice}
      onChange={choose}
      options={choices.map((value) => ({ value, label: text.options[value] }))}
    />
  );
}
