import { X } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { CategorySelect } from "@/components/CategorySelect";
import {
  useSetCategory,
  type CategoryGroup,
  type TransactionRow,
} from "@/lib/categories";
import { messageFor } from "@/lib/errors";

const text = {
  categoryFor: (name: string) => `Category for ${name}`,
  uncategorized: "Uncategorized",
  alwaysPrompt: (name: string) => `Do this for every “${name}”?`,
  always: "Always do this",
  dismiss: "Dismiss",
  alwaysDone: (name: string, category: string) =>
    `Done: every “${name}” is now ${category}.`,
};

type TransactionCategoryProps = {
  row: TransactionRow;
  categories: CategoryGroup[];
  /** True when this row was the last one changed; only that row offers "Always do this". */
  prompted: boolean;
  /** Called after a change saves, so the list can move the prompt to this row. */
  onChanged: () => void;
  onDismiss: () => void;
};

/** The category just saved, and the transaction it was saved on. */
type Picked = { rowId: string; key: string; name: string };

const linkButton =
  "rounded px-1 font-medium text-accent hover:underline focus-visible:outline-2 focus-visible:outline-offset-1 focus-visible:outline-accent disabled:opacity-60";

/**
 * A transaction's category (Account detail, Reports drill-downs): the picker, then, after a change, an offer to file every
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
  const picker = useRef<HTMLButtonElement>(null);
  // The focused button disappears when Always succeeds, so focus goes back to the picker.
  useEffect(() => {
    if (done) picker.current?.focus();
  }, [done]);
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
          setPicked({
            rowId: row.id ?? "",
            key: categoryKey,
            name: nameOf(categoryKey),
          });
          setDone(false);
          if (canAlways) onChanged();
        },
        // Never offer "Always" for a category the user just tried to move away from.
        onError: () => setPicked(null),
      },
    );
  };

  const always = () => {
    if (!picked || picked.rowId !== row.id || setCategory.isPending) return;
    setCategory.mutate(
      { id: row.id, categoryKey: picked.key, alwaysForMerchant: true },
      { onSuccess: () => setDone(true) },
    );
  };

  // The list reuses this component by position, so the pick must belong to this transaction.
  const showPrompt =
    prompted && canAlways && picked !== null && picked.rowId === row.id;

  const dismiss = () => {
    onDismiss();
    picker.current?.focus();
  };

  return (
    <>
      <CategorySelect
        ref={picker}
        aria-label={text.categoryFor(name)}
        className="-ml-1 max-w-full rounded-md bg-transparent px-1 py-0.5 text-[13px] text-ink/70 hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-offset-1 focus-visible:outline-accent disabled:opacity-60"
        categories={categories}
        // A list that isn't refetched after the change (a Reports drill-down) still shows the pick.
        value={
          picked !== null && picked.rowId === row.id
            ? picked.key
            : (row.categoryKey ?? "")
        }
        placeholder={text.uncategorized}
        disabled={setCategory.isPending}
        onChange={change}
      />
      {showPrompt && (
        // <output> is announced as a status message, so screen readers hear the offer.
        <output className="flex flex-wrap items-center gap-x-2 text-[13px] text-ink/70">
          {done ? (
            text.alwaysDone(name, picked.name)
          ) : (
            <>
              <span>{text.alwaysPrompt(name)}</span>
              <button
                type="button"
                className={linkButton}
                disabled={setCategory.isPending}
                onClick={always}
              >
                {text.always}
              </button>
              <button
                type="button"
                aria-label={text.dismiss}
                className="grid size-6 place-items-center rounded text-ink/60 hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-accent"
                onClick={dismiss}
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
