import { expect, test } from "vitest";
import { categoryLook } from "@/components/category-icons";
// oxlint-disable-next-line no-restricted-imports -- the backend's category list, outside src
import categories from "../../../backend/src/main/resources/categories/categories.json?raw";

const keys = [...categories.matchAll(/"key"\s*:\s*"([^"]+)"/g)].map(
  (match) => match[1],
);

test("everyBackendCategoryHasAPicture", () => {
  expect(keys).toContain("food.groceries");
  const generic = categoryLook(null).picture;
  const missing = keys.filter(
    (key) =>
      !["other", "uncategorized"].includes(key) &&
      categoryLook(key).picture === generic,
  );
  expect(missing).toEqual([]);
});
test("exact category key wins", () => {
  expect(categoryLook("food.groceries").picture).not.toBe(
    categoryLook("food.restaurants").picture,
  );
});
test("unknownCategoryFallsBackToItsGroup", () => {
  expect(categoryLook("food.not_a_real_key")).toEqual(categoryLook("food"));
});
test("unknownGroupFallsBackToGeneric", () => {
  expect(categoryLook("nope.nothing")).toEqual(categoryLook(null));
});
test("uncategorizedHasItsOwnPicture", () => {
  expect(categoryLook("uncategorized").picture).not.toBe(
    categoryLook(null).picture,
  );
});
