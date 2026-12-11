import { useWindowVirtualizer } from "@tanstack/react-virtual";
import { useEffect, useLayoutEffect, useRef, useState } from "react";
import { CategorySelect } from "@/components/CategorySelect";
import { TransactionMark } from "@/components/TransactionMark";
import { badge } from "@/components/styles";
import {
  useAccountTransactions,
  type MonthFlow,
} from "@/features/accounts/api";
import { text } from "@/features/accounts/text";
import {
  transactionItems,
  type TransactionItem,
} from "@/features/accounts/transaction-items";
import {
  useCategories,
  useSetCategory,
  type CategoryGroup,
  type TransactionRow,
} from "@/lib/categories";
import { messageFor } from "@/lib/errors";
import { formatMoney, formatMonth, formatShortDate } from "@/lib/money";

/** Load the next page once the last rendered line is this close to the end. */
const LOAD_AHEAD = 10;

function MonthHeading({
  month,
  flow,
  currency,
  first,
}: {
  month: string;
  flow: MonthFlow | undefined;
  /** The account's; every row of one account shares it. */
  currency: string;
  first: boolean;
}) {
  const t = text.transactions.monthFlow;
  return (
    <div className={first ? "" : "pt-5"}>
      <div className="flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1 rounded-t-2xl border border-line bg-black/[0.03] px-5 py-4">
        <h2 className="text-base font-semibold">{formatMonth(month)}</h2>
        {flow && (
          <p className="text-sm text-ink/70">
            {t.in}{" "}
            <span className="font-medium text-gain tabular-nums">
              {formatMoney(flow.moneyIn ?? "0", currency, { cents: true })}
            </span>
            {t.separator}
            {t.out}{" "}
            <span className="font-medium text-ink tabular-nums">
              {formatMoney(flow.moneyOut ?? "0", currency, { cents: true })}
            </span>
          </p>
        )}
      </div>
    </div>
  );
}

function Row({
  row,
  categories,
  lastInMonth,
}: {
  row: TransactionRow;
  categories: CategoryGroup[] | undefined;
  lastInMonth: boolean;
}) {
  const setCategory = useSetCategory();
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
              {text.transactions.pending}
            </span>
          )}
        </div>
        {categories && row.id && (
          <CategorySelect
            aria-label={text.transactions.categoryFor(name)}
            className="-ml-1 max-w-full rounded-md bg-transparent px-1 py-0.5 [--select-inset:0.25rem] text-[13px] text-ink/70 hover:bg-black/5 focus-visible:outline-2 focus-visible:outline-offset-1 focus-visible:outline-accent disabled:opacity-60"
            categories={categories}
            value={row.categoryKey ?? ""}
            placeholder={text.transactions.uncategorized}
            disabled={setCategory.isPending}
            onChange={(categoryKey) => {
              if (!categoryKey || !row.id) return;
              setCategory.mutate({
                id: row.id,
                categoryKey,
                alwaysForMerchant: false,
              });
            }}
          />
        )}
        {setCategory.isError && (
          <p role="alert" className="text-[13px] text-debt">
            {messageFor(setCategory.error)}
          </p>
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

/**
 * One account's transactions, newest first, under a heading per month with that month's money in
 * and out. Pages load as the window scrolls; only the lines on screen are rendered.
 */
export function TransactionList({
  accountId,
  q,
  currency,
}: {
  accountId: string;
  q: string;
  currency: string;
}) {
  const query = useAccountTransactions(accountId, q);
  const categories = useCategories();
  const listRef = useRef<HTMLDivElement>(null);
  // The list's distance from the top of the page, so the window's scroll lines up with the items.
  const [scrollMargin, setScrollMargin] = useState(0);
  useLayoutEffect(() => {
    const element = listRef.current;
    if (element) {
      setScrollMargin(element.getBoundingClientRect().top + window.scrollY);
    }
  }, [query.isPending]);

  const items: TransactionItem[] = query.data
    ? transactionItems(query.data.pages)
    : [];
  // This build has no React Compiler, so there's no memoization for the virtualizer to defeat.
  // oxlint-disable-next-line react/incompatible-library
  const virtualizer = useWindowVirtualizer({
    count: items.length,
    estimateSize: (index) => (items[index]?.type === "month" ? 76 : 64),
    overscan: 8,
    scrollMargin,
  });
  const virtualItems = virtualizer.getVirtualItems();
  const lastRendered = virtualItems.at(-1)?.index ?? -1;

  const { hasNextPage, isFetchingNextPage, fetchNextPage } = query;
  useEffect(() => {
    if (
      hasNextPage &&
      !isFetchingNextPage &&
      lastRendered >= items.length - LOAD_AHEAD
    ) {
      void fetchNextPage();
    }
  }, [
    hasNextPage,
    isFetchingNextPage,
    fetchNextPage,
    lastRendered,
    items.length,
  ]);

  if (query.isPending) {
    return <p className="text-sm text-ink/70">{text.transactions.loading}</p>;
  }
  if (query.isError) {
    return (
      <p role="alert" className="text-sm text-debt">
        {messageFor(query.error)}
      </p>
    );
  }
  if (items.length === 0) {
    return (
      <p className="rounded-2xl border border-line bg-card px-5 py-4 text-[15px] text-ink/70">
        {q ? text.transactions.noMatches(q) : text.transactions.empty}
      </p>
    );
  }

  return (
    <div>
      <div
        ref={listRef}
        className="relative w-full"
        style={{ height: virtualizer.getTotalSize() }}
      >
        {virtualItems.map((virtual) => {
          const item = items[virtual.index];
          return (
            <div
              key={virtual.key}
              data-index={virtual.index}
              ref={virtualizer.measureElement}
              className="absolute top-0 left-0 w-full"
              style={{
                transform: `translateY(${virtual.start - scrollMargin}px)`,
              }}
            >
              {item.type === "month" ? (
                <MonthHeading
                  month={item.month}
                  flow={item.flow}
                  currency={currency}
                  first={virtual.index === 0}
                />
              ) : (
                <Row
                  row={item.row}
                  categories={categories.data}
                  lastInMonth={item.lastInMonth}
                />
              )}
            </div>
          );
        })}
      </div>
      {isFetchingNextPage && (
        <p className="mt-3 text-sm text-ink/70">
          {text.transactions.loadingMore}
        </p>
      )}
    </div>
  );
}
