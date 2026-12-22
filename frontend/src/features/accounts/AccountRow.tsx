import { Link } from "react-router";
import { InstitutionMark } from "@/components/InstitutionMark";
import { Sparkline } from "@/components/Sparkline";
import { text } from "@/features/accounts/text";
import { formatMoney } from "@/lib/money";
import type { NetWorthAccount } from "@/lib/net-worth";
import { formatPercent } from "@/lib/percent";
import { relativeDay } from "@/lib/relative-date";

/**
 * The one line under an account's balance, only when something needs attention (never color
 * alone: it has words). A normal account has none.
 */
function statusLine(account: NetWorthAccount): string {
  const when = account.balanceAsOf ? relativeDay(account.balanceAsOf) : "";
  if (account.inNetWorth === false)
    return account.notCountedReason === "duplicate"
      ? text.row.notInNetWorth.duplicate
      : text.row.notInNetWorth.currency;
  if (account.connectionStatus === "needs_reconnect")
    return text.row.needsReconnect;
  if (account.needsUpdate) return text.row.enteredByHand(when);
  return "";
}

export type Trend = { points: string[]; percent: string | null };

/** "up 12.3% in 30 days": the direction is the sign of the server's percent, for debts too. */
function trendPhrase(percent: string): string {
  const n = Number(percent);
  if (n === 0) return text.row.trend.none;
  const change = formatPercent(percent.replace(/^-/, ""));
  return n > 0 ? text.row.trend.up(change) : text.row.trend.down(change);
}

/** One account as a link to its page: name, bank, balance, and a warning line when there is one. */
export function AccountRow({
  account,
  currency,
  current = false,
  trend,
}: {
  account: NetWorthAccount;
  currency: string;
  current?: boolean;
  /** The 30-day line and percent; absent while loading or when the request failed. */
  trend?: Trend;
}) {
  const status = statusLine(account);
  const isDebt = account.kind === "debt";
  const institution = account.institutionName?.trim();
  const balance = account.balance
    ? formatMoney(account.balance, currency, { debt: isDebt })
    : "";
  // Spelled out so a screen reader doesn't read a bare "-24.0%". Only when there is a percent.
  const label = trend?.percent
    ? [account.name, balance, trendPhrase(trend.percent), status]
        .filter(Boolean)
        .join(", ")
    : undefined;
  return (
    <li className="border-t border-line first:border-t-0">
      <Link
        to={`/accounts/${account.id}`}
        aria-current={current ? "page" : undefined}
        aria-label={label}
        className={`flex items-center gap-3 px-4 py-3 hover:bg-ink/5 focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-accent ${
          current ? "bg-accent-tint" : ""
        }`}
      >
        <InstitutionMark
          connectionId={account.connectionId}
          name={institution || account.name || ""}
        />
        {/* Left: the account, with its bank under it; long names wrap rather than being cut off.
            Right: the balance, with its warning under it. */}
        <span className="min-w-0 flex-1">
          <span className="line-clamp-2 text-[15px] break-words">
            {account.name}
          </span>
          {institution && (
            <span className="line-clamp-2 text-xs break-words text-ink/70">
              {institution}
            </span>
          )}
        </span>
        <span className="flex max-w-[9.5rem] shrink-0 flex-col items-end text-right">
          <span className="text-[15px] font-semibold tabular-nums">
            {balance}
          </span>
          {status && (
            <span className="text-xs font-medium text-warn">{status}</span>
          )}
          {trend && (
            <Sparkline
              points={trend.points}
              percent={trend.percent}
              debt={isDebt}
            />
          )}
        </span>
      </Link>
    </li>
  );
}
