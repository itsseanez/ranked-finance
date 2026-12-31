import { useEffect, useLayoutEffect, useRef, useState } from "react";
import { BulkTagBar } from "@/components/BulkTagBar";
import { TransactionRowView } from "@/components/TransactionRowView";
import { card } from "@/components/styles";
import {
  transactionSearch,
  useReportTransactions,
  type DrillTarget,
} from "@/features/reports/api";
import { text } from "@/features/reports/text";
import { dayItems } from "@/features/reports/transaction-days";
import type { ReportParams } from "@/features/reports/url-state";
import { useCategories } from "@/lib/categories";
import { messageFor } from "@/lib/errors";
import { formatDate, formatMoney } from "@/lib/money";
import {
  pageOffsetOf,
  usePageScroller,
  usePageVirtualizer,
} from "@/lib/page-scroll";
import { useRowSelection } from "@/lib/row-selection";

/** Load the next page once the last rendered line is this close to the end. */
const LOAD_AHEAD = 10;

function DayHeading({
  date,
  total,
  currency,
  first,
}: {
  date: string;
  total: string;
  currency: string;
  first: boolean;
}) {
  const positive = Number(total) > 0;
  return (
    <div className={first ? "" : "pt-4"}>
      <div className="flex items-baseline justify-between gap-4 rounded-t-2xl border border-line bg-ink/[0.03] px-5 py-3">
        <h3 className="text-sm font-semibold">
          {date ? formatDate(date) : ""}
        </h3>
        <span
          className={`shrink-0 text-sm font-semibold tabular-nums ${
            positive ? "text-gain" : ""
          }`}
        >
          {formatMoney(total, currency, { signed: true })}
        </span>
      </div>
    </div>
  );
}

/**
 * The transactions behind a report tab (or what a chart click narrowed it to), grouped by day with
 * each day's signed total. Scrolls with the page through `usePageVirtualizer` and fetches the next
 * page near the end. Changing a category or tags refreshes the report and Summary behind it, while this
 * list keeps its rows (and the changed row's offer and focus) until the period, filters, tab, or
 * narrowing changes.
 */
export function ReportTransactions({
  params,
  target,
  currency,
  enabled = true,
}: {
  params: ReportParams;
  target: DrillTarget;
  currency: string;
  enabled?: boolean;
}) {
  const query = useReportTransactions(params, target, enabled);
  const categories = useCategories();
  const listRef = useRef<HTMLDivElement>(null);
  const scroller = usePageScroller();
  const [scrollMargin, setScrollMargin] = useState(0);
  const listKey = transactionSearch(params, target).toString();
  const selection = useRowSelection(listKey);
  // Keyed to the current query so switching period, filters, tab, or narrowing clears the offer
  // without an effect.
  const [prompted, setPrompted] = useState<{ key: string; id: string } | null>(
    null,
  );

  const items = query.data ? dayItems(query.data.pages) : [];
  const hasItems = items.length > 0;

  // Charts and peer cards above the list can resize after mount (async loads, expanding tables,
  // view switches), so measure both in layout and whenever main changes height.
  useLayoutEffect(() => {
    const element = listRef.current;
    if (!element) return;
    const measure = () => {
      const next = pageOffsetOf(element, scroller);
      setScrollMargin((prev) =>
        Math.round(next) !== Math.round(prev) ? next : prev,
      );
    };
    measure();
    const observed = element.closest("main") ?? document.body;
    const observer =
      typeof ResizeObserver === "undefined"
        ? null
        : new ResizeObserver(measure);
    observer?.observe(observed);
    window.addEventListener("resize", measure);
    return () => {
      observer?.disconnect();
      window.removeEventListener("resize", measure);
    };
  }, [query.isPending, hasItems, scroller, listKey]);

  const virtualizer = usePageVirtualizer({
    count: items.length,
    estimateSize: (index) =>
      items[index]?.type === "day" ? (index === 0 ? 46 : 62) : 73,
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
        {text.transactions.failed} {messageFor(query.error)}
      </p>
    );
  }
  if (items.length === 0) {
    return (
      <p className={`${card} px-5 py-4 text-[15px] text-ink/70`}>
        {text.transactions.empty}
      </p>
    );
  }

  return (
    <div>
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
              {item.type === "day" ? (
                <DayHeading
                  date={item.date}
                  total={item.total}
                  currency={currency}
                  first={virtual.index === 0}
                />
              ) : (
                <TransactionRowView
                  row={item.row}
                  categories={categories.data}
                  lastInGroup={item.lastInGroup}
                  showDate={false}
                  prompted={
                    prompted?.key === listKey &&
                    item.row.id != null &&
                    prompted.id === item.row.id
                  }
                  selected={selection.ids.has(item.row.id ?? "")}
                  onToggleSelect={() =>
                    item.row.id && selection.toggle(item.row.id)
                  }
                  onChanged={() => {
                    if (item.row.id) {
                      setPrompted({ key: listKey, id: item.row.id });
                    }
                  }}
                  onDismiss={() => setPrompted(null)}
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
