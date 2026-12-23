import { ChevronDown, ChevronRight } from "lucide-react";
import { useId, useState } from "react";
import { Link } from "react-router";
import { InstitutionMark } from "@/components/InstitutionMark";
import { badge, card } from "@/components/styles";
import { AccountMenuActions } from "@/features/accounts/AccountMenuActions";
import { useAccounts } from "@/features/accounts/api";
import { text } from "@/features/accounts/text";
import { formatMoney } from "@/lib/money";

/**
 * Hidden and closed accounts, which the sections leave out. Collapsed until opened, and shown only
 * when there are any. Each row opens Account detail and has the account's ··· menu, where it can be shown or reopened.
 */
export function HiddenAndClosed() {
  const [open, setOpen] = useState(false);
  const bodyId = useId();
  const accounts = useAccounts();
  const listed = (accounts.data ?? []).filter(
    (account) => account.hidden || account.closedOn,
  );
  if (listed.length === 0) return null;
  return (
    <section aria-label={text.hiddenAndClosed.title} className={card}>
      <h2>
        <button
          type="button"
          aria-expanded={open}
          aria-controls={bodyId}
          onClick={() => setOpen((v) => !v)}
          className="flex w-full items-center gap-3 rounded-2xl px-4 py-3 text-left hover:bg-ink/5 focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-accent"
        >
          <ChevronDown
            className={`size-4 shrink-0 text-ink/70 transition-transform motion-reduce:transition-none ${
              open ? "" : "-rotate-90"
            }`}
            aria-hidden
          />
          <span className="text-[15px] font-semibold">
            {text.hiddenAndClosed.title}
          </span>
          <span className="text-xs text-ink/70">
            {text.hiddenAndClosed.count(listed.length)}
          </span>
        </button>
      </h2>
      <ul id={bodyId} hidden={!open} className="border-t border-line">
        {listed.map((account) => {
          const institution = account.institutionName?.trim();
          return (
            <li
              key={account.id}
              className="flex flex-wrap items-center gap-x-1 border-t border-line pr-3 first:border-t-0"
            >
              <Link
                to={`/accounts/${account.id}`}
                className="flex min-w-0 flex-1 items-center gap-3 px-4 py-3 hover:bg-ink/5 focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-accent"
              >
                <InstitutionMark
                  connectionId={account.connectionId}
                  name={institution || account.name || ""}
                />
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
                <span className={`${badge} border-line text-ink/70`}>
                  {account.closedOn
                    ? text.hiddenAndClosed.closed
                    : text.hiddenAndClosed.hidden}
                </span>
                {account.balance && (
                  <span className="text-[15px] tabular-nums text-ink/70 max-[479px]:hidden">
                    {formatMoney(account.balance, account.currency ?? "USD", {
                      debt: account.kind === "debt",
                    })}
                  </span>
                )}
                <ChevronRight className="size-4 text-ink/70" aria-hidden />
              </Link>
              <AccountMenuActions account={account} />
            </li>
          );
        })}
      </ul>
    </section>
  );
}
