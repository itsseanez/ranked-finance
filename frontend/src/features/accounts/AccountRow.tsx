import { Link } from "react-router";
import { InstitutionMark } from "@/components/InstitutionMark";
import { text } from "@/features/accounts/text";
import { formatMoney } from "@/lib/money";
import type { NetWorthAccount } from "@/lib/net-worth";
import { relativeDay } from "@/lib/relative-date";

/**
 * The one line under an account's balance, only when something needs attention (never color
 * alone: it has words). A normal account has none.
 */
function statusLine(account: NetWorthAccount): string {
  const when = account.balanceAsOf ? relativeDay(account.balanceAsOf) : "";
  if (account.inNetWorth === false)
    return account.notCountedReason === "duplicate"
      ? text.typeCard.notInNetWorth.duplicate
      : text.typeCard.notInNetWorth.currency;
  if (account.connectionStatus === "needs_reconnect")
    return text.typeCard.needsReconnect;
  if (account.needsUpdate) return text.typeCard.enteredByHand(when);
  return "";
}

/** One account as a link to its page: name, bank, balance, and a warning line when there is one. */
export function AccountRow({
  account,
  currency,
  current = false,
}: {
  account: NetWorthAccount;
  currency: string;
  current?: boolean;
}) {
  const status = statusLine(account);
  const isDebt = account.kind === "debt";
  const institution = account.institutionName?.trim();
  return (
    <li className="border-t border-line first:border-t-0">
      <Link
        to={`/accounts/${account.id}`}
        aria-current={current ? "page" : undefined}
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
            {account.balance
              ? formatMoney(account.balance, currency, { debt: isDebt })
              : ""}
          </span>
          {status && (
            <span className="text-xs font-medium text-warn">{status}</span>
          )}
        </span>
      </Link>
    </li>
  );
}
