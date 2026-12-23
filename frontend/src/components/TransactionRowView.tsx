import { TransactionCategory } from "@/components/TransactionCategory";
import { TransactionMark } from "@/components/TransactionMark";
import { badge } from "@/components/styles";
import type { CategoryGroup, TransactionRow } from "@/lib/categories";
import { formatMoney, formatShortDate } from "@/lib/money";

const text = {
  pending: "Pending",
};

/**
 * One transaction in a list under a month heading: date, mark, name, its category (changed in
 * place), and the amount. Account detail and the Reports drill-down both list rows with it.
 */
export function TransactionRowView({
  row,
  categories,
  lastInMonth,
  prompted,
  onChanged,
  onDismiss,
}: {
  row: TransactionRow;
  categories: CategoryGroup[] | undefined;
  /** The month's last row closes the month's rounded box. */
  lastInMonth: boolean;
  /** True when this row was the last one changed; only it offers "Always do this". */
  prompted: boolean;
  onChanged: () => void;
  onDismiss: () => void;
}) {
  const name = row.merchant?.trim() || row.description?.trim() || "";
  const amount = row.amount ?? "0";
  const moneyIn = Number(amount) > 0;
  return (
    <div
      className={`flex items-center gap-4 border-x border-b border-line bg-card px-5 py-3 ${
        lastInMonth ? "rounded-b-2xl" : ""
      }`}
    >
      <span className="w-14 shrink-0 text-sm text-ink/70 tabular-nums">
        {row.date && formatShortDate(row.date)}
      </span>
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
        {categories && row.id && (
          <TransactionCategory
            row={row}
            categories={categories}
            prompted={prompted}
            onChanged={onChanged}
            onDismiss={onDismiss}
          />
        )}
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
