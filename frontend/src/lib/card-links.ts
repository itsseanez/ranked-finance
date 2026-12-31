/**
 * Links that jump straight to a card on another page (features can't import each other, so the
 * anchors live here). The page holding the card gives it the id and calls `useScrollToHash`.
 */

/** The About you card in profile settings. */
export const ABOUT_YOU_ID = "about-you";
export const aboutYouHref = `/settings/profile#${ABOUT_YOU_ID}`;

/** A step's card on the plan, by its number ("Step 1 of your plan"). */
export const planStepId = (number: number) => `step-${number}`;
export const planStepHref = (number: number) => `/plan#${planStepId(number)}`;

/** Optional period window for Reports' Spending tab so links match the months behind a figure. */
export type CategorySpendingPeriod =
  { from: string; to: string } | { range: "last_12_months" };

/** Reports' Spending tab for the household, narrowed to one category ("food.restaurants"). */
export function categorySpendingHref(
  categoryKey: string,
  period?: CategorySpendingPeriod,
): string {
  const params = new URLSearchParams({
    tab: "spending",
    scope: "household",
    categoryKey,
  });
  if (period && "range" in period) {
    params.set("range", period.range);
  } else if (period) {
    params.set("from", period.from);
    params.set("to", period.to);
  }
  return `/reports?${params.toString()}`;
}
