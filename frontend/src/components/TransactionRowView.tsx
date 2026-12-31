import { TagPicker } from "@/components/TagPicker";
import { TransactionCategory } from "@/components/TransactionCategory";
import { TransactionMark } from "@/components/TransactionMark";
import { badge } from "@/components/styles";
import { useCanEdit } from "@/lib/can-edit";
import type { CategoryGroup, TransactionRow } from "@/lib/categories";
import { formatMoney, formatShortDate } from "@/lib/money";

const text = {
  pending: "Pending",
  uncategorized: "Uncategorized",
  /** A transfer whose other side is someone else's private account: no name, no balance. */
  movedToPrivate: "Moved to a private account",
  fromPrivate: "From a private account",
  select: (name: string) => `Select ${name}`,
};

/** The category's name, for a guest, who sees it but can't change it. */
function categoryName(groups: CategoryGroup[], key: string | undefined) {
  if (!key) return text.uncategorized;
  for (const group of groups)
    for (const category of group.categories ?? [])
      if (category.key === key) return category.name ?? key;
  return key;
}

/**
 * One transaction in a list under a month or day heading: an optional checkbox (to tag many at once),
 * optional date, mark, name, its category and tags (changed in place), and the amount. Account detail and Reports both list rows with it.
 */
export function TransactionRowView({
  row,
  categories,
  lastInGroup,
  showDate = true,
  prompted,
  highlighted = false,
  selected = false,
  onToggleSelect,
  onChanged,
  onDismiss,
}: {
  row: TransactionRow;
  categories: CategoryGroup[] | undefined;
  /** The group's last row closes its rounded box. */
  lastInGroup: boolean;
  /** False when the heading above already names the day. */
  showDate?: boolean;
  /** True when this row was the last one changed; only it offers "Always do this". */
  prompted: boolean;
  /** The row the command bar opened: tinted for a moment, and marked for assistive tech too. */
  highlighted?: boolean;
  /** Whether the row is ticked for bulk tagging. */
  selected?: boolean;
  /** Adds the checkbox; guests, who can't tag, never see one. */
  onToggleSelect?: () => void;
  onChanged: () => void;
  onDismiss: () => void;
}) {
  const name = row.merchant?.trim() || row.description?.trim() || "";
  const amount = row.amount ?? "0";
  const moneyIn = Number(amount) > 0;
  const canEdit = useCanEdit();
  // The direction comes from the sign: money out went to the private account, money in came from it.
  const privateTransfer =
    row.transferCounterpart === "private"
      ? moneyIn
        ? text.fromPrivate
        : text.movedToPrivate
      : null;
  return (
    <div
      aria-current={highlighted ? "true" : undefined}
      className={`flex items-center gap-4 border-x border-b border-line px-5 py-3 transition-colors ${
        highlighted ? "bg-accent-tint" : "bg-card"
      } ${lastInGroup ? "rounded-b-2xl" : ""}`}
    >
      {onToggleSelect && canEdit && (
        <input
          type="checkbox"
          checked={selected}
          onChange={onToggleSelect}
          aria-label={text.select(name)}
          className="size-4 shrink-0 accent-accent focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
        />
      )}
      {showDate && (
        <span className="w-14 shrink-0 text-sm text-ink/70 tabular-nums">
          {row.date && formatShortDate(row.date)}
        </span>
      )}
      <TransactionMark
        categoryKey={row.categoryKey}
        merchantLogoId={row.merchantLogoId}
        merchantLogoColor={row.merchantLogoColor}
      />
      <div className="min-w-0 flex-1">
        <div className="flex flex-wrap items-center gap-2">
          <span className="truncate text-[15px]">{name}</span>
          {row.pending && (
            <span className={`${badge} border-line bg-card text-ink/70`}>
              {text.pending}
            </span>
          )}
        </div>
        <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
          {privateTransfer ? (
            // A matched transfer is never spending or income; the label says where the money went.
            <p className="text-[13px] text-ink/70">{privateTransfer}</p>
          ) : categories && row.id && !canEdit ? (
            <p className="text-[13px] text-ink/70">
              {categoryName(categories, row.categoryKey)}
            </p>
          ) : (
            categories &&
            row.id && (
              <TransactionCategory
                row={row}
                categories={categories}
                prompted={prompted}
                onChanged={onChanged}
                onDismiss={onDismiss}
              />
            )
          )}
          <TagPicker
            key={row.id}
            row={row}
            prompted={prompted}
            onChanged={onChanged}
            onDismiss={onDismiss}
          />
        </div>
      </div>
      <span
        className={`shrink-0 text-[15px] font-semibold tabular-nums ${
          moneyIn ? "text-gain" : ""
        }`}
      >
        {formatMoney(amount, row.currency ?? "USD", { signed: true })}
      </span>
    </div>
  );
}
