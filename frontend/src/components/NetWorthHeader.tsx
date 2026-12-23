import type { ReactNode } from "react";
import { formatMoney } from "@/lib/money";

/** The header's own text, shared by Home and Accounts. */
const netWorthHeaderText = {
  label: "Net worth",
  thisWeek: "this week",
};

type NetWorthHeaderProps = {
  total: string;
  /** This week's change, or null when there isn't a week of history yet. */
  changeThisWeek: string | null | undefined;
  currency: string;
  /** The rank badge, drawn beside the number. */
  badge?: ReactNode;
};

/** "Net worth", the live total, and the week's change. The sign carries direction, not just color. */
export function NetWorthHeader({
  total,
  changeThisWeek,
  currency,
  badge,
}: NetWorthHeaderProps) {
  const hasChange = changeThisWeek != null;
  const negative = hasChange && Number(changeThisWeek) < 0;
  return (
    <div>
      <p className="text-sm text-ink/70">{netWorthHeaderText.label}</p>
      <div className="flex flex-wrap items-center gap-x-4 gap-y-2">
        <p className="text-5xl font-bold tracking-tight">
          {formatMoney(total, currency)}
        </p>
        {badge}
      </div>
      {hasChange && (
        <p
          className={`mt-1 text-[15px] font-semibold ${negative ? "text-debt" : "text-gain"}`}
        >
          {negative ? "" : "+"}
          {formatMoney(changeThisWeek, currency)} {netWorthHeaderText.thisWeek}
        </p>
      )}
    </div>
  );
}
