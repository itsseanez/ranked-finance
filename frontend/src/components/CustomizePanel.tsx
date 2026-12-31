import {
  closestCenter,
  DndContext,
  PointerSensor,
  useSensor,
  useSensors,
  type DragEndEvent,
} from "@dnd-kit/core";
import {
  SortableContext,
  useSortable,
  verticalListSortingStrategy,
} from "@dnd-kit/sortable";
import {
  ChevronDown,
  ChevronUp,
  GripVertical,
  SlidersHorizontal,
  X,
} from "lucide-react";
import {
  useEffect,
  useId,
  useRef,
  useState,
  type ReactNode,
  type Ref,
  type RefObject,
} from "react";
import { customizePanelText as t } from "@/components/customize-panel-text";
import { Modal } from "@/components/Modal";
import { modalText } from "@/components/modal-text";
import {
  dialogIconButton,
  primaryButton,
  textLink,
  toolbarButton,
} from "@/components/styles";
import {
  moveCard,
  reorderCards,
  toggleCard,
  type CardState,
} from "@/lib/card-layouts";
import { DESKTOP_MEDIA_QUERY } from "@/lib/shell-layout";
import { useMediaQuery } from "@/lib/use-media-query";

/** Opens a page's Customize panel. Shown only to people who can edit. */
export function CustomizeButton({
  onClick,
  ref,
}: {
  onClick: () => void;
  ref?: Ref<HTMLButtonElement>;
}) {
  return (
    <button
      ref={ref}
      type="button"
      aria-haspopup="dialog"
      onClick={onClick}
      className={`${toolbarButton} print:hidden`}
    >
      <SlidersHorizontal className="size-4" aria-hidden />
      {t.button}
    </button>
  );
}

/** Quiet inline alert with Retry when a personal card-layout save fails. */
export function CardLayoutSaveFailed({ onRetry }: { onRetry?: () => void }) {
  return (
    <p role="alert" className="text-sm text-ink/70 print:hidden">
      {t.saveFailed}{" "}
      <button type="button" onClick={onRetry} className={textLink}>
        {t.retry}
      </button>
    </p>
  );
}

/** What a page shows when every card is hidden: a line, and Customize when the person may edit. */
export function AllCardsHidden({
  message,
  onCustomize,
}: {
  message: string;
  onCustomize?: () => void;
}) {
  return (
    <div className="flex flex-col items-center gap-4 rounded-2xl border border-dashed border-ink/40 px-6 py-10 text-center">
      <p className="text-[15px] text-ink/70">{message}</p>
      {onCustomize && <CustomizeButton onClick={onCustomize} />}
    </div>
  );
}

type PanelProps = {
  /** The page or tab, for the title: "Customize Spending". */
  pageName: string;
  cards: CardState[];
  /** Each card's name, by key. */
  names: Record<string, string>;
  onChange: (cards: CardState[]) => void;
  onReset: () => void;
  onClose: () => void;
  /** Takes focus on closing when the button that opened the panel is gone (an empty page's). */
  returnFocus: RefObject<HTMLElement | null>;
  saveFailed?: boolean;
  onRetry?: () => void;
};

/**
 * Shows, hides, and reorders a page's cards. Every change reaches the page at once. Beside the page
 * on wide screens, which stays usable; a modal sheet at phone width, where it covers the page.
 */
export function CustomizePanel(props: PanelProps) {
  const wide = useMediaQuery(DESKTOP_MEDIA_QUERY);
  // Escape cancels a drag under way before it closes the panel.
  const draggingRef = useRef(false);
  const close = () => {
    if (!draggingRef.current) props.onClose();
  };
  const body = (
    <PanelBody {...props} onClose={close} draggingRef={draggingRef} />
  );
  const title = t.title(props.pageName);
  return wide ? (
    <SidePanel title={title} onClose={close} returnFocus={props.returnFocus}>
      {body}
    </SidePanel>
  ) : (
    <SheetPanel title={title} onClose={close} returnFocus={props.returnFocus}>
      {body}
    </SheetPanel>
  );
}

type FrameProps = {
  title: string;
  onClose: () => void;
  returnFocus: RefObject<HTMLElement | null>;
  children: ReactNode;
};

/** The phone sheet: Modal does the focus trap, the scroll lock, Escape, and the backdrop. */
function SheetPanel({ title, onClose, returnFocus, children }: FrameProps) {
  // Modal refocuses what opened it, which does nothing when that's gone, so this goes first: React
  // cleans up a removed parent before its children.
  useEffect(() => {
    const fallback = returnFocus.current;
    return () => fallback?.focus();
  }, [returnFocus]);
  return (
    <Modal title={title} onClose={onClose} sheet>
      {children}
    </Modal>
  );
}

function SidePanel({ title, onClose, returnFocus, children }: FrameProps) {
  const titleId = useId();
  const panel = useRef<HTMLDialogElement>(null);
  const heading = useRef<HTMLHeadingElement>(null);
  const onCloseRef = useRef(onClose);
  useEffect(() => {
    onCloseRef.current = onClose;
  });

  useEffect(() => {
    const node = panel.current;
    const opener = document.activeElement as HTMLElement | null;
    const fallback = returnFocus.current;
    heading.current?.focus();
    // The page stays usable, so Escape there belongs to the page (its menus and popovers).
    const onKey = (event: KeyboardEvent) => {
      if (event.key !== "Escape") return;
      const focused = document.activeElement;
      if (
        focused === document.body ||
        focused === opener ||
        node?.contains(focused)
      )
        onCloseRef.current();
    };
    document.addEventListener("keydown", onKey);
    return () => {
      document.removeEventListener("keydown", onKey);
      // Focus was in the panel (or left on the body once detached). Anywhere else, it stays.
      const active = document.activeElement;
      if (active !== document.body && !node?.contains(active)) return;
      if (opener?.isConnected && opener !== document.body) opener.focus();
      else fallback?.focus();
    };
  }, [returnFocus]);

  return (
    // `open` without showModal(): beside the page, not over it.
    <dialog
      open
      ref={panel}
      aria-labelledby={titleId}
      className="fixed top-0 right-0 left-auto z-30 m-0 flex h-dvh max-h-none w-full max-w-[400px] flex-col border-l border-line bg-card px-6 pt-6 pb-4 text-ink shadow-xl motion-safe:animate-drawer-in-right print:hidden"
    >
      <div className="flex items-center gap-2">
        <h2
          id={titleId}
          ref={heading}
          tabIndex={-1}
          className="min-w-0 flex-1 text-lg font-semibold focus:outline-none"
        >
          {title}
        </h2>
        <button
          type="button"
          aria-label={modalText.close}
          title={modalText.close}
          onClick={onClose}
          className={`-mr-2 ${dialogIconButton}`}
        >
          <X className="size-5" aria-hidden />
        </button>
      </div>
      <div className="mt-4 min-h-0 flex-1 overflow-y-auto overscroll-contain">
        {children}
      </div>
    </dialog>
  );
}

function PanelBody({
  cards,
  names,
  onChange,
  onReset,
  onClose,
  saveFailed = false,
  onRetry,
  draggingRef,
}: PanelProps & { draggingRef: RefObject<boolean> }) {
  const list = useRef<HTMLUListElement>(null);
  // `n` makes the same words announce again (Reset twice).
  const [said, setSaid] = useState({ n: 0, words: "" });
  const say = (words: string) => setSaid(({ n }) => ({ n: n + 1, words }));
  const nameOf = (key: string) => names[key] ?? key;

  /** The move button to focus once the list has reordered, so focus follows its row. */
  const follow = useRef<{ key: string; way: "up" | "down" } | null>(null);
  useEffect(() => {
    const { current } = follow;
    if (!current) return;
    follow.current = null;
    // At the end it was heading for, that button is disabled: the row's other one takes focus.
    const at = cards.findIndex((c) => c.key === current.key);
    const way =
      at === 0 ? "down" : at === cards.length - 1 ? "up" : current.way;
    list.current
      ?.querySelector<HTMLElement>(`[data-move="${current.key}:${way}"]`)
      ?.focus();
  }, [cards]);

  const moved = (next: CardState[], key: string) => {
    if (next === cards) return;
    onChange(next);
    const position = next.findIndex((c) => c.key === key) + 1;
    say(t.announce.moved(nameOf(key), position, next.length));
  };
  const move = (key: string, way: "up" | "down") => {
    follow.current = { key, way };
    moved(moveCard(cards, key, way === "up" ? -1 : 1), key);
  };
  const toggle = ({ key, hidden }: CardState) => {
    onChange(toggleCard(cards, key));
    say(
      hidden ? t.announce.shown(nameOf(key)) : t.announce.hidden(nameOf(key)),
    );
  };

  // Dragging is for a pointer (mouse or touch); the keyboard has Move up and Move down.
  const sensors = useSensors(
    useSensor(PointerSensor, { activationConstraint: { distance: 4 } }),
  );
  const onDragEnd = ({ active, over }: DragEndEvent) => {
    draggingRef.current = false;
    if (!over) return;
    const indexOf = (id: unknown) => cards.findIndex((c) => c.key === id);
    const key = String(active.id);
    moved(reorderCards(cards, indexOf(key), indexOf(over.id)), key);
  };

  return (
    <div className="flex flex-col gap-4">
      <DndContext
        sensors={sensors}
        collisionDetection={closestCenter}
        // The panel has its own live region, in its own words.
        accessibility={{
          announcements: {
            onDragStart: () => undefined,
            onDragOver: () => undefined,
            onDragEnd: () => undefined,
            onDragCancel: () => undefined,
          },
        }}
        onDragStart={() => {
          draggingRef.current = true;
        }}
        onDragEnd={onDragEnd}
        onDragCancel={() => {
          draggingRef.current = false;
        }}
      >
        <SortableContext
          items={cards.map((c) => c.key)}
          strategy={verticalListSortingStrategy}
        >
          <ul ref={list} aria-label={t.cards} className="flex flex-col gap-2">
            {cards.map((card, i) => (
              <CardRow
                key={card.key}
                card={card}
                name={nameOf(card.key)}
                first={i === 0}
                last={i === cards.length - 1}
                onMove={(way) => move(card.key, way)}
                onToggle={() => toggle(card)}
              />
            ))}
          </ul>
        </SortableContext>
      </DndContext>
      {saveFailed && <CardLayoutSaveFailed onRetry={onRetry} />}
      <p aria-live="polite" data-testid="customize-live" className="sr-only">
        <span key={said.n}>{said.words}</span>
      </p>
      <div className="flex items-center justify-between gap-3 pt-2">
        <button
          type="button"
          onClick={() => {
            onReset();
            say(t.announce.reset);
          }}
          className={textLink}
        >
          {t.reset}
        </button>
        <button type="button" onClick={onClose} className={primaryButton}>
          {t.done}
        </button>
      </div>
    </div>
  );
}

const moveButton =
  "grid size-9 shrink-0 place-items-center rounded-lg text-ink/70 hover:bg-ink/5 hover:text-ink focus-visible:outline-2 focus-visible:outline-offset-1 focus-visible:outline-accent disabled:opacity-40 disabled:hover:bg-transparent";

function CardRow({
  card,
  name,
  first,
  last,
  onMove,
  onToggle,
}: {
  card: CardState;
  name: string;
  first: boolean;
  last: boolean;
  onMove: (way: "up" | "down") => void;
  onToggle: () => void;
}) {
  const sortable = useSortable({ id: card.key });
  const y = sortable.transform?.y;
  return (
    <li
      ref={sortable.setNodeRef}
      style={{
        // Up and down only: the list is one column.
        transform: y ? `translate3d(0, ${y}px, 0)` : undefined,
        transition: sortable.transition,
      }}
      className={`flex items-center gap-1 rounded-xl border border-line bg-card py-1.5 pr-3 pl-1 ${
        sortable.isDragging ? "relative z-10 shadow-lg" : ""
      }`}
    >
      {/* For a pointer only, so it's not a Tab stop and screen readers skip it. */}
      <span
        ref={sortable.setActivatorNodeRef}
        {...sortable.listeners}
        aria-hidden
        className="grid h-9 w-7 shrink-0 cursor-grab touch-none place-items-center text-ink/60 active:cursor-grabbing"
      >
        <GripVertical className="size-4" />
      </span>
      <span
        className={`min-w-0 flex-1 text-[15px] font-medium ${card.hidden ? "text-ink/70" : ""}`}
      >
        {name}
      </span>
      <button
        type="button"
        data-move={`${card.key}:up`}
        aria-label={t.moveUp(name)}
        title={t.moveUp(name)}
        disabled={first}
        onClick={() => onMove("up")}
        className={moveButton}
      >
        <ChevronUp className="size-4" aria-hidden />
      </button>
      <button
        type="button"
        data-move={`${card.key}:down`}
        aria-label={t.moveDown(name)}
        title={t.moveDown(name)}
        disabled={last}
        onClick={() => onMove("down")}
        className={moveButton}
      >
        <ChevronDown className="size-4" aria-hidden />
      </button>
      <button
        type="button"
        role="switch"
        aria-checked={!card.hidden}
        aria-label={t.show(name)}
        onClick={onToggle}
        className={`ml-1 flex h-6 w-10 shrink-0 items-center rounded-full border p-0.5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${
          card.hidden
            ? "justify-start border-ink/50 bg-card"
            : "justify-end border-accent-fill bg-accent-fill"
        }`}
      >
        {/* The knob's side and fill say on or off, not only the color. */}
        <span
          aria-hidden
          className={`size-4 rounded-full ${card.hidden ? "bg-ink/50" : "bg-on-accent"}`}
        />
      </button>
    </li>
  );
}
