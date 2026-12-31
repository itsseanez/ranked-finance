import { Plus } from "lucide-react";
import { useState, type KeyboardEvent } from "react";
import { FormError } from "@/components/Field";
import { inputClass } from "@/components/styles";
import { TagDot } from "@/components/TagChip";
import { detailedMessageFor, messageFor } from "@/lib/errors";
import {
  sameTagName,
  useCreateTag,
  useTags,
  type TagChipData,
} from "@/lib/tags";

const text = {
  search: "Search or create a tag",
  searchOnly: "Search tags",
  create: (name: string) => `Create “${name}”`,
  loading: "Loading tags…",
  none: "No tags yet. Type a name to create one.",
  noMatch: "No tags match.",
};

const NAME_LIMIT = 50;
const option =
  "flex min-h-10 w-full cursor-pointer items-center gap-2.5 rounded-lg px-2 text-left text-sm hover:bg-ink/5 focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-accent has-[:focus-visible]:outline-2 has-[:focus-visible]:-outline-offset-2 has-[:focus-visible]:outline-accent";

/**
 * A search box over the household's tags. With `checked`, each tag is a checkbox (one transaction's
 * tags); without, a button that picks it (bulk tagging). Enter picks the tag with the typed name, or
 * creates it. `only` limits the list to tags already on the rows, with nothing to create.
 */
export function TagOptions({
  checked,
  only,
  onPick,
}: {
  checked?: Set<string>;
  only?: TagChipData[];
  onPick: (tag: TagChipData) => void;
}) {
  const [q, setQ] = useState("");
  const all = useTags(only === undefined);
  const create = useCreateTag();
  const tags: TagChipData[] = only ?? all.data ?? [];
  const name = q.trim();
  const shown = tags.filter((tag) =>
    (tag.name ?? "").toLowerCase().includes(name.toLowerCase()),
  );
  const exact = tags.find((tag) => sameTagName(tag.name, name));
  const canCreate =
    only === undefined && all.isSuccess && name !== "" && exact === undefined;

  const createIt = () => {
    if (create.isPending) return;
    create.mutate(
      { name },
      {
        onSuccess: (tag) => {
          setQ("");
          onPick(tag);
        },
      },
    );
  };
  const onKeyDown = (event: KeyboardEvent) => {
    if (event.key !== "Enter" || name === "") return;
    event.preventDefault();
    // Enter adds; it never takes a tag off.
    if (exact) {
      if (!checked?.has(exact.id ?? "")) onPick(exact);
      setQ("");
    } else if (canCreate) createIt();
  };
  const label = only ? text.searchOnly : text.search;

  return (
    <div className="flex flex-col gap-1">
      <input
        type="search"
        value={q}
        maxLength={NAME_LIMIT}
        aria-label={label}
        placeholder={label}
        onChange={(event) => {
          setQ(event.target.value);
          create.reset();
        }}
        onKeyDown={onKeyDown}
        className={inputClass}
      />
      <div className="max-h-60 overflow-y-auto">
        {only === undefined && all.isPending ? (
          <p className="px-2 py-2 text-sm text-ink/70">{text.loading}</p>
        ) : only === undefined && all.isError ? (
          <FormError message={messageFor(all.error)} />
        ) : shown.length === 0 && !canCreate ? (
          <p className="px-2 py-2 text-sm text-ink/70">
            {tags.length === 0 ? text.none : text.noMatch}
          </p>
        ) : null}
        {shown.map((tag) =>
          checked ? (
            <label key={tag.id} className={option}>
              <input
                type="checkbox"
                checked={checked.has(tag.id ?? "")}
                onChange={() => onPick(tag)}
                className="size-4 shrink-0 accent-accent focus-visible:outline-none"
              />
              <TagDot color={tag.color} />
              <span className="min-w-0 truncate">{tag.name}</span>
            </label>
          ) : (
            <button
              key={tag.id}
              type="button"
              onClick={() => onPick(tag)}
              className={option}
            >
              <TagDot color={tag.color} />
              <span className="min-w-0 truncate">{tag.name}</span>
            </button>
          ),
        )}
        {canCreate && (
          <button type="button" onClick={createIt} className={option}>
            <Plus aria-hidden className="size-4 shrink-0" />
            <span className="min-w-0 truncate">{text.create(name)}</span>
          </button>
        )}
      </div>
      <FormError
        message={create.isError ? detailedMessageFor(create.error) : null}
      />
    </div>
  );
}
