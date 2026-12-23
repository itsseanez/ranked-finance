import { useEffect, useRef } from "react";

/** Input types a person types text into; `/` there is just a slash. */
const NON_TEXT_INPUTS = new Set([
  "button",
  "checkbox",
  "color",
  "file",
  "image",
  "radio",
  "range",
  "reset",
  "submit",
]);

function isTextField(target: EventTarget | null): boolean {
  if (!(target instanceof HTMLElement)) return false;
  if (target.isContentEditable) return true;
  if (target instanceof HTMLTextAreaElement) return true;
  if (target instanceof HTMLSelectElement) return true;
  if (target instanceof HTMLInputElement)
    return !NON_TEXT_INPUTS.has(target.type);
  return false;
}

/** True while a dialog is open: its keys are its own, so the bar's shortcuts wait. */
const dialogOpen = () =>
  document.querySelector("dialog[open], [aria-modal='true']") !== null;

/**
 * `/` (when focus isn't in a text field) and ⌘K / Ctrl+K open the bar from anywhere. `slash` says
 * which: the bar starts with `/` typed when that was the key.
 */
export function useBarShortcut(onOpen: (slash: boolean) => void) {
  const latest = useRef(onOpen);
  useEffect(() => {
    latest.current = onOpen;
  }, [onOpen]);

  useEffect(() => {
    const onKey = (event: KeyboardEvent) => {
      if (event.defaultPrevented || event.altKey || dialogOpen()) return;
      const modifier = event.metaKey || event.ctrlKey;
      if (modifier && !event.shiftKey && event.key.toLowerCase() === "k") {
        event.preventDefault();
        latest.current(false);
      } else if (!modifier && event.key === "/" && !isTextField(event.target)) {
        event.preventDefault();
        latest.current(true);
      }
    };
    document.addEventListener("keydown", onKey);
    return () => document.removeEventListener("keydown", onKey);
  }, []);
}
