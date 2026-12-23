/**
 * Up to two characters that stand for a name in a round badge (the household switcher, a person's
 * avatar): the first letter of each of the first two words ("Owner's household" → "OH", "Alex
 * Rivera" → "AR"), or the first two letters of a single word.
 * Splits by user-perceived character (grapheme), so an emoji or accented letter is never cut in half.
 */
export function initials(name: string): string {
  const words = name.trim().split(/\s+/).filter(Boolean);
  if (words.length === 0) return "?";
  const graphemes = (word: string) =>
    Array.from(new Intl.Segmenter().segment(word), (part) => part.segment);
  const picked =
    words.length === 1
      ? graphemes(words[0]).slice(0, 2)
      : [graphemes(words[0])[0], graphemes(words[1])[0]];
  return picked.join("").toLocaleUpperCase();
}
