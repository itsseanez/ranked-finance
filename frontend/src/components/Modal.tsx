import { useEffect, useId, useRef, type ReactNode } from "react";
import { useScrollLock } from "@/lib/use-scroll-lock";

const FOCUSABLE =
  'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';

/**
 * The open modals, oldest first. Each listens for keys on the document, so only the newest (the
 * one on top) acts on Tab and Escape; otherwise two focus traps fight and one Escape closes both.
 */
const openModals: object[] = [];

type ModalProps = {
  title: string;
  onClose: () => void;
  children: ReactNode;
  /** A wider panel, for a dialog with a row per account. */
  wide?: boolean;
  /** Move focus to the heading when the title changes (a dialog that swaps steps in place). */
  focusTitleOnChange?: boolean;
};

/**
 * A modal dialog: focus moves into it, Tab stays inside, Escape or the backdrop closes it, and
 * focus goes back to whatever opened it. With one modal over another, only the top one takes the
 * keys.
 */
export function Modal({
  title,
  onClose,
  children,
  wide = false,
  focusTitleOnChange = false,
}: ModalProps) {
  useScrollLock(true);
  const titleId = useId();
  const panel = useRef<HTMLDialogElement>(null);
  const onCloseRef = useRef(onClose);
  useEffect(() => {
    onCloseRef.current = onClose;
  }, [onClose]);

  // A dialog that swaps steps in place changes its title; when asked, focus follows to it.
  const heading = useRef<HTMLHeadingElement>(null);
  const shownTitle = useRef(title);
  useEffect(() => {
    if (shownTitle.current === title) return;
    shownTitle.current = title;
    if (focusTitleOnChange) heading.current?.focus();
  }, [title, focusTitleOnChange]);

  useEffect(() => {
    const opener = document.activeElement as HTMLElement | null;
    const first = panel.current?.querySelector<HTMLElement>(FOCUSABLE);
    (first ?? panel.current)?.focus();
    const token = {};
    openModals.push(token);

    const onKey = (event: KeyboardEvent) => {
      if (openModals[openModals.length - 1] !== token) return;
      if (event.key === "Escape") {
        event.stopPropagation();
        onCloseRef.current();
        return;
      }
      if (event.key !== "Tab" || !panel.current) return;
      const items = [...panel.current.querySelectorAll<HTMLElement>(FOCUSABLE)];
      if (items.length === 0) return;
      const firstItem = items[0];
      const lastItem = items[items.length - 1];
      // Focus outside the panel (for example on <body> after a focused button unmounted): pull it
      // back in rather than let Tab move to the page behind.
      if (!panel.current.contains(document.activeElement)) {
        event.preventDefault();
        (event.shiftKey ? lastItem : firstItem).focus();
      } else if (
        event.shiftKey &&
        (document.activeElement === firstItem ||
          document.activeElement === heading.current)
      ) {
        event.preventDefault();
        lastItem.focus();
      } else if (!event.shiftKey && document.activeElement === lastItem) {
        event.preventDefault();
        firstItem.focus();
      }
    };
    document.addEventListener("keydown", onKey);
    return () => {
      document.removeEventListener("keydown", onKey);
      openModals.splice(openModals.indexOf(token), 1);
      opener?.focus?.();
    };
  }, []);

  return (
    // Phones (below 640px): a bottom sheet that rises from the screen's edge, with its own scroll
    // and room above the home indicator. Wider screens: a centered dialog that fades and scales in.
    <div className="fixed inset-0 z-30 grid items-end sm:place-items-center sm:p-4">
      <div
        className="absolute inset-0 animate-fade-in bg-black/40 motion-reduce:animate-none"
        aria-hidden
        onClick={onClose}
      />
      <dialog
        open
        ref={panel}
        aria-modal="true"
        aria-labelledby={titleId}
        tabIndex={-1}
        className={`relative max-h-[85dvh] w-full overflow-y-auto overscroll-contain motion-safe:animate-sheet-up rounded-t-2xl border-t border-line bg-card px-6 pt-3 pb-[max(1.5rem,env(safe-area-inset-bottom))] text-ink shadow-xl focus:outline-none sm:max-h-full sm:origin-center sm:motion-safe:animate-menu-down sm:rounded-2xl sm:border sm:pt-6 sm:pb-6 ${wide ? "sm:max-w-[600px]" : "sm:max-w-[440px]"}`}
      >
        <div
          aria-hidden
          className="mx-auto mb-3 h-1 w-9 rounded-full bg-ink/20 sm:hidden"
        />
        <h2
          id={titleId}
          ref={heading}
          tabIndex={-1}
          className="text-lg font-semibold focus:outline-none"
        >
          {title}
        </h2>
        <div className="mt-4">{children}</div>
      </dialog>
    </div>
  );
}
