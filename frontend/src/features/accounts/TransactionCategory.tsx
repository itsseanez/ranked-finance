import { X } from "lucide-react";
import { useState } from "react";
import { CategorySelect } from "@/components/CategorySelect";
import { text } from "@/features/accounts/text";
import {
  useSetCategory,
  type CategoryGroup,
  type TransactionRow,
} from "@/lib/categories";
import { messageFor } from "@/lib/errors";

type TransactionCategoryProps = {
  row: TransactionRow;
  categories: CategoryGroup[];
  /** True when this row was the last one changed; only that row offers "Always do this". */
  prompted: boolean;
  /** Called after a change saves, so the list can move the prompt to this row. */
  onChanged: () => void;
  onDismiss: () => void;
};

type Picked = { key: string; name: string };

const linkButton =
  "rounded px-1 font-medium text-accent hover:underline focus-visible:outline-2 focus-visible:outline-offset-1 focus-visible:outline-accent disabled:opacity-60";

/**
 * A row's category on Account detail: the picker, then, after a change, an offer to file every
 * transaction from the same merchant the same way ("Always do this", which saves a rule).
 */
export function TransactionCategory({
  row,
  categories,
  prompted,
  onChanged,
  onDismiss,
}: TransactionCategoryProps) {
  const setCategory = useSetCategory();
  const [picked, setPicked] = useState<Picked | null>(null);
  const [done, setDone] = useState(false);
  const name = row.merchant?.trim() || row.description?.trim() || "";
  const canAlways = Boolean(row.merchantKey?.trim());

  const nameOf = (key: string) =>
    categories
      .flatMap((group) => group.categories ?? [])
      .find((category) => category.key === key)?.name ?? key;

  const change = (categoryKey: string) => {
    if (!categoryKey || !row.id) return;
    setCategory.mutate(
      { id: row.id, categoryKey, alwaysForMerchant: false },
      {
        onSuccess: () => {
          setPicked({ key: categoryKey, name: nameOf(categoryKey) });
          setDone(false);
          if (canAlways) onChanged();
        },
      },
    );
  };

  const always = () => {
    if (!picked || !row.id || setCategory.isPending) return;
    setCategory.mutate(
      { id: row.id, categoryKey: picked.key, alwaysForMerchant: true },
      { onSuccess: () => setDone(true) },
    );
  };

  const showPrompt = prompted && canAlways && picked !== null;

  return (
    <>
      <CategorySelect
        aria-label={text.transactions.categoryFor(name)}
        className="-ml-1 max-w-full rounded-md bg-transparent px-1 py-0.5 text-[13px] text-ink/70 hover:bg-black/5 focus-visible:outline-2 focus-visible:outline-offset-1 focus-visible:outline-accent disabled:opacity-60"
        categories={categories}
        value={row.categoryKey ?? ""}
        placeholder={text.transactions.uncategorized}
        disabled={setCategory.isPending}
        onChange={change}
      />
      {showPrompt && (
        // <output> is announced as a status message, so screen readers hear the offer.
        <output className="flex flex-wrap items-center gap-x-2 text-[13px] text-ink/70">
          {done ? (
            text.transactions.alwaysDone(name, picked.name)
          ) : (
            <>
              <span>{text.transactions.alwaysPrompt(name)}</span>
              <button
                type="button"
                className={linkButton}
                disabled={setCategory.isPending}
                onClick={always}
              >
                {text.transactions.always}
              </button>
              <button
                type="button"
                aria-label={text.transactions.dismiss}
                className="grid size-6 place-items-center rounded text-ink/60 hover:bg-black/5 focus-visible:outline-2 focus-visible:outline-accent"
                onClick={onDismiss}
              >
                <X aria-hidden className="size-3.5" />
              </button>
            </>
          )}
        </output>
      )}
      {setCategory.isError && (
        <p role="alert" className="text-[13px] text-debt">
          {messageFor(setCategory.error)}
        </p>
      )}
    </>
  );
}
