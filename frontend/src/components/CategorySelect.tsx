import type { SelectHTMLAttributes } from "react";
import type { CategoryGroup } from "@/lib/categories";

type CategorySelectProps = Omit<
  SelectHTMLAttributes<HTMLSelectElement>,
  "value" | "onChange" | "children"
> & {
  categories: CategoryGroup[];
  /** The chosen category's key; "" (or a key not in the list) shows the placeholder. */
  value: string;
  /** Called with "" when the placeholder is chosen. */
  onChange: (categoryKey: string) => void;
  /** Shown while nothing that can be chosen is selected ("Choose a category", "Uncategorized"). */
  placeholder: string;
};

/** A select of leaf categories, grouped under their parents. */
export function CategorySelect({
  categories,
  value,
  onChange,
  placeholder,
  ...props
}: CategorySelectProps) {
  const known = categories.some((group) =>
    group.categories?.some((category) => category.key === value),
  );
  return (
    <select
      {...props}
      value={known ? value : ""}
      onChange={(event) => onChange(event.target.value)}
    >
      <option value="">{placeholder}</option>
      {categories.map((group) => (
        <optgroup key={group.key} label={group.name}>
          {group.categories?.map((category) => (
            <option key={category.key} value={category.key}>
              {category.name}
            </option>
          ))}
        </optgroup>
      ))}
    </select>
  );
}
