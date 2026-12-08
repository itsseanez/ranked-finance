import { type ReactNode } from "react";
import { secondaryButton } from "@/components/styles";
import {
  useReviewCount,
  useTransferSuggestions,
  useUncategorized,
} from "@/features/money/api";
import { text } from "@/features/money/text";
import { TransferSuggestionCard } from "@/features/money/TransferSuggestionCard";
import { UncategorizedRow } from "@/features/money/UncategorizedRow";
import { useCategories } from "@/lib/categories";
import { messageFor } from "@/lib/errors";

type More = { busy: boolean; label: string; onClick: () => void };

/**
 * One kind of thing to review, in a card that keeps its height: a long list scrolls inside it, so
 * the Money page stays one screen (the same idea as the account cards on Home).
 */
function ReviewCard({
  id,
  title,
  more,
  children,
}: {
  id: string;
  title: string;
  more?: More;
  children: ReactNode;
}) {
  return (
    <section
      aria-labelledby={id}
      className="flex h-[34rem] flex-col overflow-hidden rounded-2xl border border-line bg-card"
    >
      <h3
        id={id}
        className="border-b border-line px-4 py-3 text-sm font-semibold"
      >
        {title}
      </h3>
      <div className="min-h-0 flex-1 overflow-y-auto">
        <ul>{children}</ul>
        {more && (
          <div className="border-t border-line p-4">
            <button
              type="button"
              className={secondaryButton}
              disabled={more.busy}
              onClick={more.onClick}
            >
              {more.label}
            </button>
          </div>
        )}
      </div>
    </section>
  );
}

export function ReviewList() {
  const count = useReviewCount();
  const categories = useCategories();
  const uncategorized = useUncategorized();
  const transfers = useTransferSuggestions();

  const failed =
    count.error ?? uncategorized.error ?? transfers.error ?? categories.error;
  const rows = uncategorized.data?.pages.flatMap((p) => p.items ?? []) ?? [];
  const groups = transfers.data?.pages.flatMap((p) => p.items ?? []) ?? [];

  let body;
  if (failed) {
    body = (
      <p role="alert" className="text-sm text-debt">
        {failed === categories.error
          ? text.review.categoriesFailed
          : messageFor(failed)}
      </p>
    );
  } else if (
    !count.data ||
    !uncategorized.data ||
    !transfers.data ||
    !categories.data
  ) {
    body = <p className="text-ink/70">{text.review.loading}</p>;
  } else if (rows.length === 0 && groups.length === 0) {
    body = <p className="text-ink/70">{text.review.empty}</p>;
  } else {
    body = (
      <div className="grid gap-4 lg:grid-cols-2">
        {rows.length > 0 && (
          <ReviewCard
            id="review-uncategorized"
            title={text.uncategorized.title}
            more={
              uncategorized.hasNextPage
                ? {
                    busy: uncategorized.isFetchingNextPage,
                    label: uncategorized.isFetchingNextPage
                      ? text.uncategorized.loadingMore
                      : text.uncategorized.loadMore,
                    onClick: () => void uncategorized.fetchNextPage(),
                  }
                : undefined
            }
          >
            {rows.map((row) => (
              <UncategorizedRow
                key={row.id}
                row={row}
                categories={categories.data}
              />
            ))}
          </ReviewCard>
        )}
        {groups.length > 0 && (
          <ReviewCard
            id="review-transfers"
            title={text.transfers.title}
            more={
              transfers.hasNextPage
                ? {
                    busy: transfers.isFetchingNextPage,
                    label: transfers.isFetchingNextPage
                      ? text.transfers.loadingMore
                      : text.transfers.loadMore,
                    onClick: () => void transfers.fetchNextPage(),
                  }
                : undefined
            }
          >
            {groups.map((group) => (
              <TransferSuggestionCard key={group.out?.id} group={group} />
            ))}
          </ReviewCard>
        )}
      </div>
    );
  }

  return (
    <section aria-labelledby="review-heading" className="flex flex-col gap-4">
      <h2 id="review-heading" className="text-lg font-semibold">
        {text.review.title}
      </h2>
      {body}
    </section>
  );
}
