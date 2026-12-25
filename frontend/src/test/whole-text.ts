import type { MatcherFunction } from "@testing-library/react";

/**
 * Finds the element whose whole text is `text` (or matches it), even when parts of it sit in child
 * elements, such as the figures `<Figures>` draws in `<strong>`. Only the innermost such element
 * matches, so a lookup doesn't also hit every ancestor.
 */
export function wholeText(text: string | RegExp): MatcherFunction {
  const matches = (content: string) =>
    typeof text === "string" ? content === text : text.test(content);
  return (_content, element) => {
    if (!element || !matches(element.textContent ?? "")) return false;
    return Array.from(element.children).every(
      (child) => !matches(child.textContent ?? ""),
    );
  };
}
