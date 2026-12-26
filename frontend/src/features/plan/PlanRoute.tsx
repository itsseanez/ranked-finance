import {
  closestCorners,
  DndContext,
  KeyboardSensor,
  MeasuringStrategy,
  PointerSensor,
  useDroppable,
  useSensor,
  useSensors,
  type Announcements,
  type DragEndEvent,
  type DragOverEvent,
  type UniqueIdentifier,
} from "@dnd-kit/core";
import {
  arrayMove,
  SortableContext,
  sortableKeyboardCoordinates,
  verticalListSortingStrategy,
} from "@dnd-kit/sortable";
import { LockKeyhole } from "lucide-react";
import { useState, type ReactNode } from "react";
import { RankCrest } from "@/components/RankCrest";
import { GoalCard, type GoalMoves } from "@/features/plan/GoalCard";
import { PayoffOrderToggle } from "@/features/plan/PayoffOrderToggle";
import { StepCard } from "@/features/plan/StepCard";
import { text, type StepContext } from "@/features/plan/text";
import {
  offersPayoffOrder,
  routeSlots,
  useMoveGoal,
  goalMove,
  type GoalMove,
  type PlanSection,
  type PlanStep,
  type PlanView,
  type RouteSlot,
} from "@/lib/plan";
import { rankLook } from "@/lib/ranks";

type Gap = Extract<RouteSlot, { kind: "gap" }>;
/** Goal ids by gap key, as they stand during a drag. */
type Items = Record<string, string[]>;

function RankHeader({
  section,
  plan,
  context,
}: {
  section: PlanSection;
  plan: PlanView;
  context: StepContext;
}) {
  const rank = context.ladder.find((r) => r.key === section.rank);
  const name = rank?.name ?? section.rank ?? "";
  return (
    <div className="flex flex-wrap items-center justify-between gap-3">
      <div className="flex items-center gap-3">
        <RankCrest
          rank={section.rank ?? null}
          size="sm"
          look={rankLook(rank, context.ladder)}
        />
        <div>
          <div className="flex flex-wrap items-center gap-x-2.5">
            <h3 className="text-[15px] font-semibold">{name}</h3>
            <span className="flex items-center gap-1 text-xs text-ink/70">
              <LockKeyhole className="size-3.5" aria-hidden />
              {text.step.locked}
            </span>
          </div>
          {rank && (
            <p className="text-sm text-ink/70">
              {text.rankGoal(rank, context.currency)}
            </p>
          )}
        </div>
      </div>
      {offersPayoffOrder(section) && (
        <PayoffOrderToggle
          value={plan.payoffOrder ?? "highest_apr"}
          rankName={name}
        />
      )}
    </div>
  );
}

function GoalsHeader() {
  return (
    <div className="flex items-center gap-3">
      <span
        aria-hidden
        className="size-6 shrink-0 rounded-full border-2 border-dashed border-ink/40"
      />
      <h3 className="text-[15px] font-semibold">{text.goals.heading}</h3>
    </div>
  );
}

/**
 * A goal gap and the drop target for it. While a goal is dragged, an empty gap shows as a slim
 * dashed zone; otherwise an empty gap isn't shown.
 */
function GoalGap({
  gap,
  ids,
  where,
  dragging,
  renderGoal,
}: {
  gap: Gap;
  ids: string[];
  where: string;
  dragging: boolean;
  renderGoal: (id: string) => ReactNode;
}) {
  const { setNodeRef, isOver } = useDroppable({ id: gap.key });
  if (ids.length === 0 && !dragging) return null;
  return (
    <section className="flex flex-col gap-3">
      {ids.length > 0 && <GoalsHeader />}
      <SortableContext items={ids} strategy={verticalListSortingStrategy}>
        <div ref={setNodeRef}>
          {ids.length > 0 ? (
            <ul className="flex flex-col gap-3">{ids.map(renderGoal)}</ul>
          ) : (
            // Over the zone, the words and the border style change too, not only the color.
            <p
              className={`flex min-h-11 items-center justify-center rounded-2xl border-2 px-4 py-2 text-sm ${
                isOver
                  ? "border-solid border-accent bg-accent-tint font-semibold text-accent"
                  : "border-dashed border-ink/30 text-ink/70"
              }`}
            >
              {isOver
                ? text.goals.releaseHere(where)
                : text.goals.dropHere(where)}
            </p>
          )}
        </div>
      </SortableContext>
    </section>
  );
}

/** Up and down by one place; past a gap's end, into the gap before or after it. */
function menuMoves(
  plan: PlanView,
  id: string,
  gaps: Gap[],
  g: number,
  i: number,
): GoalMoves {
  const gap = gaps[g];
  const prev = gaps[g - 1];
  const next = gaps[g + 1];
  const up =
    i > 0
      ? goalMove(plan, id, gap.key, i - 1)
      : prev && goalMove(plan, id, prev.key, prev.steps.length);
  const down =
    i < gap.steps.length - 1
      ? goalMove(plan, id, gap.key, i + 1)
      : next && goalMove(plan, id, next.key, 0);
  return { up: up || undefined, down: down || undefined };
}

/**
 * Everything still to do, in order: rank sections (a rank with nothing to take is hidden) and the
 * personal goals between them. Goals drag between gaps by pointer or keyboard; rank steps stay put.
 */
export function PlanRoute({
  plan,
  context,
  onEditGoal,
}: {
  plan: PlanView;
  context: StepContext;
  onEditGoal: (step: PlanStep, afterRank: string | null) => void;
}) {
  const move = useMoveGoal();
  // The order while dragging. After a drop it stays until the plan changes (the optimistic move),
  // so the card doesn't flash back to where it was for a frame.
  const [drag, setDrag] = useState<{
    items: Items;
    active: boolean;
    plan: PlanView;
  } | null>(null);
  const sensors = useSensors(
    useSensor(PointerSensor, { activationConstraint: { distance: 4 } }),
    useSensor(KeyboardSensor, {
      coordinateGetter: sortableKeyboardCoordinates,
    }),
  );

  const slots = routeSlots(plan);
  const gaps = slots.filter((s): s is Gap => s.kind === "gap");
  const steps = new Map(
    gaps.flatMap((g) => g.steps.map((s) => [s.id ?? "", s] as const)),
  );
  const shown = drag && (drag.active || drag.plan === plan) ? drag : null;
  const items: Items =
    shown?.items ??
    Object.fromEntries(
      gaps.map((g) => [g.key, g.steps.map((s) => s.id ?? "")]),
    );

  const rankName = (key: string | null) =>
    key ? (context.ladder.find((r) => r.key === key)?.name ?? key) : null;
  const gapOf = (key: string) => gaps.find((g) => g.key === key);
  const whereOf = (key: string) =>
    text.goals.where(rankName(gapOf(key)?.afterRank ?? null));
  const containerOf = (id: UniqueIdentifier, from: Items = items) =>
    String(id) in from
      ? String(id)
      : Object.keys(from).find((k) => from[k].includes(String(id)));
  const nameOf = (id: UniqueIdentifier) => steps.get(String(id))?.name ?? "";

  // A failed move puts the plan back as it was, so the held drag order goes too.
  const doMove = (to: GoalMove) =>
    move.mutate(to, { onSettled: () => setDrag(null) });

  const onDragOver = ({ active, over }: DragOverEvent) => {
    if (!over || !drag) return;
    const from = containerOf(active.id, drag.items);
    const to = containerOf(over.id, drag.items);
    if (!from || !to || from === to) return;
    const id = String(active.id);
    const target = drag.items[to];
    const at = target.indexOf(String(over.id));
    const next = {
      ...drag.items,
      [from]: drag.items[from].filter((x) => x !== id),
      [to]: [
        ...target.slice(0, at < 0 ? target.length : at),
        id,
        ...target.slice(at < 0 ? target.length : at),
      ],
    };
    setDrag({ ...drag, items: next });
  };

  const onDragEnd = ({ active, over }: DragEndEvent) => {
    if (!over || !drag) {
      setDrag(null);
      return;
    }
    const id = String(active.id);
    const to = containerOf(over.id, drag.items);
    const gap = to ? gapOf(to) : undefined;
    if (!to || !gap) {
      setDrag(null);
      return;
    }
    let list = drag.items[to];
    const overIndex = list.indexOf(String(over.id));
    if (overIndex >= 0) list = arrayMove(list, list.indexOf(id), overIndex);
    const index = list.indexOf(id);
    const was = gaps.find((g) => g.steps.some((s) => s.id === id));
    const wasIndex = was?.steps.findIndex((s) => s.id === id) ?? -1;
    if (was?.key === to && wasIndex === index) {
      setDrag(null);
      return;
    }
    setDrag({ items: { ...drag.items, [to]: list }, active: false, plan });
    doMove(goalMove(plan, id, gap.key, index));
  };

  const describe = (id: UniqueIdentifier) => {
    const key = containerOf(id);
    if (!key) return null;
    return {
      where: whereOf(key),
      place: items[key].indexOf(String(id)) + 1,
      count: items[key].length,
    };
  };
  const t = text.goals.drag;
  const announcements: Announcements = {
    onDragStart: ({ active }) => t.start(nameOf(active.id)),
    onDragOver: ({ active, over }) => {
      const at = over && describe(active.id);
      return at
        ? t.over(nameOf(active.id), at.where, at.place, at.count)
        : t.outside(nameOf(active.id));
    },
    onDragEnd: ({ active, over }) => {
      const at = over && describe(active.id);
      return at
        ? t.drop(nameOf(active.id), at.where)
        : t.cancel(nameOf(active.id));
    },
    onDragCancel: ({ active }) => t.cancel(nameOf(active.id)),
  };

  const visibleRanks = slots.some(
    (s) => s.kind === "rank" && (s.section.steps ?? []).length > 0,
  );
  if (!visibleRanks && steps.size === 0)
    return <p className="text-[15px] text-ink/70">{text.allDone}</p>;

  const dragging = Boolean(drag?.active);
  return (
    <DndContext
      sensors={sensors}
      collisionDetection={closestCorners}
      // Empty gaps appear when a drag starts, so measure the drop targets as they show.
      measuring={{ droppable: { strategy: MeasuringStrategy.Always } }}
      accessibility={{
        announcements,
        screenReaderInstructions: { draggable: t.instructions },
      }}
      onDragStart={() => setDrag({ items, active: true, plan })}
      onDragOver={onDragOver}
      onDragEnd={onDragEnd}
      onDragCancel={() => setDrag(null)}
    >
      {move.isError && (
        <p role="alert" className="mb-4 text-sm text-debt">
          {text.goals.moveFailed}
        </p>
      )}
      <div className="flex flex-col gap-6">
        {slots.map((slot) => {
          if (slot.kind === "rank") {
            const section = slot.section;
            if ((section.steps ?? []).length === 0) return null;
            return (
              <section key={slot.key} className="flex flex-col gap-3">
                <RankHeader section={section} plan={plan} context={context} />
                <ul className="flex flex-col gap-3">
                  {(section.steps ?? []).map((step) => (
                    <StepCard key={step.id} step={step} context={context} />
                  ))}
                </ul>
              </section>
            );
          }
          const g = gaps.indexOf(slot);
          return (
            <GoalGap
              key={slot.key}
              gap={slot}
              ids={items[slot.key] ?? []}
              where={whereOf(slot.key)}
              dragging={dragging}
              renderGoal={(id) => {
                const step = steps.get(id);
                if (!step) return null;
                const i = slot.steps.indexOf(step);
                return (
                  <GoalCard
                    key={id}
                    step={step}
                    context={context}
                    moves={i >= 0 ? menuMoves(plan, id, gaps, g, i) : {}}
                    onMove={doMove}
                    onEdit={() => onEditGoal(step, slot.afterRank)}
                  />
                );
              }}
            />
          );
        })}
      </div>
    </DndContext>
  );
}
