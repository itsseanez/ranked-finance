import { useSortable } from "@dnd-kit/sortable";
import { GripVertical } from "lucide-react";
import { useState, type CSSProperties } from "react";
import { FormError } from "@/components/Field";
import { Menu, type MenuItem } from "@/components/Menu";
import { Modal } from "@/components/Modal";
import { badge, dangerButton } from "@/components/styles";
import {
  CardFrame,
  StatusWord,
  StepDate,
  StepProgress,
} from "@/features/plan/StepCard";
import { text, type StepContext } from "@/features/plan/text";
import { messageFor } from "@/lib/errors";
import { formatMonth } from "@/lib/money";
import { useCanEdit } from "@/lib/can-edit";
import { useDeleteGoal, type GoalMove, type PlanStep } from "@/lib/plan";

/** Where the menu's Move up and Move down take the goal; missing at either end of the route. */
export type GoalMoves = { up?: GoalMove; down?: GoalMove };

type MenuAction = "edit" | "up" | "down" | "delete";

function DeleteGoalDialog({
  step,
  title,
  onClose,
}: {
  step: PlanStep;
  title: string;
  onClose: () => void;
}) {
  const [error, setError] = useState<string | null>(null);
  const remove = useDeleteGoal();
  const t = text.goals.remove;
  return (
    <Modal
      title={t.title(title)}
      onClose={onClose}
      hints={{ enter: t.enterHint }}
    >
      <p className="text-sm text-ink/70">{t.body}</p>
      <FormError message={error} />
      <div className="mt-6">
        <button
          type="button"
          className={`${dangerButton} w-full`}
          data-autofocus
          disabled={remove.isPending}
          onClick={() =>
            step.id &&
            remove.mutate(step.id, {
              onSuccess: onClose,
              onError: (e) => setError(messageFor(e)),
            })
          }
        >
          {t.confirm}
        </button>
      </div>
    </Modal>
  );
}

const handleClass =
  "grid size-11 shrink-0 cursor-grab touch-none place-items-center rounded-xl text-ink/70 hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent active:cursor-grabbing";

/**
 * A personal goal: dashed, so it reads as yours rather than a rank's. It drags by its handle
 * (pointer or keyboard), and its menu edits, moves, or deletes it.
 */
export function GoalCard({
  step,
  context,
  moves,
  onMove,
  onEdit,
}: {
  step: PlanStep;
  context: StepContext;
  moves: GoalMoves;
  onMove: (to: GoalMove) => void;
  onEdit: () => void;
}) {
  const sortable = useSortable({ id: step.id ?? "" });
  const [deleting, setDeleting] = useState(false);
  const title = text.step.title(step, context);
  const detail = text.step.detail(step, context);
  const by = step.targetDate
    ? text.goals.by(formatMonth(step.targetDate.slice(0, 7)))
    : null;

  const t = sortable.transform;
  const style: CSSProperties = {
    transform: t ? `translate3d(${t.x}px, ${t.y}px, 0)` : undefined,
    transition: sortable.transition,
    ...(sortable.isDragging && { position: "relative", zIndex: 10 }),
  };

  // A guest sees the goal but can't edit, reorder, or delete it.
  const canEdit = useCanEdit();
  const items: MenuItem<MenuAction>[] = [
    { id: "edit", label: text.goals.edit },
    ...(moves.up ? [{ id: "up" as const, label: text.goals.moveUp }] : []),
    ...(moves.down
      ? [{ id: "down" as const, label: text.goals.moveDown }]
      : []),
    { id: "delete", label: text.goals.delete, danger: true },
  ];
  const onSelect = (action: MenuAction) => {
    const to = action === "up" ? moves.up : moves.down;
    if (action === "edit") onEdit();
    else if (action === "delete") setDeleting(true);
    else if (to) onMove(to);
  };

  return (
    <CardFrame step={step} dashed frameRef={sortable.setNodeRef} style={style}>
      <div className="flex items-start justify-between gap-2">
        <h3 className="pt-2 text-[17px] font-semibold">{title}</h3>
        {canEdit && (
          <div className="-mt-1 -mr-1 flex shrink-0 items-center gap-1">
            <button
              type="button"
              ref={sortable.setActivatorNodeRef}
              {...sortable.attributes}
              {...sortable.listeners}
              aria-label={text.goals.handle(title)}
              className={handleClass}
            >
              <GripVertical className="size-4" aria-hidden />
            </button>
            <Menu
              label={text.goals.menu(title)}
              items={items}
              onSelect={onSelect}
            />
          </div>
        )}
      </div>
      <div className="mt-1.5 flex flex-wrap items-center justify-between gap-2">
        <span
          className={`${badge} border-accent-tint bg-accent-tint text-accent`}
        >
          {text.goals.badge}
        </span>
        <StatusWord step={step} />
      </div>
      <StepProgress step={step} title={title} />
      <div className="mt-2 flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1">
        <p className="text-sm text-ink/70">{detail}</p>
        <StepDate step={step} />
      </div>
      {(by || !step.reachable) && (
        <p className="mt-1 text-sm">
          {by}
          {by && !step.reachable && " · "}
          {!step.reachable && (
            <span className="font-medium text-warn">
              {text.goals.notReachable}
            </span>
          )}
        </p>
      )}
      {deleting && (
        <DeleteGoalDialog
          step={step}
          title={title}
          onClose={() => setDeleting(false)}
        />
      )}
    </CardFrame>
  );
}
