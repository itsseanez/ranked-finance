import { CircleHelp, Tag } from "lucide-react";
import { expect, test } from "vitest";
import { categoryLook, contrastRatio } from "@/components/category-icons";

const GROUP_KEYS = [
  "income",
  "transfer",
  "housing",
  "utilities",
  "food",
  "transport",
  "insurance",
  "health",
  "debt",
  "shopping",
  "entertainment",
  "travel",
  "personal",
  "family",
  "giving",
  "gov",
  "services",
  "cash",
  "other",
];

test("exact category key wins", () => {
  expect(categoryLook("food.groceries").Icon).not.toBe(
    categoryLook("food.restaurants").Icon,
  );
});
test("unknownCategoryFallsBackToItsGroup", () => {
  expect(categoryLook("food.not_a_real_key")).toEqual(categoryLook("food"));
});
test("unknownGroupFallsBackToGeneric", () => {
  const generic = categoryLook("nope.nothing");
  expect(generic).toEqual(categoryLook(null));
  expect(generic.Icon).toBe(Tag);
});
test("uncategorized is neutral with a question mark", () => {
  expect(categoryLook("uncategorized").Icon).toBe(CircleHelp);
});
test.each(GROUP_KEYS)("%s icon contrasts at least 3:1", (key) => {
  const { background, foreground } = categoryLook(key);
  expect(contrastRatio(background, foreground)).toBeGreaterThanOrEqual(3);
});
