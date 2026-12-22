import { X } from "lucide-react";
import { useVirtualizer } from "@tanstack/react-virtual";
import { useEffect, useRef, useState } from "react";
import { Modal } from "@/components/Modal";
import { TransactionRowView } from "@/components/TransactionRowView";
import { useReportTransactions } from "@/features/reports/api";
import type { Drill } from "@/features/reports/drill";
import { text } from "@/features/reports/text";
import { useCategories, type TransactionRow } from "@/lib/categories";
import { messageFor } from "@/lib/errors";
import { formatMonth } from "@/lib/money";

/** Load the next page once the last rendered line is this close to the end. */
const LOAD_AHEAD = 10;

type Item =
  | { type: "month"; month: string }
  | { type: "row"; row: TransactionRow; lastInMonth: boolean };

/** The rows with a heading before each month, as Account detail lists them. */
function items(rows: TransactionRow[]): Item[] {
  const out: Item[] = [];
  let current: string | null = null;
  for (const row of rows) {
    const month = (row.date ?? "").slice(0, 7);
    if (month !== current) {
      const previous = out.at(-1);
      if (previous?.type === "row") previous.lastInMonth = true;
      out.push({ type: "month", month });
      current = month;
    }
    out.push({ type: "row", row, lastInMonth: false });
  }
  const last = out.at(-1);
  if (last?.type === "row") last.lastInMonth = true;
  return out;
}

function TransactionsBehind({ drill }: { drill: Drill }) {
  const query = useReportTransactions(drill.params, drill.target);
  const categories = useCategories();
  const scroller = useRef<HTMLDivElement>(null);
  const [promptedId, setPromptedId] = useState<string | null>(null);
  const list = items(query.data?.pages.flatMap((p) => p.items ?? []) ?? []);

  // This build has no React Compiler, so there's no memoization for the virtualizer to defeat.
  // oxlint-disable-next-line react/incompatible-library
  const virtualizer = useVirtualizer({
    count: list.length,
    getScrollElement: () => scroller.current,
    estimateSize: (index) => (list[index]?.type === "month" ? 60 : 64),
    overscan: 8,
  });
  const virtualItems = virtualizer.getVirtualItems();
  const lastRendered = virtualItems.at(-1)?.index ?? -1;

  const { hasNextPage, isFetchingNextPage, fetchNextPage } = query;
  useEffect(() => {
    if (
      hasNextPage &&
      !isFetchingNextPage &&
      lastRendered >= list.length - LOAD_AHEAD
    ) {
      void fetchNextPage();
    }
  }, [
    hasNextPage,
    isFetchingNextPage,
    fetchNextPage,
    lastRendered,
    list.length,
  ]);

  if (query.isPending) {
    return <p className="text-sm text-ink/70">{text.drill.loading}</p>;
  }
  if (query.isError) {
    return (
      <p role="alert" className="text-sm text-debt">
        {text.drill.failed} {messageFor(query.error)}
      </p>
    );
  }
  if (list.length === 0) {
    return <p className="text-[15px] text-ink/70">{text.drill.empty}</p>;
  }

  return (
    // Its own scroll box: the dialog stays put while the rows scroll under its title.
    <div
      ref={scroller}
      className="-mx-6 h-[60dvh] overflow-y-auto overscroll-contain px-6 pb-6 sm:h-auto sm:min-h-0 sm:flex-1"
    >
      <div
        className="relative w-full"
        style={{ height: virtualizer.getTotalSize() }}
      >
        {virtualItems.map((virtual) => {
          const item = list[virtual.index];
          return (
            <div
              key={virtual.key}
              data-index={virtual.index}
              ref={virtualizer.measureElement}
              className="absolute top-0 left-0 w-full"
              style={{ transform: `translateY(${virtual.start}px)` }}
            >
              {item.type === "month" ? (
                <div className={virtual.index === 0 ? "" : "pt-4"}>
                  <h3 className="rounded-t-2xl border border-line bg-ink/[0.03] px-5 py-3 text-sm font-semibold">
                    {formatMonth(item.month)}
                  </h3>
                </div>
              ) : (
                <TransactionRowView
                  row={item.row}
                  categories={categories.data}
                  lastInMonth={item.lastInMonth}
                  prompted={item.row.id != null && promptedId === item.row.id}
                  onChanged={() => setPromptedId(item.row.id ?? null)}
                  onDismiss={() => setPromptedId(null)}
                />
              )}
            </div>
          );
        })}
      </div>
      {isFetchingNextPage && (
        <p className="mt-3 text-sm text-ink/70">{text.drill.loadingMore}</p>
      )}
    </div>
  );
}

/**
 * The transactions behind one report number, in a panel at the right edge (a bottom sheet on
 * phones). Changing a category here refreshes the report behind it, since every category change
 * refreshes the reports' queries; the open list keeps its rows (and the changed row's offer and
 * focus) until the panel closes or opens on another number.
 */
export function DrillDown({
  drill,
  onClose,
}: {
  drill: Drill;
  onClose: () => void;
}) {
  return (
    <Modal
      title={drill.title}
      onClose={onClose}
      side
      subtitle={
        <>
          <p className="mt-1 text-sm text-ink/70">
            {text.drill.total}{" "}
            <span className="text-base font-semibold text-ink tabular-nums">
              {drill.total}
            </span>
          </p>
          <button
            type="button"
            aria-label={text.drill.close}
            onClick={onClose}
            className="absolute top-4 right-4 grid size-9 place-items-center rounded-lg text-ink/70 hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-accent sm:top-5"
          >
            <X aria-hidden className="size-5" />
          </button>
        </>
      }
    >
      <TransactionsBehind
        // A new number starts a fresh list (and scroll position).
        key={JSON.stringify([drill.params, drill.target])}
        drill={drill}
      />
    </Modal>
  );
}
