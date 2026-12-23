/**
 * The index of the chart point nearest to `x`, a pixel offset inside a chart box `width` wide whose
 * plot leaves `inset` pixels of margin on each side. Clamped to the points that exist. Pure, so the
 * touch scrubbing can be tested without a browser layout.
 */
export function pointIndexAt(
  x: number,
  width: number,
  count: number,
  inset: number,
): number {
  if (count <= 1) return 0;
  const plot = Math.max(1, width - inset * 2);
  const index = Math.round(((x - inset) / plot) * (count - 1));
  return Math.max(0, Math.min(count - 1, index));
}
