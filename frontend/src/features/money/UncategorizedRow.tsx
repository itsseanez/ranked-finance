import { useId, useState } from "react";
import { CategorySelect } from "@/components/CategorySelect";
import { FormError } from "@/components/Field";
import { inputClass, primaryButton } from "@/components/styles";
import type { TransactionRow } from "@/features/money/api";
import { formatAmount, formatDate } from "@/features/money/format";
import { text } from "@/features/money/text";
import { useCanEdit } from "@/lib/can-edit";
import { useSetCategory, type CategoryGroup } from "@/lib/categories";
import { messageFor } from "@/lib/errors";

/** Only leaf categories are options; the API already leaves Uncategorized out (it can't be set). */
export function UncategorizedRow({
  row,
  categories,
}: {
  row: TransactionRow;
  categories: CategoryGroup[];
}) {
  const [categoryKey, setCategoryKey] = useState("");
  const [always, setAlways] = useState(false);
  const setCategory = useSetCategory();
  // A guest sees what's waiting for a category but can't file it.
  const canEdit = useCanEdit();
  const checkId = useId();
  const merchant = row.merchant?.trim() || row.merchantKey?.trim() || "";
  const canAlways = Boolean(row.merchantKey?.trim());
  const description = row.description ?? "";

  return (
    <li className="flex flex-col gap-3 border-t border-line p-4 first:border-t-0">
      <div className="flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1">
        <div className="min-w-0">
          <p className="truncate text-[15px] font-medium">{description}</p>
          <p className="text-sm text-ink/70">
            {row.date && formatDate(row.date)}
            {" · "}
            {row.accountName}
            {row.pending && ` · ${text.uncategorized.pending}`}
          </p>
        </div>
        <p className="text-[15px] font-semibold tabular-nums">
          {formatAmount(row)}
        </p>
      </div>
      {canEdit && (
        <form
          className="flex flex-col gap-3"
          onSubmit={(event) => {
            event.preventDefault();
            if (!categoryKey || !row.id) return;
            setCategory.mutate({
              id: row.id,
              categoryKey,
              alwaysForMerchant: canAlways && always,
            });
          }}
        >
          <CategorySelect
            aria-label={text.uncategorized.categoryFor(description)}
            className={inputClass}
            categories={categories}
            value={categoryKey}
            onChange={setCategoryKey}
            placeholder={text.uncategorized.choose}
          />
          {categoryKey && (
            <div className="flex flex-wrap items-center gap-x-5 gap-y-3">
              {canAlways && (
                <label
                  htmlFor={checkId}
                  className="flex items-center gap-2 text-sm"
                >
                  <input
                    id={checkId}
                    type="checkbox"
                    className="size-5 accent-accent focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
                    checked={always}
                    onChange={(event) => setAlways(event.target.checked)}
                  />
                  {text.uncategorized.always(merchant)}
                </label>
              )}
              <button
                type="submit"
                className={`${primaryButton} ml-auto`}
                disabled={setCategory.isPending}
              >
                {setCategory.isPending
                  ? text.uncategorized.saving
                  : text.uncategorized.save}
              </button>
            </div>
          )}
          <FormError
            message={setCategory.isError ? messageFor(setCategory.error) : null}
          />
        </form>
      )}
    </li>
  );
}
