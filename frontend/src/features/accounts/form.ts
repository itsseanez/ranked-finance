/** Form options for the accounts feature. Shared looks live in @/components/styles. */

/** Update reminders, shortest first (values the API accepts). */
export const REMINDERS = ["two_weeks", "monthly", "quarterly", "never"];

/** "19.99%" → "19.99"; the server checks the range and the decimals. */
export const cleanApr = (value: string) =>
  value.trim().replace(/%$/, "").trim();
