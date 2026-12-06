import { text } from "@/features/home/text";
import { formatMoney } from "@/lib/money";

type NetWorthHeaderProps = {
  total: string;
  /** This week's change, or null when there isn't a week of history yet. */
  changeThisWeek: string | null | undefined;
  currency: string;
};

/** "Net worth", the live total, and the week's change. The sign carries direction, not just color. */
export function NetWorthHeader({
  total,
  changeThisWeek,
  currency,
}: NetWorthHeaderProps) {
  const hasChange = changeThisWeek != null;
  const negative = hasChange && Number(changeThisWeek) < 0;
  return (
    <div>
      <p className="text-sm text-ink/70">{text.netWorth.label}</p>
      <p className="text-5xl font-bold tracking-tight">
        {formatMoney(total, currency)}
      </p>
      {hasChange && (
        <p
          className={`mt-1 text-[15px] font-semibold ${negative ? "text-debt" : "text-gain"}`}
        >
          {negative ? "" : "+"}
          {formatMoney(changeThisWeek, currency)} {text.netWorth.thisWeek}
        </p>
      )}
    </div>
  );
}
