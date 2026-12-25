import {
  closestCenter,
  DndContext,
  KeyboardSensor,
  PointerSensor,
  useSensor,
  useSensors,
  type Announcements,
  type DragEndEvent,
} from "@dnd-kit/core";
import {
  SortableContext,
  sortableKeyboardCoordinates,
  useSortable,
  rectSortingStrategy,
} from "@dnd-kit/sortable";
import { GripVertical } from "lucide-react";
import type { CSSProperties, ReactNode } from "react";
import { Menu, type MenuItem } from "@/components/Menu";
import type { SectionFrame } from "@/features/reports/SectionCard";
import type { SectionKey } from "@/features/reports/layout";
import { text } from "@/features/reports/text";

type MenuAction = "up" | "down" | "hide";

const handleClass =
  "grid size-11 shrink-0 cursor-grab touch-none place-items-center rounded-xl text-ink/70 hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent active:cursor-grabbing";

/**
 * One column, or two once the content is wide (a big screen): the sections that read as a list
 * (Debt, Savings & assets, Income vs spending, Net worth) pair up, and the wide ones (the
 * scorecard, Cash flow, Spending) keep the full width. Dense packing fills a gap a move leaves.
 * Print is always one column.
 */
const gridClass =
  "grid items-start gap-6 @5xl:grid-flow-row-dense @5xl:grid-cols-2 print:flex print:flex-col";
const fullWidth: ReadonlySet<SectionKey> = new Set([
  "compare",
  "cash_flow",
  "spending",
]);
const spanClass = (key: SectionKey) =>
  fullWidth.has(key) ? "min-w-0 @5xl:col-span-2" : "min-w-0";

function SortableItem({
  id,
  className,
  title,
  index,
  count,
  onMove,
  onHide,
  children,
}: {
  id: SectionKey;
  className?: string;
  title: string;
  index: number;
  count: number;
  onMove: (toIndex: number) => void;
  onHide: () => void;
  children: (frame: Pick<SectionFrame, "dragHandle" | "menu">) => ReactNode;
}) {
  // useSortable (dnd-kit) makes this element draggable and sortable; it hands back refs and the
  // props that go on the handle, like a React hook returning event handlers.
  const sortable = useSortable({ id });
  const t = sortable.transform;
  const style: CSSProperties = {
    transform: t ? `translate3d(${t.x}px, ${t.y}px, 0)` : undefined,
    transition: sortable.transition,
    ...(sortable.isDragging && { position: "relative", zIndex: 10 }),
  };
  const items: MenuItem<MenuAction>[] = [
    { id: "up", label: text.layout.moveUp, disabled: index === 0 },
    { id: "down", label: text.layout.moveDown, disabled: index === count - 1 },
    { id: "hide", label: text.layout.hide },
  ];
  return (
    <div
      ref={sortable.setNodeRef}
      style={style}
      className={className}
      data-sortable
    >
      {children({
        dragHandle: (
          <button
            type="button"
            ref={sortable.setActivatorNodeRef}
            {...sortable.attributes}
            {...sortable.listeners}
            aria-label={text.layout.handle(title)}
            className={`${handleClass} print:hidden`}
          >
            <GripVertical className="size-4" aria-hidden />
          </button>
        ),
        menu: (
          <Menu
            label={text.layout.menu(title)}
            items={items}
            onSelect={(action) => {
              if (action === "hide") onHide();
              else onMove(action === "up" ? index - 1 : index + 1);
            }}
          />
        ),
      })}
    </div>
  );
}

/**
 * The shown sections as a sortable list: drag a handle with the pointer, or focus it and use
 * Space and the arrow keys. `keys` are the shown sections in order; indexes are among them.
 */
export function SortableSections({
  keys,
  titleOf,
  onMove,
  onHide,
  editable = true,
  children,
}: {
  keys: SectionKey[];
  /** False for a guest: the sections show in order with no drag handle or Move/Hide menu. */
  editable?: boolean;
  titleOf: (key: SectionKey) => string;
  /** Move `key` to the place of the shown section at `toIndex`. */
  onMove: (key: SectionKey, toIndex: number) => void;
  onHide: (key: SectionKey) => void;
  children: (
    key: SectionKey,
    frame: Pick<SectionFrame, "dragHandle" | "menu">,
  ) => ReactNode;
}) {
  const sensors = useSensors(
    useSensor(PointerSensor, { activationConstraint: { distance: 4 } }),
    useSensor(KeyboardSensor, {
      coordinateGetter: sortableKeyboardCoordinates,
    }),
  );
  const t = text.layout.drag;
  const name = (id: unknown) => titleOf(id as SectionKey);
  const place = (id: unknown) => keys.indexOf(id as SectionKey) + 1;
  const announcements: Announcements = {
    onDragStart: ({ active }) =>
      t.start(name(active.id), place(active.id), keys.length),
    onDragOver: ({ active, over }) =>
      over ? t.over(name(active.id), place(over.id), keys.length) : undefined,
    onDragEnd: ({ active, over }) =>
      over
        ? t.drop(name(active.id), place(over.id), keys.length)
        : t.cancel(name(active.id)),
    onDragCancel: ({ active }) => t.cancel(name(active.id)),
  };
  const onDragEnd = ({ active, over }: DragEndEvent) => {
    if (over && over.id !== active.id)
      onMove(active.id as SectionKey, keys.indexOf(over.id as SectionKey));
  };
  if (!editable)
    return (
      <div className={gridClass}>
        {keys.map((key) => (
          <div key={key} className={spanClass(key)}>
            {children(key, {})}
          </div>
        ))}
      </div>
    );
  return (
    <DndContext
      sensors={sensors}
      collisionDetection={closestCenter}
      accessibility={{
        announcements,
        screenReaderInstructions: { draggable: t.instructions },
      }}
      onDragEnd={onDragEnd}
    >
      <SortableContext items={keys} strategy={rectSortingStrategy}>
        <div className={gridClass}>
          {keys.map((key, index) => (
            <SortableItem
              className={spanClass(key)}
              key={key}
              id={key}
              title={titleOf(key)}
              index={index}
              count={keys.length}
              onMove={(to) => onMove(key, to)}
              onHide={() => onHide(key)}
            >
              {(frame) => children(key, frame)}
            </SortableItem>
          ))}
        </div>
      </SortableContext>
    </DndContext>
  );
}
