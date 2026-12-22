import { ArrowLeft, X } from "lucide-react";
import { useEffect, useId, useRef, type ReactNode } from "react";
import { KeyHints, type KeyHintSet } from "@/components/KeyHints";
import { modalText } from "@/components/modal-text";
import { useScrollLock } from "@/lib/use-scroll-lock";

const FOCUSABLE =
  'a[href], button:not([disabled]), input:not([disabled]), select:not([disabled]), textarea:not([disabled]), [tabindex]:not([tabindex="-1"])';

/**
 * The open modals, oldest first. Each listens for keys on the document, so only the newest (the
 * one on top) acts on Tab and Escape; otherwise two focus traps fight and one Escape closes both.
 */
const openModals: object[] = [];

/** The back arrow and the X: icon-only, a 32px target, with a visible focus ring. */
const headerButton =
  "grid size-8 shrink-0 place-items-center rounded-lg text-ink/70 hover:bg-accent-tint hover:text-ink focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent disabled:cursor-not-allowed disabled:opacity-60";

type ModalProps = {
  title: string;
  onClose: () => void;
  children: ReactNode;
  /** A wider panel, for a dialog with a row per account. */
  wide?: boolean;
  /**
   * From 640px, a full-height panel at the window's right edge instead of a centered dialog, for a
   * long list beside the page (the Reports drill-down). It has the same header (back arrow, title,
   * X); its content fills the height between the header and the key hints. Phones still get the
   * bottom sheet.
   */
  side?: boolean;
  /** A line under the title row (title and X), above the content. */
  subtitle?: ReactNode;
  /** Move focus to the heading when the title changes (a dialog that swaps steps in place). */
  focusTitleOnChange?: boolean;
  /**
   * An icon-only back arrow before the title, for a step that can return to the one before it.
   * `label` is its accessible name (the caller owns the text).
   */
  back?: { label: string; onClick: () => void; disabled?: boolean };
  /** The keys listed at the bottom: only Escape unless the dialog says more work. */
  hints?: KeyHintSet;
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
  side = false,
  subtitle,
  focusTitleOnChange = false,
  back,
  hints = "close",
}: ModalProps) {
  useScrollLock(true);
  const titleId = useId();
  const panel = useRef<HTMLDialogElement>(null);
  const body = useRef<HTMLDivElement>(null);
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
    // First focus goes into the content, not to the back arrow or the X in the header: to the
    // control marked `data-autofocus` (a confirm dialog's button), else the first one.
    const first =
      body.current?.querySelector<HTMLElement>(
        "[data-autofocus]:not([disabled])",
      ) ??
      body.current?.querySelector<HTMLElement>(FOCUSABLE) ??
      panel.current?.querySelector<HTMLElement>(FOCUSABLE);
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
      // A back arrow before the heading is Shift+Tab's natural stop from it, so no wrap is needed.
      const itemBeforeHeading =
        heading.current != null &&
        (heading.current.compareDocumentPosition(firstItem) &
          Node.DOCUMENT_POSITION_PRECEDING) !==
          0;
      // Focus outside the panel (for example on <body> after a focused button unmounted): pull it
      // back in rather than let Tab move to the page behind.
      if (!panel.current.contains(document.activeElement)) {
        event.preventDefault();
        (event.shiftKey ? lastItem : firstItem).focus();
      } else if (
        event.shiftKey &&
        (document.activeElement === firstItem ||
          (document.activeElement === heading.current && !itemBeforeHeading))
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
    <div
      className={`fixed inset-0 z-30 grid items-end ${side ? "sm:justify-items-end" : "sm:place-items-center sm:p-4"}`}
    >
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
        className={`relative max-h-[85dvh] w-full overflow-y-auto overscroll-contain motion-safe:animate-sheet-up rounded-t-2xl border-t border-line bg-card px-6 pt-3 pb-[max(1.5rem,env(safe-area-inset-bottom))] text-ink shadow-xl focus:outline-none ${
          side
            ? "sm:m-0 sm:flex sm:h-dvh sm:max-h-dvh sm:max-w-[480px] sm:flex-col sm:overflow-hidden sm:rounded-none sm:border-t-0 sm:border-l sm:pt-6 sm:pb-4 sm:motion-safe:animate-drawer-in-right"
            : `sm:max-h-full sm:origin-center sm:motion-safe:animate-menu-down sm:rounded-2xl sm:border sm:pt-6 sm:pb-6 ${wide ? "sm:max-w-[600px]" : "sm:max-w-[440px]"}`
        }`}
      >
        <div
          aria-hidden
          className="mx-auto mb-3 h-1 w-9 rounded-full bg-ink/20 sm:hidden"
        />
        <div className="flex items-center gap-2">
          {back && (
            <button
              type="button"
              aria-label={back.label}
              title={back.label}
              disabled={back.disabled}
              onClick={back.onClick}
              className={`-ml-2 ${headerButton}`}
            >
              <ArrowLeft className="size-5" aria-hidden />
            </button>
          )}
          <h2
            id={titleId}
            ref={heading}
            tabIndex={-1}
            className="min-w-0 flex-1 text-lg font-semibold focus:outline-none"
          >
            {title}
          </h2>
          {/* Every pop-up closes with this X (or Escape); none has a Cancel button. */}
          <button
            type="button"
            aria-label={modalText.close}
            title={modalText.close}
            onClick={onClose}
            className={`-mr-2 ${headerButton}`}
          >
            <X className="size-5" aria-hidden />
          </button>
        </div>
        {subtitle}
        <div
          ref={body}
          className={`mt-4 ${side ? "sm:flex sm:min-h-0 sm:flex-1 sm:flex-col" : ""}`}
        >
          {children}
        </div>
        <KeyHints hints={hints} />
      </dialog>
    </div>
  );
}
