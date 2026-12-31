import {
  FilterCheck,
  FilterMessage,
  FilterPopover,
} from "@/components/FilterPopover";
import { TagDot } from "@/components/TagChip";
import { useTags } from "@/lib/tags";

const text = {
  tags: "Tags",
  untagged: "Untagged",
  loading: "Loading…",
  failed: "Tags couldn't be loaded.",
  none: "No tags yet.",
};

export type TagFilter = { tagIds: string[]; untagged: boolean };

/**
 * The Tags filter for Reports and an account's transactions: any of the ticked tags, and Untagged for
 * rows with none. Its parent must be `relative` (see FilterPopover).
 */
export function TagFilterPicker({
  tagIds,
  untagged,
  onChange,
  open,
  onOpenChange,
  align,
}: TagFilter & {
  onChange: (filter: TagFilter) => void;
  open: boolean;
  onOpenChange: (open: boolean) => void;
  align?: "start" | "end";
}) {
  const tags = useTags(open);
  return (
    <FilterPopover
      name={text.tags}
      count={tagIds.length + (untagged ? 1 : 0)}
      open={open}
      onOpenChange={onOpenChange}
      align={align}
    >
      <FilterCheck
        label={text.untagged}
        checked={untagged}
        onChange={() => onChange({ tagIds, untagged: !untagged })}
      />
      {tags.isPending ? (
        <FilterMessage>{text.loading}</FilterMessage>
      ) : tags.isError ? (
        <FilterMessage>{text.failed}</FilterMessage>
      ) : tags.data.length === 0 ? (
        <FilterMessage>{text.none}</FilterMessage>
      ) : (
        tags.data.map((tag) => {
          const id = tag.id ?? "";
          return (
            <FilterCheck
              key={id}
              label={
                <span className="flex items-center gap-2">
                  <TagDot color={tag.color} />
                  <span className="truncate">{tag.name}</span>
                </span>
              }
              checked={tagIds.includes(id)}
              onChange={() =>
                onChange({
                  tagIds: tagIds.includes(id)
                    ? tagIds.filter((t) => t !== id)
                    : [...tagIds, id],
                  untagged,
                })
              }
            />
          );
        })
      )}
    </FilterPopover>
  );
}
