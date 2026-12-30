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
