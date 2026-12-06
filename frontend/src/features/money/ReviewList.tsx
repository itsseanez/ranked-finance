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
      <>
        {rows.length > 0 && (
          <section
            aria-labelledby="review-uncategorized"
            className="flex flex-col gap-3"
          >
            <h3 id="review-uncategorized" className="text-base font-semibold">
              {text.uncategorized.title}
            </h3>
            <ul className="flex flex-col gap-3">
              {rows.map((row) => (
                <UncategorizedRow
                  key={row.id}
                  row={row}
                  categories={categories.data}
                />
              ))}
            </ul>
            {uncategorized.hasNextPage && (
              <button
                type="button"
                className={`${secondaryButton} self-start`}
                disabled={uncategorized.isFetchingNextPage}
                onClick={() => uncategorized.fetchNextPage()}
              >
                {uncategorized.isFetchingNextPage
                  ? text.uncategorized.loadingMore
                  : text.uncategorized.loadMore}
              </button>
            )}
          </section>
        )}
        {groups.length > 0 && (
          <section
            aria-labelledby="review-transfers"
            className="flex flex-col gap-3"
          >
            <h3 id="review-transfers" className="text-base font-semibold">
              {text.transfers.title}
            </h3>
            <ul className="flex flex-col gap-3">
              {groups.map((group) => (
                <TransferSuggestionCard key={group.out?.id} group={group} />
              ))}
            </ul>
            {transfers.hasNextPage && (
              <button
                type="button"
                className={`${secondaryButton} self-start`}
                disabled={transfers.isFetchingNextPage}
                onClick={() => transfers.fetchNextPage()}
              >
                {transfers.isFetchingNextPage
                  ? text.transfers.loadingMore
                  : text.transfers.loadMore}
              </button>
            )}
          </section>
        )}
      </>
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
