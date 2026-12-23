/** The user-perceived characters (graphemes) of a word, so an emoji or accented letter is never cut in half. */
const graphemes = (word: string) =>
  Array.from(new Intl.Segmenter().segment(word), (part) => part.segment);

const words = (name: string) => name.trim().split(/\s+/).filter(Boolean);

/**
 * Up to two characters that stand for a household in the switcher badge: the first letter of each of
 * the first two words ("Owner's household" → "OH"), or the first two letters of a single word.
 */
export function householdInitials(name: string): string {
  const parts = words(name);
  if (parts.length === 0) return "?";
  const picked =
    parts.length === 1
      ? graphemes(parts[0]).slice(0, 2)
      : [graphemes(parts[0])[0], graphemes(parts[1])[0]];
  return picked.join("").toLocaleUpperCase();
}

/**
 * A person's initials for their avatar: the first letters of their first and last names ("Alex
 * Rivera" → "AR", "Mary Ann Smith" → "MS"), or one letter for a single name ("Sam" → "S").
 */
export function personInitials(name: string): string {
  const parts = words(name);
  if (parts.length === 0) return "?";
  const picked =
    parts.length === 1
      ? [graphemes(parts[0])[0]]
      : [graphemes(parts[0])[0], graphemes(parts[parts.length - 1])[0]];
  return picked.join("").toLocaleUpperCase();
}
