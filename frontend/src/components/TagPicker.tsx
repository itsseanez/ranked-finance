import { Tag, X } from "lucide-react";
import { useEffect, useRef, useState } from "react";
import { FloatingPanel } from "@/components/FloatingPanel";
import { TagChip } from "@/components/TagChip";
import { TagOptions } from "@/components/TagOptions";
import { useCanEdit } from "@/lib/can-edit";
import type { TransactionRow } from "@/lib/categories";
import { messageFor } from "@/lib/errors";
import { useSetTransactionTags, type TagChipData } from "@/lib/tags";

const text = {
  add: "Add tag",
  edit: "Edit tags",
  addTo: (name: string) => `Add tag to ${name}`,
  editOn: (name: string) => `Edit tags on ${name}`,
  /** The rule gets every tag on the transaction, so the offer names them all. */
  alwaysPrompt: (tags: string, merchant: string) =>
    `Always add ${tags} for “${merchant}”?`,
  always: "Always do this",
  dismiss: "Dismiss",
  alwaysDone: (tags: string, merchant: string) =>
    `Done: every “${merchant}” now gets ${tags}.`,
};

const nameList = new Intl.ListFormat(undefined, { type: "conjunction" });
const names = (tags: TagChipData[]) =>
  nameList.format(tags.map((tag) => tag.name ?? ""));

/**
 * A transaction's tags: chips that open each tag's page, a button that opens a searchable list to
 * tick or create tags, then, after one is added, an offer to always tag this merchant that way (a
 * rule). Each tick saves at once. Guests see only the chips. Key it by the transaction: its state
 * belongs to one row.
 */
export function TagPicker({
  row,
  prompted,
  onChanged,
  onDismiss,
}: {
  row: TransactionRow;
  /** True when this row was the last one changed; only that row offers "Always do this". */
  prompted: boolean;
  onChanged: () => void;
  onDismiss: () => void;
}) {
  const canEdit = useCanEdit();
  const save = useSetTransactionTags(row.id ?? "");
  const [open, setOpen] = useState(false);
  // What the person just ticked, shown until the server has answered the last change.
  const [draft, setDraft] = useState<TagChipData[] | null>(null);
  const [offer, setOffer] = useState<{
    tags: TagChipData[];
    done: boolean;
  } | null>(null);
  const trigger = useRef<HTMLButtonElement>(null);
  // The newest set, for a tag created while another was being ticked.
  const latest = useRef<TagChipData[]>([]);
  const done = offer?.done ?? false;
  // The focused button disappears when Always succeeds, so focus goes back to the picker.
  useEffect(() => {
    if (done) trigger.current?.focus();
  }, [done]);

  const tags = draft ?? row.tags ?? [];
  useEffect(() => {
    latest.current = tags;
  });
  const name = row.merchant?.trim() || row.description?.trim() || "";
  const canAlways = Boolean(row.merchantKey?.trim());
  const chips = tags.map((tag) => <TagChip key={tag.id} tag={tag} link />);
  if (!canEdit || !row.id) return chips.length > 0 ? <>{chips}</> : null;

  const pick = (tag: TagChipData) => {
    const now = latest.current;
    const adding = !now.some((t) => t.id === tag.id);
    const next = adding ? [...now, tag] : now.filter((t) => t.id !== tag.id);
    latest.current = next;
    setDraft(next);
    setOffer(null);
    save.mutate(
      { tagIds: next.flatMap((t) => (t.id ? [t.id] : [])) },
      {
        // These run only for the latest change, so an earlier answer can't undo a later tick.
        onSuccess: () => {
          if (adding && canAlways) {
            setOffer({ tags: next, done: false });
            onChanged();
          }
        },
        onSettled: () => setDraft(null),
      },
    );
  };

  const always = () => {
    if (!offer || save.isPending) return;
    save.mutate(
      {
        tagIds: offer.tags.flatMap((t) => (t.id ? [t.id] : [])),
        alwaysForMerchant: true,
      },
      { onSuccess: () => setOffer({ ...offer, done: true }) },
    );
  };

  return (
    <>
      {chips}
      <button
        ref={trigger}
        type="button"
        aria-label={tags.length > 0 ? text.editOn(name) : text.addTo(name)}
        title={tags.length > 0 ? text.edit : text.add}
        aria-haspopup="dialog"
        aria-expanded={open}
        onClick={() => setOpen((o) => !o)}
        className="grid size-6 shrink-0 place-items-center rounded-md text-ink/60 hover:bg-ink/5 hover:text-ink focus-visible:outline-2 focus-visible:outline-offset-1 focus-visible:outline-accent"
      >
        <Tag aria-hidden className="size-3.5" />
      </button>
      {open && (
        <FloatingPanel
          anchor={trigger}
          label={text.editOn(name)}
          onClose={() => setOpen(false)}
        >
          <TagOptions
            checked={new Set(tags.map((tag) => tag.id ?? ""))}
            onPick={pick}
          />
        </FloatingPanel>
      )}
      {prompted && offer && (
        // <output> is announced as a status message, so screen readers hear the offer.
        <output className="flex flex-wrap items-center gap-x-2 text-[13px] text-ink/70">
          {offer.done ? (
            text.alwaysDone(names(offer.tags), name)
          ) : (
            <>
              <span>{text.alwaysPrompt(names(offer.tags), name)}</span>
              <button
                type="button"
                className="rounded px-1 font-medium text-accent hover:underline focus-visible:outline-2 focus-visible:outline-offset-1 focus-visible:outline-accent disabled:opacity-60"
                disabled={save.isPending}
                onClick={always}
              >
                {text.always}
              </button>
              <button
                type="button"
                aria-label={text.dismiss}
                className="grid size-6 place-items-center rounded text-ink/60 hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-accent"
                onClick={() => {
                  setOffer(null);
                  onDismiss();
                  trigger.current?.focus();
                }}
              >
                <X aria-hidden className="size-3.5" />
              </button>
            </>
          )}
        </output>
      )}
      {save.isError && (
        <p role="alert" className="text-[13px] text-debt">
          {messageFor(save.error)}
        </p>
      )}
    </>
  );
}
