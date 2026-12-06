import { useId, useState } from "react";
import { FormError } from "@/components/Field";
import { inputClass, primaryButton } from "@/components/styles";
import {
  useSetCategory,
  type CategoryGroup,
  type TransactionRow,
} from "@/features/money/api";
import { formatAmount, formatDate } from "@/features/money/format";
import { text } from "@/features/money/text";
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
  const checkId = useId();
  const merchant = row.merchant?.trim() || row.merchantKey?.trim() || "";
  const canAlways = Boolean(row.merchantKey?.trim());
  const description = row.description ?? "";

  return (
    <li className="flex flex-col gap-3 rounded-2xl border border-line bg-card p-4">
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
        <select
          aria-label={text.uncategorized.categoryFor(description)}
          className={inputClass}
          value={categoryKey}
          onChange={(event) => setCategoryKey(event.target.value)}
        >
          <option value="">{text.uncategorized.choose}</option>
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
    </li>
  );
}
