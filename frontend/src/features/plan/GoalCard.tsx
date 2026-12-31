import { useSortable } from "@dnd-kit/sortable";
import { Check, GripVertical, TriangleAlert } from "lucide-react";
import { useEffect, useRef, useState, type CSSProperties } from "react";
import { Link } from "react-router";
import { Figures } from "@/components/Figures";
import { FormError } from "@/components/Field";
import { Menu, type MenuItem } from "@/components/Menu";
import { Modal } from "@/components/Modal";
import { badge, dangerButton, textLink } from "@/components/styles";
import { GoalOptionsPanel } from "@/features/plan/GoalOptionsPanel";
import {
  StatusPill,
  StepDate,
  StepNumber,
  StepProgress,
} from "@/features/plan/StepCard";
import { text, type StepContext } from "@/features/plan/text";
import { useCanEdit } from "@/lib/can-edit";
import { planStepId } from "@/lib/card-links";
import { messageFor } from "@/lib/errors";
import { formatMonth } from "@/lib/money";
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
  "grid size-11 shrink-0 cursor-grab touch-none place-items-center rounded-xl text-ink/70 hover:bg-ink/5 hover:text-ink focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent active:cursor-grabbing";

const menuButtonClass =
  "grid size-11 place-items-center rounded-xl border border-line bg-card text-ink/80 hover:bg-accent-tint hover:text-ink focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent";

/** Pure lifted preview rendered inside dnd-kit's DragOverlay while a goal is being dragged. */
export function GoalCardPreview({
  step,
  context,
}: {
  step: PlanStep;
  context: StepContext;
}) {
  const title = text.step.title(step, context);
  const detail = text.step.detail(step, context);
  return (
    <div className="@container rounded-2xl border border-accent/50 bg-card p-4 shadow-xl sm:p-5">
      <div className="flex items-start gap-3">
        <StepNumber step={step} />
        <div className="min-w-0 flex-1">
          <div className="flex flex-wrap items-start justify-between gap-2 pt-0.5">
            <h4 className="min-w-0 flex-1 text-[16px] leading-snug font-semibold tracking-tight">
              {title}
            </h4>
            <GripVertical className="size-4 shrink-0 text-ink/50" aria-hidden />
          </div>
          <div className="mt-1.5 flex flex-wrap items-center gap-2">
            <span
              className={`${badge} border-accent/20 bg-accent-tint text-accent`}
            >
              {text.goals.badge}
            </span>
            <StatusPill step={step} />
          </div>
        </div>
      </div>
      {detail && (
        <p className="mt-2.5 text-sm text-ink/70 tabular-nums sm:pl-11">
          <Figures text={detail} />
        </p>
      )}
    </div>
  );
}

/**
 * A personal goal: standalone dashed card so it reads as yours rather than a locked rank step.
 * It drags by its handle (pointer or keyboard), and its menu edits, moves, or deletes it.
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
  const canEdit = useCanEdit();
  const title = text.step.title(step, context);
  const detail = text.step.detail(step, context);
  const targetMonth = step.targetDate
    ? formatMonth(step.targetDate.slice(0, 7))
    : null;
  // A waiting goal isn't late: its date depends on spending less first.
  const waiting = step.status === "waiting";
  const unreachable = step.reachable === false && !waiting;
  const options = unreachable ? step.options : undefined;
  // Avoid repeating "not at your current pace" twice when the target-date row already flags it.
  const hideStepDate =
    step.projection === "no_pace" && Boolean(targetMonth) && unreachable;
  const showTargetRow =
    Boolean(targetMonth) || (unreachable && step.projection !== "no_pace");

  // Using an option makes the goal reachable, so its button goes away with the panel. Focus moves
  // to the goal then, not to the top of the page.
  const cardRef = useRef<HTMLLIElement | null>(null);
  const applied = useRef(false);
  const hasOptions = options != null;
  useEffect(() => {
    if (hasOptions || !applied.current) return;
    applied.current = false;
    cardRef.current?.focus({ preventScroll: true });
  }, [hasOptions]);

  const t = sortable.transform;
  const style: CSSProperties = {
    transform: t ? `translate3d(${t.x}px, ${t.y}px, 0)` : undefined,
    transition: sortable.transition,
    ...(sortable.isDragging && { position: "relative", zIndex: 10 }),
  };

  const items: MenuItem<MenuAction>[] = [
    { id: "edit", label: text.goals.edit },
    { id: "up", label: text.goals.moveUp, disabled: !moves.up },
    { id: "down", label: text.goals.moveDown, disabled: !moves.down },
    { id: "delete", label: text.goals.delete, danger: true },
  ];
  const onSelect = (action: MenuAction) => {
    const to = action === "up" ? moves.up : moves.down;
    if (action === "edit") onEdit();
    else if (action === "delete") setDeleting(true);
    else if (to) onMove(to);
  };

  const frame = sortable.isDragging
    ? "border-accent bg-card opacity-35"
    : step.status === "now"
      ? "border-accent bg-accent-tint rank-row-active"
      : "border-ink/35 bg-card hover:border-ink/50";

  return (
    <li
      ref={(node) => {
        sortable.setNodeRef(node);
        cardRef.current = node;
      }}
      id={step.number != null ? planStepId(step.number) : undefined}
      tabIndex={step.number != null ? -1 : undefined}
      aria-current={step.status === "now" ? "step" : undefined}
      style={style}
      className={`scroll-mt-4 overflow-hidden rounded-2xl border border-dashed p-4 focus:outline-none @min-[28rem]:p-5 ${frame}`}
    >
      <div className="flex items-start gap-3">
        <StepNumber step={step} />
        <div className="min-w-0 flex-1">
          <div className="flex items-start justify-between gap-2">
            <h4 className="min-w-0 flex-1 pt-0.5 text-[16px] leading-snug font-semibold tracking-tight">
              {title}
            </h4>
            {canEdit && (
              <div className="-my-1.5 -mr-1.5 flex shrink-0 items-center gap-0.5">
                <button
                  type="button"
                  ref={sortable.setActivatorNodeRef}
                  {...sortable.attributes}
                  {...sortable.listeners}
                  title={text.goals.dragHint}
                  aria-label={text.goals.handle(title)}
                  className={handleClass}
                >
                  <GripVertical className="size-4" aria-hidden />
                </button>
                <Menu
                  label={text.goals.menu(title)}
                  items={items}
                  onSelect={onSelect}
                  buttonClassName={menuButtonClass}
                />
              </div>
            )}
          </div>
          <div className="mt-1.5 flex flex-wrap items-center gap-2">
            <span
              className={`${badge} border-accent/20 bg-accent-tint text-accent`}
            >
              {text.goals.badge}
            </span>
            <StatusPill step={step} />
          </div>
        </div>
      </div>

      <div className="@min-[28rem]:pl-11">
        {step.percent != null && step.status !== "done" && (
          <div className="mt-3">
            <StepProgress step={step} title={title} />
          </div>
        )}
        <div className="mt-2.5 flex flex-wrap items-baseline justify-between gap-x-4 gap-y-1">
          {detail ? (
            <p className="text-sm text-ink/70 tabular-nums">
              <Figures text={detail} />
            </p>
          ) : (
            <span />
          )}
          {!hideStepDate && <StepDate step={step} />}
        </div>
        {showTargetRow && (
          <div className="mt-2 flex flex-wrap items-center gap-2 text-sm">
            {targetMonth && (
              <span className="text-ink/70">
                {text.goals.targetLabel(targetMonth)}
              </span>
            )}
            {unreachable ? (
              <span className={`${badge} border-warn/45 bg-card text-warn`}>
                <TriangleAlert className="size-3 shrink-0" aria-hidden />
                {text.goals.notReachable}
              </span>
            ) : (
              targetMonth &&
              !waiting &&
              step.projection === "projected" && (
                <span
                  className={`${badge} border-gain/30 bg-gain/[0.08] text-gain-strong`}
                >
                  <Check className="size-3" aria-hidden />
                  {text.goals.onTrack}
                </span>
              )
            )}
          </div>
        )}
        {step.accountId && step.accountName && (
          <p className="mt-2 text-sm">
            <Link to={`/accounts/${step.accountId}`} className={textLink}>
              {text.step.actions.viewAccount(step.accountName)}
            </Link>
          </p>
        )}
        {options && (
          <GoalOptionsPanel
            step={step}
            options={options}
            currency={context.currency}
            onApply={(applying) => {
              applied.current = applying;
            }}
          />
        )}
      </div>

      {deleting && (
        <DeleteGoalDialog
          step={step}
          title={title}
          onClose={() => setDeleting(false)}
        />
      )}
    </li>
  );
}
