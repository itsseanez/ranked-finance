import { useState } from "react";
import { FormError } from "@/components/Field";
import { primaryButton, secondaryButton } from "@/components/styles";
import {
  useConfirmTransfer,
  useDismissTransfers,
  type TransferGroup,
} from "@/features/money/api";
import { formatAmount, formatDate } from "@/features/money/format";
import { text } from "@/features/money/text";
import { useCanEdit } from "@/lib/can-edit";
import { messageFor } from "@/lib/errors";

const dayNumber = (isoDate: string | undefined) =>
  isoDate ? Date.parse(`${isoDate}T00:00:00Z`) : 0;

export function TransferSuggestionCard({ group }: { group: TransferGroup }) {
  const out = group.out;
  // Closest date first.
  const candidates = [...(group.candidates ?? [])].sort(
    (a, b) =>
      Math.abs(dayNumber(a.in?.date) - dayNumber(out?.date)) -
      Math.abs(dayNumber(b.in?.date) - dayNumber(out?.date)),
  );
  const [choice, setChoice] = useState("");
  // A refetch can drop the chosen suggestion; fall back to the closest one.
  const picked = candidates.some((c) => c.suggestionId === choice)
    ? choice
    : (candidates[0]?.suggestionId ?? "");
  const confirm = useConfirmTransfer();
  const dismiss = useDismissTransfers();
  // A guest sees the suggestion but doesn't answer it.
  const canEdit = useCanEdit();
  const busy = confirm.isPending || dismiss.isPending;
  const error = confirm.error ?? dismiss.error;
  const single = candidates.length === 1;
  const ids = candidates.flatMap((c) =>
    c.suggestionId ? [c.suggestionId] : [],
  );

  return (
    <li className="flex flex-col gap-3 border-t border-line p-4 first:border-t-0">
      <div className="flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1">
        <div className="min-w-0">
          <p className="truncate text-[15px] font-medium">{out?.description}</p>
          <p className="text-sm text-ink/70">
            {out?.date && formatDate(out.date)}
            {" · "}
            {out?.accountName}
          </p>
        </div>
        {out && (
          <p className="text-[15px] font-semibold tabular-nums">
            {formatAmount(out)}
          </p>
        )}
      </div>
      {single ? (
        <p className="text-sm">
          {text.transfers.one(candidates[0].in?.accountName ?? "")}
          <span className="ml-1 text-ink/70">
            {candidates[0].in?.date && formatDate(candidates[0].in.date)}
          </span>
        </p>
      ) : (
        <fieldset className="flex flex-col gap-2">
          <legend className="mb-1 text-sm font-medium">
            {text.transfers.several}
          </legend>
          {candidates.map((candidate) => (
            <label
              key={candidate.suggestionId}
              className="flex items-center gap-2 text-sm"
            >
              <input
                type="radio"
                name={`transfer-${out?.id}`}
                className="size-5 accent-accent focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
                value={candidate.suggestionId}
                checked={picked === candidate.suggestionId}
                onChange={() => setChoice(candidate.suggestionId ?? "")}
              />
              <span>
                {candidate.in?.accountName}
                {" · "}
                {candidate.in?.date && formatDate(candidate.in.date)}
                {" · "}
                {candidate.in && formatAmount(candidate.in)}
              </span>
            </label>
          ))}
        </fieldset>
      )}
      {canEdit && (
        <div className="flex flex-wrap gap-3">
          <button
            type="button"
            className={primaryButton}
            disabled={busy || !(single ? candidates[0].suggestionId : picked)}
            onClick={() =>
              confirm.mutate(
                (single ? candidates[0].suggestionId : picked) as string,
              )
            }
          >
            {confirm.isPending
              ? text.transfers.confirming
              : text.transfers.confirm}
          </button>
          <button
            type="button"
            className={secondaryButton}
            disabled={busy}
            onClick={() => dismiss.mutate(ids)}
          >
            {single ? text.transfers.notATransfer : text.transfers.noneOfThese}
          </button>
        </div>
      )}
      <FormError message={error ? messageFor(error) : null} />
    </li>
  );
}
