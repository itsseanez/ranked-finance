import type { SelectHTMLAttributes } from "react";
import { KINDS, kindLabels } from "@/lib/account-kinds";

type KindSelectProps = Omit<
  SelectHTMLAttributes<HTMLSelectElement>,
  "value" | "onChange" | "children"
> & {
  value: string;
  onChange: (kind: string) => void;
  /**
   * Shown instead of the kind while it's unconfirmed (for example "Confirm type"), so choosing
   * any kind, the guessed one included, confirms it.
   */
  placeholder?: string;
};

/** A select of account kinds. */
export function KindSelect({
  value,
  onChange,
  placeholder,
  ...props
}: KindSelectProps) {
  return (
    <select
      {...props}
      value={placeholder ? "" : value}
      onChange={(e) => onChange(e.target.value)}
    >
      {placeholder && (
        <option value="" disabled>
          {placeholder}
        </option>
      )}
      {KINDS.map((kind) => (
        <option key={kind} value={kind}>
          {kindLabels[kind]}
        </option>
      ))}
    </select>
  );
}
