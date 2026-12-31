import {
  useEffect,
  useLayoutEffect,
  useRef,
  useState,
  type CSSProperties,
  type ReactNode,
  type RefObject,
} from "react";
import { createPortal } from "react-dom";
import { useMediaQuery } from "@/lib/use-media-query";
import { useScrollLock } from "@/lib/use-scroll-lock";

const GAP = 4;
const FOCUSABLE = "input:not([disabled]), button:not([disabled])";

/**
 * A small panel under (or above) the button that opened it, drawn over the page in a portal so a
 * scrolling list can't clip it. Phones get a bottom sheet. Focus moves to its first control; Escape,
 * a click outside, scrolling the page, or tabbing past its end closes it. Render it only while open.
 */
export function FloatingPanel({
  anchor,
  label,
  onClose,
  children,
}: {
  anchor: RefObject<HTMLElement | null>;
  /** Names the panel for screen readers. */
  label: string;
  onClose: () => void;
  children: ReactNode;
}) {
  const panel = useRef<HTMLDialogElement>(null);
  const backdrop = useRef<HTMLDivElement>(null);
  const [position, setPosition] = useState<CSSProperties>({});
  const sheet = useMediaQuery("(max-width: 639px)");
  useScrollLock(sheet);
  // The parent passes a new function each render; read the latest without re-running the effects.
  const onCloseRef = useRef(onClose);
  useEffect(() => {
    onCloseRef.current = onClose;
  });

  // Placed once per opening, so it doesn't jump as its list is filtered or the row behind it grows.
  useLayoutEffect(() => {
    if (sheet || !anchor.current || !panel.current) return;
    const box = anchor.current.getBoundingClientRect();
    const below = window.innerHeight - box.bottom - GAP * 2;
    const above = box.top - GAP * 2;
    const up = panel.current.scrollHeight > below && above > below;
    setPosition({
      left: Math.max(
        GAP * 4,
        Math.min(
          box.left,
          window.innerWidth - panel.current.offsetWidth - GAP * 4,
        ),
      ),
      maxHeight: up ? above : below,
      ...(up
        ? { bottom: window.innerHeight - box.top + GAP }
        : { top: box.bottom + GAP }),
    });
  }, [sheet, anchor]);

  useEffect(() => {
    panel.current
      ?.querySelector<HTMLElement>(FOCUSABLE)
      ?.focus({ preventScroll: true });
  }, []);

  useEffect(() => {
    const openWidth = window.innerWidth;
    const inside = (target: EventTarget | null) =>
      target instanceof Node &&
      (panel.current?.contains(target) || anchor.current?.contains(target));
    const onPointerDown = (event: PointerEvent) => {
      // The phone backdrop closes on its own click: closing here would unmount it first, and the
      // click would land on whatever sits underneath.
      if (backdrop.current?.contains(event.target as Node)) return;
      if (!inside(event.target)) onCloseRef.current();
    };
    const onScroll = (event: Event) => {
      if (!sheet && !inside(event.target)) onCloseRef.current();
    };
    // Only a width change: iOS changes the height alone when its keyboard opens.
    const onResize = () => {
      if (window.innerWidth !== openWidth) onCloseRef.current();
    };
    const onKeyDown = (event: KeyboardEvent) => {
      if (!panel.current?.contains(document.activeElement)) return;
      if (event.key === "Escape") event.stopPropagation();
      else if (event.key === "Tab") {
        // The panel sits at the end of the page, so Tab past either end goes back to its button and
        // the browser carries on from there.
        const all = [...panel.current.querySelectorAll<HTMLElement>(FOCUSABLE)];
        const edge = event.shiftKey ? all[0] : all.at(-1);
        if (document.activeElement !== edge) return;
      } else return;
      onCloseRef.current();
      anchor.current?.focus();
    };
    document.addEventListener("pointerdown", onPointerDown);
    document.addEventListener("keydown", onKeyDown);
    window.addEventListener("scroll", onScroll, true);
    window.addEventListener("resize", onResize);
    return () => {
      document.removeEventListener("pointerdown", onPointerDown);
      document.removeEventListener("keydown", onKeyDown);
      window.removeEventListener("scroll", onScroll, true);
      window.removeEventListener("resize", onResize);
    };
  }, [sheet, anchor]);

  const closeAndRefocus = () => {
    onClose();
    anchor.current?.focus();
  };

  return createPortal(
    <>
      {sheet && (
        <div
          ref={backdrop}
          aria-hidden
          onClick={closeAndRefocus}
          className="fixed inset-0 z-50 animate-fade-in bg-black/40 motion-reduce:animate-none"
        />
      )}
      <dialog
        open
        ref={panel}
        aria-label={label}
        className={
          sheet
            ? "fixed inset-x-0 top-auto bottom-0 z-50 m-0 max-h-[85dvh] w-full max-w-none animate-sheet-up overflow-y-auto overscroll-contain rounded-t-2xl border-t border-line bg-card p-3 pb-[max(1.5rem,env(safe-area-inset-bottom))] text-ink shadow-xl motion-reduce:animate-none"
            : "fixed z-50 m-0 w-72 overflow-y-auto rounded-xl border border-line bg-card p-2 text-ink shadow-lg"
        }
        style={sheet ? undefined : position}
      >
        {children}
      </dialog>
    </>,
    document.body,
  );
}
