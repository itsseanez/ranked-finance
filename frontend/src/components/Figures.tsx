import { Fragment } from "react";

/**
 * The figures that carry a stat: "1 in 5" (not the "about" before it, but
 * "fewer than" is part of it), "all" households, a share ("94%") or rate
 * ("8% APR"), an amount ("$275,616", "$5,052/mo"), an ordinal ("68th"), a duration ("3 months",
 * "A year of"), the words a rank's ask turns on ("No debt", "today", "connected"), and a projected
 * date ("May, 2027", "Dec 8"; not the "around" before it). Group ages ("under 35", "35–44")
 * aren't matched: they name the group, not how you compare.
 */
const MONTH =
  "(?:Jan(?:uary)?|Feb(?:ruary)?|Mar(?:ch)?|Apr(?:il)?|May|June?|July?|Aug(?:ust)?|Sep(?:t(?:ember)?)?|Oct(?:ober)?|Nov(?:ember)?|Dec(?:ember)?)";
const FIGURE = new RegExp(
  [
    // "Fewer than 1 in 1,980": without the "fewer" the figure would claim more than it says.
    "(?:\\b[Ff]ewer than )?1 in [\\d,]+",
    // "all U.S. households": the group is everyone, not just households like yours.
    "\\b[Aa]ll(?= (?:U\\.S\\. )?households\\b)",
    "[+-]?\\$[\\d,]+(?:\\.\\d+)?(?:\\/(?:mo|qtr|yr))?",
    // A share, or a rate with its "APR" ("8% APR").
    "\\d+(?:\\.\\d+)?%(?: APR\\b)?",
    "\\d+(?:st|nd|rd|th)\\b",
    "\\d+ (?:months?|years?)\\b",
    // Silver's and Platinum's ask starts "No debt".
    "\\b[Nn]o debt\\b",
    // Platinum's "pay off today": the loan has to be payable now, not someday.
    "\\btoday\\b",
    // Iron's ask: "Accounts connected".
    "\\bconnected\\b",
    // "A year of expenses" (Diamond's ask) or "a year or more", not a rate like "7% a year".
    "\\b[Aa] year(?= of\\b| or more\\b)",
    // A projected date: "May, 2027", "Oct 20, 2027", or "Dec 8" (capitalized, so "may" never matches).
    `\\b${MONTH}(?:,? \\d{4}| \\d{1,2}(?:, \\d{4})?\\b)`,
  ].join("|"),
  "g",
);

/**
 * A stat sentence with its figures drawn stronger than the words around them, so the eye lands on
 * the numbers first. The sentence reads the same to screen readers.
 */
export function Figures({
  text,
  strongClassName = "font-semibold text-ink",
}: {
  text: string;
  /** The figures' style; on a colored background (the Ranks banner) pass its text color. */
  strongClassName?: string;
}) {
  const parts: React.ReactNode[] = [];
  let last = 0;
  for (const match of text.matchAll(FIGURE)) {
    const at = match.index ?? 0;
    if (at > last) parts.push(text.slice(last, at));
    parts.push(
      <strong key={at} className={strongClassName}>
        {match[0]}
      </strong>,
    );
    last = at + match[0].length;
  }
  if (last < text.length) parts.push(text.slice(last));
  return <Fragment>{parts}</Fragment>;
}
