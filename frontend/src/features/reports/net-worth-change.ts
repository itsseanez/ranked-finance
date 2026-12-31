import { netWorthCardText } from "@/components/net-worth-card-text";
import { text } from "@/features/reports/text";
import { formatMoney } from "@/lib/money";
import { liabilityGroupKeys } from "@/lib/net-worth-filter";

/** The key of the net worth line itself, beside the account groups' keys. */
export const TOTAL = "total";

/** An account group's name, or "Net worth" for the total. */
export const groupName = (key: string) =>
  key === TOTAL
    ? text.netWorth.title
    : (netWorthCardText.typeGroups[key] ?? key);

/** How one group moved over the range. Debts read as debt paid down or new debt. */
export function changeText(
  group: string,
  change: string,
  currency: string,
): string {
  const value = Number(change);
  if (liabilityGroupKeys.includes(group)) {
    // The group is negative, so a rise means debt fell.
    const amount = formatMoney(change.replace(/^-/, ""), currency);
    if (value > 0) return text.netWorth.debtPaidDown(amount);
    if (value < 0) return text.netWorth.newDebt(amount);
    return text.netWorth.noDebtChange;
  }
  return formatMoney(change, currency, { signed: true });
}
