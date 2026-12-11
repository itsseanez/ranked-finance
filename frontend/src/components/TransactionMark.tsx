import { categoryLook } from "@/components/category-icons";

type TransactionMarkProps = {
  /** The transaction's category, like `food.groceries`; none shows a neutral tag. */
  categoryKey?: string | null;
};

/**
 * A tile beside a transaction showing its category's icon. Decorative: the category is always
 * written as text next to it.
 */
export function TransactionMark({ categoryKey }: TransactionMarkProps) {
  const { Icon, background, foreground } = categoryLook(categoryKey);
  return (
    <span
      className="grid size-9 shrink-0 place-items-center rounded-lg"
      style={{ backgroundColor: background, color: foreground }}
      aria-hidden
    >
      <Icon className="size-5" />
    </span>
  );
}
