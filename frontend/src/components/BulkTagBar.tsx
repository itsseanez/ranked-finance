import { Tag } from "lucide-react";
import { useRef, useState } from "react";
import { FloatingPanel } from "@/components/FloatingPanel";
import { ghostButton, smallButton } from "@/components/styles";
import { TagOptions } from "@/components/TagOptions";
import { useCanEdit } from "@/lib/can-edit";
import type { TransactionRow } from "@/lib/categories";
import { messageFor } from "@/lib/errors";
import { useBulkTransactionTags, type TagChipData } from "@/lib/tags";

const count = new Intl.NumberFormat();
const text = {
  label: "Tag selected transactions",
  selected: (n: number) => `${count.format(n)} selected`,
  add: "Add tag",
  remove: "Remove tag",
  clear: "Clear",
  added: (tag: string, n: number) =>
    `Added ${tag} to ${count.format(n)} ${n === 1 ? "transaction" : "transactions"}.`,
  removed: (tag: string, n: number) =>
    `Removed ${tag} from ${count.format(n)} ${n === 1 ? "transaction" : "transactions"}.`,
};

/**
 * Tags every ticked transaction at once. It sticks to the bottom of the screen while the list is in
 * view, so ticking a row never moves the list. The selection stays after a change, so another tag can
 * follow. Remove tag offers only tags the selected rows have.
 */
export function BulkTagBar({
  rows,
  onClear,
}: {
  /** The selected transactions. */
  rows: TransactionRow[];
  /** Empties the selection; the caller moves focus, since this bar goes away. */
  onClear: () => void;
}) {
  const canEdit = useCanEdit();
  const save = useBulkTransactionTags();
  const [open, setOpen] = useState<"add" | "remove" | null>(null);
  const [status, setStatus] = useState("");
  const addButton = useRef<HTMLButtonElement>(null);
  const removeButton = useRef<HTMLButtonElement>(null);
  if (!canEdit || rows.length === 0) return null;

  const onRows = new Map<string, TagChipData>();
  for (const row of rows)
    for (const tag of row.tags ?? []) if (tag.id) onRows.set(tag.id, tag);
  const removable = [...onRows.values()].sort((a, b) =>
    (a.name ?? "").localeCompare(b.name ?? ""),
  );

  const pick = (kind: "add" | "remove") => (tag: TagChipData) => {
    const button = kind === "add" ? addButton : removeButton;
    setOpen(null);
    button.current?.focus();
    setStatus("");
    const chip = { id: tag.id, name: tag.name, color: tag.color };
    save.mutate(
      {
        transactionIds: rows.flatMap((row) => (row.id ? [row.id] : [])),
        ...(kind === "add" ? { add: chip } : { remove: chip }),
      },
      {
        onSuccess: () =>
          setStatus(
            (kind === "add" ? text.added : text.removed)(
              tag.name ?? "",
              rows.length,
            ),
          ),
      },
    );
  };

  return (
    <section
      aria-label={text.label}
      className="sticky bottom-4 z-20 mt-3 flex flex-wrap items-center gap-2 rounded-xl border border-line bg-card px-4 py-3 shadow-lg print:hidden"
    >
      <output className="mr-auto text-sm font-medium">
        {text.selected(rows.length)}
        {status && <span className="ml-2 font-normal">{status}</span>}
      </output>
      <button
        ref={addButton}
        type="button"
        aria-haspopup="dialog"
        aria-expanded={open === "add"}
        disabled={save.isPending}
        onClick={() => setOpen(open === "add" ? null : "add")}
        className={`${smallButton} gap-1.5`}
      >
        <Tag aria-hidden className="size-3.5" />
        {text.add}
      </button>
      <button
        ref={removeButton}
        type="button"
        aria-haspopup="dialog"
        aria-expanded={open === "remove"}
        disabled={save.isPending || removable.length === 0}
        onClick={() => setOpen(open === "remove" ? null : "remove")}
        className={smallButton}
      >
        {text.remove}
      </button>
      <button type="button" onClick={onClear} className={ghostButton}>
        {text.clear}
      </button>
      {save.isError && (
        <p role="alert" className="basis-full text-sm text-debt">
          {messageFor(save.error)}
        </p>
      )}
      {open && (
        <FloatingPanel
          key={open}
          anchor={open === "add" ? addButton : removeButton}
          label={open === "add" ? text.add : text.remove}
          onClose={() => setOpen(null)}
        >
          <TagOptions
            only={open === "remove" ? removable : undefined}
            onPick={pick(open)}
          />
        </FloatingPanel>
      )}
    </section>
  );
}
