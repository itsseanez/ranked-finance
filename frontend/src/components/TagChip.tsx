import { X } from "lucide-react";
import { Link } from "react-router";
import { tagDot, tagReportPath, type TagChipData } from "@/lib/tags";

const text = {
  open: (name: string) => `Open tag ${name}`,
  remove: (name: string) => `Remove tag ${name}`,
};

/** A tag's color, beside its name (never color alone). */
export function TagDot({ color }: { color: string | undefined }) {
  return (
    <span
      aria-hidden
      className={`size-2 shrink-0 rounded-full ${tagDot(color)}`}
    />
  );
}

const pill =
  "inline-flex h-6 max-w-48 min-w-0 items-center gap-1.5 rounded-full border border-line bg-card px-2 text-xs font-medium text-ink";
const focus =
  "focus-visible:outline-2 focus-visible:outline-offset-1 focus-visible:outline-accent";

/**
 * A tag as a pill: its dot and its name in ink, so the text keeps its contrast in every theme.
 * `link` opens the tag's page, and `onRemove` adds an ×.
 */
export function TagChip({
  tag,
  link = false,
  onRemove,
}: {
  tag: TagChipData;
  link?: boolean;
  onRemove?: () => void;
}) {
  const name = tag.name ?? "";
  const label = (
    <>
      <TagDot color={tag.color} />
      <span className="truncate">{name}</span>
    </>
  );
  if (link && tag.id && !onRemove)
    return (
      <Link
        to={tagReportPath(tag.id)}
        aria-label={text.open(name)}
        className={`${pill} hover:bg-ink/5 ${focus}`}
      >
        {label}
      </Link>
    );
  return (
    <span className={pill}>
      {label}
      {onRemove && (
        <button
          type="button"
          aria-label={text.remove(name)}
          onClick={onRemove}
          className={`-mr-1 grid size-5 shrink-0 place-items-center rounded-full text-ink/70 hover:bg-ink/10 hover:text-ink ${focus}`}
        >
          <X aria-hidden className="size-3" />
        </button>
      )}
    </span>
  );
}
