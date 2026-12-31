import { text } from "@/features/reports/text";
import type { CategoryGroup } from "@/lib/categories";

/** Names by key, for every group and category. */
export function categoryNames(groups: CategoryGroup[]): Map<string, string> {
  const names = new Map<string, string>();
  for (const g of groups) {
    if (g.key) names.set(g.key, g.name ?? g.key);
    for (const c of g.categories ?? [])
      if (c.key) names.set(c.key, c.name ?? c.key);
  }
  return names;
}

/** A category, group, or flow key's name ("Invested" for a key that isn't a category). */
export const nameIn =
  (names: Map<string, string>) =>
  (key: string | undefined): string =>
    key ? (text.flowNames[key] ?? names.get(key) ?? key) : "";
