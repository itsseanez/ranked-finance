import { useEffect, useLayoutEffect, useRef, useState } from "react";
import { BulkTagBar } from "@/components/BulkTagBar";
import { TransactionRowView } from "@/components/TransactionRowView";
import { card, secondaryButton } from "@/components/styles";
import {
  useAccountTransactions,
  type MonthFlow,
  type TagFilter,
} from "@/features/accounts/api";
import { text } from "@/features/accounts/text";
import {
  transactionItems,
  type TransactionItem,
} from "@/features/accounts/transaction-items";
import { useCategories } from "@/lib/categories";
import { messageFor } from "@/lib/errors";
import { formatMoney, formatMonth } from "@/lib/money";
import {
  pageOffsetOf,
  usePageScroller,
  usePageVirtualizer,
} from "@/lib/page-scroll";
import { useRowSelection } from "@/lib/row-selection";

/** Load the next page once the last rendered line is this close to the end. */
const LOAD_AHEAD = 10;
/** How long the row the command bar opened stays tinted. */
const HIGHLIGHT_MS = 2000;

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
      <div className="flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1 rounded-t-2xl border border-line bg-ink/[0.03] px-5 py-4">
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

/**
 * One account's transactions, newest first, under a heading per month with that month's money in
 * and out. More load as the page scrolls; only the lines on screen are rendered.
 */
export function TransactionList({
  accountId,
  q,
  tagFilter,
  currency,
  around,
  highlightId,
  onHighlightEnd,
  onShowLatest,
}: {
  accountId: string;
  q: string;
  tagFilter: TagFilter;
  currency: string;
  /** A transaction id to open the list at (from the command bar). */
  around?: string;
  /** The row to scroll to and mark; cleared once its moment is over. */
  highlightId?: string;
  /** Called once the highlighted row has been shown for its moment. */
  onHighlightEnd?: () => void;
  /** Drops `around`: the list reloads from the newest transaction (the caller moves focus). */
  onShowLatest?: () => void;
}) {
  const query = useAccountTransactions(accountId, q, around, tagFilter);
  const categories = useCategories();
  const listRef = useRef<HTMLDivElement>(null);
  const scroller = usePageScroller();
  // The list's distance from the top of the page, so the page's scroll lines up with the items.
  const [scrollMargin, setScrollMargin] = useState(0);
  useLayoutEffect(() => {
    const element = listRef.current;
    if (element) setScrollMargin(pageOffsetOf(element, scroller));
  }, [query.isPending, scroller]);

  const items: TransactionItem[] = query.data
    ? transactionItems(query.data.pages)
    : [];
  const selection = useRowSelection(
    JSON.stringify([accountId, q, around, tagFilter]),
  );
  // The last row whose category or tags changed; only it offers "Always do this".
  const [promptedId, setPromptedId] = useState<string | null>(null);
  const virtualizer = usePageVirtualizer({
    count: items.length,
    // Their real heights (the first month heading has no top padding): a wrong guess shifts the
    // list as rows are measured, so Back lands off.
    estimateSize: (index) =>
      items[index]?.type === "month" ? (index === 0 ? 58 : 78) : 73,
    overscan: 8,
    scrollMargin,
  });
  const virtualItems = virtualizer.getVirtualItems();
  const lastRendered = virtualItems.at(-1)?.index ?? -1;

  const highlightIndex = highlightId
    ? items.findIndex(
        (item) => item.type === "row" && item.row.id === highlightId,
      )
    : -1;
  const { scrollToIndex } = virtualizer;
  useEffect(() => {
    if (highlightIndex >= 0) scrollToIndex(highlightIndex, { align: "center" });
  }, [highlightIndex, scrollToIndex]);
  // The moment starts once the row is on the page, not when the page is asked for.
  const rowShown = highlightIndex >= 0;
  useEffect(() => {
    if (!rowShown || !onHighlightEnd) return;
    const timer = setTimeout(onHighlightEnd, HIGHLIGHT_MS);
    return () => clearTimeout(timer);
  }, [rowShown, onHighlightEnd]);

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
      <p className={`${card} px-5 py-4 text-[15px] text-ink/70`}>
        {tagFilter.tagIds.length > 0 || tagFilter.untagged
          ? text.transactions.noTagMatches
          : q
            ? text.transactions.noMatches(q)
            : text.transactions.empty}
      </p>
    );
  }

  return (
    <div>
      {around && onShowLatest && (
        <button
          type="button"
          className={`${secondaryButton} mb-3`}
          onClick={onShowLatest}
        >
          {text.transactions.showLatest}
        </button>
      )}
      <div
        ref={listRef}
        tabIndex={-1}
        className="relative w-full focus:outline-none"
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
                <TransactionRowView
                  row={item.row}
                  categories={categories.data}
                  lastInGroup={item.lastInMonth}
                  prompted={item.row.id != null && promptedId === item.row.id}
                  highlighted={
                    highlightId != null && item.row.id === highlightId
                  }
                  selected={selection.ids.has(item.row.id ?? "")}
                  onToggleSelect={() =>
                    item.row.id && selection.toggle(item.row.id)
                  }
                  onChanged={() => setPromptedId(item.row.id ?? null)}
                  onDismiss={() => setPromptedId(null)}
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
      <BulkTagBar
        rows={items.flatMap((item) =>
          item.type === "row" && selection.ids.has(item.row.id ?? "")
            ? [item.row]
            : [],
        )}
        onClear={() => {
          selection.clear();
          listRef.current?.focus({ preventScroll: true });
        }}
      />
    </div>
  );
}
