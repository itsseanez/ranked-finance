import {
  closestCorners,
  DndContext,
  DragOverlay,
  KeyboardSensor,
  MeasuringStrategy,
  PointerSensor,
  useDroppable,
  useSensor,
  useSensors,
  type Announcements,
  type DragEndEvent,
  type DragOverEvent,
  type DragStartEvent,
  type UniqueIdentifier,
} from "@dnd-kit/core";
import {
  arrayMove,
  SortableContext,
  sortableKeyboardCoordinates,
  verticalListSortingStrategy,
} from "@dnd-kit/sortable";
import {
  ArrowDownToLine,
  LockKeyhole,
  Plus,
  TriangleAlert,
} from "lucide-react";
import { useState, type ReactNode } from "react";
import { Figures } from "@/components/Figures";
import { RankCrest } from "@/components/RankCrest";
import {
  accentButton,
  badge,
  card,
  cardDashed,
  primaryButton,
} from "@/components/styles";
import {
  GoalCard,
  GoalCardPreview,
  type GoalMoves,
} from "@/features/plan/GoalCard";
import { PayoffOrderToggle } from "@/features/plan/PayoffOrderToggle";
import { rankStyle } from "@/features/plan/rank-style";
import { SpendLessCard } from "@/features/plan/SpendLessCard";
import { StepCard } from "@/features/plan/StepCard";
import { text, type StepContext } from "@/features/plan/text";
import { useCanEdit } from "@/lib/can-edit";
import {
  goalMove,
  offersPayoffOrder,
  routeSlots,
  useMoveGoal,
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
    <div
      className={`flex flex-wrap items-center justify-between gap-3 border-b px-4 py-3.5 @min-[28rem]:px-5 @min-[28rem]:py-4 ${
        section.recovery
          ? "rank-row-warn border-warn/25"
          : "border-line bg-ink/[0.02]"
      }`}
    >
      <div className="flex min-w-0 items-center gap-3">
        <RankCrest
          rank={section.rank ?? null}
          size="md"
          look={rankLook(rank, context.ladder)}
        />
        <div className="min-w-0">
          <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
            <h3 className="text-[17px] leading-snug font-semibold tracking-tight">
              {name}
            </h3>
            <span
              className={`${badge} border-line bg-card text-ink/70 whitespace-nowrap`}
            >
              <LockKeyhole className="size-3" aria-hidden />
              {text.step.locked}
            </span>
            {section.recovery && (
              <span
                className={`${badge} border-warn/45 bg-card text-warn whitespace-nowrap`}
              >
                <TriangleAlert className="size-3" aria-hidden />
                {text.step.recoveryBadge}
              </span>
            )}
          </div>
          {rank && (
            <p className="mt-0.5 text-sm text-ink/70">
              <Figures text={text.rankGoal(rank, context.currency)} />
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
    <div className="flex items-center gap-2.5 px-1">
      <span
        aria-hidden
        className="size-5 shrink-0 rounded-full border-2 border-dashed border-ink/40"
      />
      <h3 className="text-[17px] leading-snug font-semibold tracking-tight">
        {text.goals.heading}
      </h3>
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
            // Over the zone, the words, icon, and border style change too, not only the color.
            <p
              className={`flex min-h-12 items-center justify-center gap-2 rounded-2xl border-2 px-4 py-2.5 text-sm ${
                isOver
                  ? "border-solid border-accent bg-accent-tint font-semibold text-accent"
                  : "border-dashed border-ink/30 text-ink/70"
              }`}
            >
              <ArrowDownToLine className="size-4 shrink-0" aria-hidden />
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
 * Everything still to do, in order: "spend less than you bring in" when spending is above income,
 * then grouped rank cards (a rank with nothing to take is hidden) and
 * dashed personal goal cards between them, connected along a quiet vertical spine. Goals drag
 * between gaps by pointer or keyboard with a lifted overlay; rank steps stay locked in order.
 */
export function PlanRoute({
  plan,
  context,
  onEditGoal,
  onAddGoal,
  growth,
}: {
  plan: PlanView;
  context: StepContext;
  onEditGoal: (step: PlanStep, afterRank: string | null) => void;
  onAddGoal?: () => void;
  growth?: string;
}) {
  const move = useMoveGoal();
  const canEdit = useCanEdit();
  // The order while dragging. After a drop it stays until the plan changes (the optimistic move),
  // so the card doesn't flash back to where it was for a frame.
  const [drag, setDrag] = useState<{
    items: Items;
    active: boolean;
    activeId: string | null;
    plan: PlanView;
  } | null>(null);
  const sensors = useSensors(
    useSensor(PointerSensor, { activationConstraint: { distance: 6 } }),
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

  const onDragStart = ({ active }: DragStartEvent) =>
    setDrag({
      items,
      active: true,
      activeId: String(active.id),
      plan,
    });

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
    setDrag({
      items: { ...drag.items, [to]: list },
      active: false,
      activeId: null,
      plan,
    });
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

  const visibleSections = slots.some(
    (s) => s.kind !== "gap" && (s.section.steps ?? []).length > 0,
  );
  if (!visibleSections && steps.size === 0) {
    return (
      <div
        className={`${card} flex flex-col items-center gap-3 p-6 text-center @min-[28rem]:p-8`}
      >
        <RankCrest rank="legend" size="lg" look="filled" />
        <h3 className="text-lg font-semibold">{text.allDoneHeading}</h3>
        <p className="max-w-md text-sm text-ink/70">{text.allDone}</p>
        {canEdit && onAddGoal && (
          <button
            type="button"
            className={`${primaryButton} mt-1`}
            onClick={onAddGoal}
          >
            <Plus className="size-4" aria-hidden />
            {text.addGoal}
          </button>
        )}
      </div>
    );
  }

  const dragging = Boolean(drag?.active);
  const activeStep =
    drag?.active && drag.activeId ? steps.get(drag.activeId) : undefined;
  const visibleSlots = slots.filter((slot) =>
    slot.kind !== "gap"
      ? (slot.section.steps ?? []).length > 0
      : (items[slot.key]?.length ?? 0) > 0 || dragging,
  );
  const showsGrowthNote =
    Boolean(growth) &&
    (plan.route ?? []).some(
      (section) =>
        section.kind === "rank" &&
        (section.steps ?? []).some(
          (step) =>
            step.action === "reach_livable" && step.projection === "projected",
        ),
    );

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
      onDragStart={onDragStart}
      onDragOver={onDragOver}
      onDragEnd={onDragEnd}
      onDragCancel={() => setDrag(null)}
    >
      {move.isError && (
        <p role="alert" className="mb-4 text-sm text-debt">
          {text.goals.moveFailed}
        </p>
      )}
      <div className="flex flex-col">
        {visibleSlots.map((slot, index) => {
          const connector =
            index > 0 ? (
              <div
                aria-hidden
                className="ml-[31px] h-4 w-0.5 bg-line @min-[28rem]:ml-[35px]"
              />
            ) : null;
          if (slot.kind === "cash_flow") {
            return (
              <div key={slot.key}>
                {connector}
                <SpendLessCard section={slot.section} context={context} />
              </div>
            );
          }
          if (slot.kind === "rank") {
            const section = slot.section;
            return (
              <div key={slot.key}>
                {connector}
                <section
                  style={rankStyle(section.rank)}
                  className={`rank-own overflow-hidden rounded-2xl border bg-card ${
                    section.recovery ? "border-warn/40" : "border-line"
                  }`}
                >
                  <RankHeader section={section} plan={plan} context={context} />
                  <ol className="divide-y divide-line">
                    {(section.steps ?? []).map((step) => (
                      <StepCard key={step.id} step={step} context={context} />
                    ))}
                  </ol>
                </section>
              </div>
            );
          }
          const g = gaps.indexOf(slot);
          return (
            <div key={slot.key}>
              {connector}
              <GoalGap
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
            </div>
          );
        })}
      </div>

      {visibleSections && steps.size === 0 && canEdit && onAddGoal && (
        <div
          className={`${cardDashed} mt-4 flex flex-wrap items-center justify-between gap-4 p-4 @min-[28rem]:p-5`}
        >
          <div className="min-w-0">
            <p className="text-[15px] font-semibold">
              {text.goals.emptyPrompt.title}
            </p>
            <p className="mt-0.5 text-sm text-ink/70">
              {text.goals.emptyPrompt.body}
            </p>
          </div>
          <button type="button" className={accentButton} onClick={onAddGoal}>
            <Plus className="size-3.5" aria-hidden />
            {text.addGoal}
          </button>
        </div>
      )}

      {showsGrowthNote && growth && (
        <p className="mt-4 px-1 text-xs leading-relaxed text-ink/70">
          {text.growthNote(growth)}
        </p>
      )}

      <DragOverlay>
        {activeStep ? (
          <GoalCardPreview step={activeStep} context={context} />
        ) : null}
      </DragOverlay>
    </DndContext>
  );
}
