import { Plus } from "lucide-react";
import { useState, type FormEvent } from "react";
import { Link } from "react-router";
import { text as pageText } from "@/app/pages/text";
import { Field, FormError } from "@/components/Field";
import { Menu } from "@/components/Menu";
import { Modal } from "@/components/Modal";
import { PageSubtitle } from "@/components/PageSubtitle";
import { PageTitle } from "@/components/PageTitle";
import {
  card,
  dangerButton,
  inputClass,
  primaryButton,
} from "@/components/styles";
import { TagDot } from "@/components/TagChip";
import { useCanEdit } from "@/lib/can-edit";
import { ApiError } from "@/lib/api-client";
import { detailedMessageFor, fieldErrors, messageFor } from "@/lib/errors";
import {
  TAG_COLORS,
  tagReportPath,
  useCreateTag,
  useDeleteTag,
  useMergeTag,
  useTags,
  useUpdateTag,
  type Tag,
} from "@/lib/tags";

const t = pageText.tags;
const NAME_LIMIT = 50;
const number = new Intl.NumberFormat();
const countOf = (tag: Tag) => {
  const n = tag.transactionCount ?? 0;
  return t.count(n, number.format(n));
};

/** The palette as radio buttons: a dot each, named for screen readers and on hover. */
function ColorSwatches({
  value,
  onChange,
}: {
  value: string;
  onChange: (color: string) => void;
}) {
  return (
    <fieldset className="m-0 min-w-0 border-0 p-0">
      <legend className="mb-1.5 text-sm font-medium">{t.color}</legend>
      <div className="flex flex-wrap gap-1.5">
        {TAG_COLORS.map(({ key, name, dot }) => (
          <label
            key={key}
            title={name}
            className="grid size-9 cursor-pointer place-items-center rounded-lg border border-transparent hover:bg-ink/5 has-checked:border-ink has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-accent"
          >
            <input
              type="radio"
              name="tag-color"
              value={key}
              checked={value === key}
              onChange={() => onChange(key)}
              aria-label={name}
              className="sr-only"
            />
            <span aria-hidden className={`size-5 rounded-full ${dot}`} />
          </label>
        ))}
      </div>
    </fieldset>
  );
}

/** The least used color, as the server picks when none is sent. */
function nextColor(tags: Tag[]): string {
  const uses = (key: string) => tags.filter((tag) => tag.color === key).length;
  return TAG_COLORS.reduce((best, c) =>
    uses(c.key) < uses(best.key) ? c : best,
  ).key;
}

/** Creates a tag, or renames and recolors one. */
function TagDialog({
  tag,
  tags,
  onClose,
}: {
  /** The tag to edit; without one the dialog creates. */
  tag?: Tag;
  tags: Tag[];
  onClose: () => void;
}) {
  const [name, setName] = useState(tag?.name ?? "");
  const [color, setColor] = useState(tag?.color ?? nextColor(tags));
  const [blank, setBlank] = useState(false);
  const create = useCreateTag();
  const update = useUpdateTag();
  const { error, isPending } = tag ? update : create;
  // A name already taken is that field's problem, in the server's words.
  const taken = error instanceof ApiError && error.code === "conflict";
  const nameError = blank
    ? t.nameRequired
    : taken
      ? detailedMessageFor(error)
      : fieldErrors(error).name;

  const onSubmit = (event: FormEvent) => {
    event.preventDefault();
    const trimmed = name.trim();
    setBlank(trimmed === "");
    if (trimmed === "" || isPending) return;
    const body = { name: trimmed, color };
    if (tag?.id) update.mutate({ id: tag.id, ...body }, { onSuccess: onClose });
    else create.mutate(body, { onSuccess: onClose });
  };

  return (
    <Modal
      title={tag ? t.editTitle(tag.name ?? "") : t.createTitle}
      onClose={onClose}
      hints={{ enter: tag ? t.saveHint : t.createHint }}
    >
      <form noValidate onSubmit={onSubmit} className="flex flex-col gap-4">
        <Field label={t.name} error={nameError}>
          {(field) => (
            <input
              {...field}
              type="text"
              value={name}
              maxLength={NAME_LIMIT}
              autoComplete="off"
              onChange={(event) => setName(event.target.value)}
              className={inputClass}
            />
          )}
        </Field>
        <ColorSwatches value={color} onChange={setColor} />
        <FormError message={error && !nameError ? messageFor(error) : null} />
        <button
          type="submit"
          className={`${primaryButton} w-full`}
          disabled={isPending}
        >
          {tag ? t.save : t.create}
        </button>
      </form>
    </Modal>
  );
}

function MergeDialog({
  tag,
  tags,
  onClose,
}: {
  tag: Tag;
  tags: Tag[];
  onClose: () => void;
}) {
  const [target, setTarget] = useState("");
  const merge = useMergeTag();
  const onSubmit = (event: FormEvent) => {
    event.preventDefault();
    if (!tag.id || !target || merge.isPending) return;
    merge.mutate({ id: tag.id, targetTagId: target }, { onSuccess: onClose });
  };
  return (
    <Modal
      title={t.mergeTitle(tag.name ?? "")}
      onClose={onClose}
      hints={{ enter: t.mergeHint }}
    >
      <form noValidate onSubmit={onSubmit} className="flex flex-col gap-4">
        <p className="text-sm text-ink/70">
          {t.mergeBody(tag.name ?? "", countOf(tag))}
        </p>
        <Field label={t.mergeInto}>
          {(field) => (
            <select
              {...field}
              value={target}
              onChange={(event) => setTarget(event.target.value)}
              className={inputClass}
            >
              <option value="" disabled>
                {t.mergeChoose}
              </option>
              {tags
                .filter((other) => other.id !== tag.id)
                .map((other) => (
                  <option key={other.id} value={other.id}>
                    {other.name}
                  </option>
                ))}
            </select>
          )}
        </Field>
        <FormError message={merge.isError ? messageFor(merge.error) : null} />
        <button
          type="submit"
          className={`${dangerButton} w-full`}
          disabled={!target || merge.isPending}
        >
          {t.mergeConfirm}
        </button>
      </form>
    </Modal>
  );
}

function DeleteDialog({ tag, onClose }: { tag: Tag; onClose: () => void }) {
  const remove = useDeleteTag();
  return (
    <Modal
      title={t.deleteTitle(tag.name ?? "")}
      onClose={onClose}
      hints={{ enter: t.deleteHint }}
    >
      <p className="text-sm text-ink/70">
        {t.deleteBody(tag.transactionCount ?? 0, countOf(tag))}
      </p>
      <FormError message={remove.isError ? messageFor(remove.error) : null} />
      <div className="mt-6">
        <button
          type="button"
          className={`${dangerButton} w-full`}
          data-autofocus
          disabled={remove.isPending}
          onClick={() =>
            tag.id && remove.mutate(tag.id, { onSuccess: onClose })
          }
        >
          {t.deleteConfirm}
        </button>
      </div>
    </Modal>
  );
}

type Dialog =
  { kind: "create" } | { kind: "edit" | "merge" | "delete"; tag: Tag };

/**
 * Settings, Tags: the household's tags, each opening its page, with how many of its transactions
 * you can see. A guest gets the list with nothing to change.
 */
export function SettingsTagsPage() {
  const canEdit = useCanEdit();
  const query = useTags();
  const [dialog, setDialog] = useState<Dialog | null>(null);
  const tags = query.data ?? [];
  const close = () => setDialog(null);

  return (
    <div>
      <header className="flex items-start justify-between gap-4">
        <div>
          <PageTitle>{t.title}</PageTitle>
          <PageSubtitle>{t.subtitle}</PageSubtitle>
        </div>
        {canEdit && (
          <button
            type="button"
            onClick={() => setDialog({ kind: "create" })}
            className={`${primaryButton} shrink-0`}
          >
            <Plus className="size-4" aria-hidden />
            {t.add}
          </button>
        )}
      </header>
      <div className="mt-6">
        {query.isPending ? (
          <p className="text-sm text-ink/70">{t.loading}</p>
        ) : query.isError ? (
          <FormError message={messageFor(query.error)} />
        ) : tags.length === 0 ? (
          <div className={`${card} px-5 py-4`}>
            <p className="text-[15px] font-medium">{t.empty}</p>
            {canEdit && <p className="text-sm text-ink/70">{t.emptyHint}</p>}
          </div>
        ) : (
          <ul
            aria-label={t.listLabel}
            className={`${card} divide-y divide-line`}
          >
            {tags.map((tag) => (
              <li key={tag.id} className="flex items-center gap-3 px-4 py-3">
                <TagDot color={tag.color} />
                <Link
                  to={tagReportPath(tag.id ?? "")}
                  className="min-w-0 flex-1 truncate rounded text-[15px] font-medium hover:underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
                >
                  {tag.name}
                </Link>
                <span className="shrink-0 text-sm text-ink/70 tabular-nums">
                  {countOf(tag)}
                </span>
                {canEdit && (
                  <Menu
                    label={t.menu(tag.name ?? "")}
                    items={[
                      { id: "edit", label: t.edit },
                      {
                        id: "merge",
                        label: t.merge,
                        disabled: tags.length < 2,
                      },
                      { id: "delete", label: t.delete, danger: true },
                    ]}
                    onSelect={(kind: "edit" | "merge" | "delete") =>
                      setDialog({ kind, tag })
                    }
                  />
                )}
              </li>
            ))}
          </ul>
        )}
      </div>
      {dialog?.kind === "create" && <TagDialog tags={tags} onClose={close} />}
      {dialog?.kind === "edit" && (
        <TagDialog tag={dialog.tag} tags={tags} onClose={close} />
      )}
      {dialog?.kind === "merge" && (
        <MergeDialog tag={dialog.tag} tags={tags} onClose={close} />
      )}
      {dialog?.kind === "delete" && (
        <DeleteDialog tag={dialog.tag} onClose={close} />
      )}
    </div>
  );
}
