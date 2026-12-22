import { InstitutionMark } from "@/components/InstitutionMark";
import { EyeOff, TriangleAlert } from "lucide-react";
import { useEffect, useId, useRef } from "react";
import { Link, useSearchParams } from "react-router";
import { KindSelect } from "@/components/KindSelect";
import { badge, cardFrame, smallButton } from "@/components/styles";
import { AccountActions } from "@/features/accounts/AccountActions";
import {
  useReopenAccount,
  useUpdateAccount,
  type Account,
  type AccountGroup,
} from "@/features/accounts/api";
import { text } from "@/features/accounts/text";
import { formatDate, formatMoney } from "@/lib/money";
import { relativeDay } from "@/lib/relative-date";

/** "Entered by hand · updated 3 days ago" for a manual account; "updated …" otherwise. */
function updatedLine(account: Account): string {
  const parts: string[] = [];
  if (account.source === "manual") parts.push(text.card.enteredByHand);
  if (account.balanceAsOf) {
    parts.push(text.card.updated(relativeDay(account.balanceAsOf)));
  }
  return parts.join(text.card.separator);
}

const isDimmed = (account: Account) =>
  account.hidden === true || account.closedOn != null;

/** The kind select inside a warning pill, for a kind the bank's data didn't settle. */
const confirmTypeSelect =
  "h-8 rounded-full border border-warn bg-card px-3 text-xs font-medium text-warn focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent";

function AccountRow({
  account,
  label,
  showUpdatedLine,
}: {
  account: Account;
  label: string;
  showUpdatedLine: boolean;
}) {
  const reopenHintId = useId();
  const update = useUpdateAccount();
  const reopen = useReopenAccount();
  const name = account.name ?? "";
  const closed = account.closedOn != null;
  const hidden = account.hidden === true;
  const editable = account.source === "manual" && !closed;
  // Account detail's "Account settings" links here with ?account=<id>: focus that account's row,
  // which also scrolls it into view, and flash it once (animate-row-flash) so you can see where you
  // landed.
  const [params] = useSearchParams();
  const targeted = account.id != null && params.get("account") === account.id;
  const nameLink = useRef<HTMLAnchorElement>(null);
  useEffect(() => {
    if (targeted) nameLink.current?.focus();
  }, [targeted]);

  const balance = account.balance
    ? formatMoney(account.balance, account.currency ?? "USD", {
        debt: account.kind === "debt",
      })
    : "";

  return (
    <li
      className={`flex flex-wrap items-start gap-x-4 gap-y-3 py-3 ${
        targeted || isDimmed(account)
          ? // The targeted row keeps its inset after the flash, so nothing shifts.
            `-mx-3 rounded-xl px-3 ${
              targeted ? "animate-row-flash motion-reduce:animate-none" : ""
            } ${isDimmed(account) ? "bg-page text-ink/70" : ""}`
          : ""
      }`}
    >
      {/* Top-aligned and at least as tall as the input row, so a message under the form never moves the name. */}
      <div className="flex min-h-11 min-w-0 flex-1 flex-col justify-center">
        <div className="flex flex-wrap items-center gap-2">
          <Link
            ref={nameLink}
            to={`/accounts/${account.id}`}
            className="rounded text-[15px] hover:underline focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
          >
            {label}
          </Link>
          {hidden && (
            <span className={`${badge} border-line bg-card text-ink/70`}>
              <EyeOff className="size-3" aria-hidden />
              {text.card.hidden}
            </span>
          )}
          {closed && account.closedOn && (
            <span className={`${badge} border-line bg-card text-ink/70`}>
              {account.closedByProvider
                ? text.card.closedByBank(formatDate(account.closedOn))
                : text.card.closed(formatDate(account.closedOn))}
            </span>
          )}
          {account.kindConfirmed === false && !closed && (
            <KindSelect
              aria-label={text.card.confirmTypeFor(name)}
              className={confirmTypeSelect}
              value={account.kind ?? ""}
              placeholder={text.card.confirmType}
              disabled={update.isPending}
              onChange={(kind) =>
                account.id &&
                update.mutate({ id: account.id, changes: { kind } })
              }
            />
          )}
          {account.needsUpdate && !closed && !hidden && (
            <span className={`${badge} border-warn bg-card text-warn`}>
              <TriangleAlert className="size-3" aria-hidden />
              {text.card.needsUpdate}
            </span>
          )}
        </div>
        {showUpdatedLine && (
          <p className="text-[13px] text-ink/70">{updatedLine(account)}</p>
        )}
        {account.closedByProvider && closed && (
          <div className="mt-2 flex flex-wrap items-center gap-2">
            <button
              type="button"
              aria-label={text.card.reopenAccount(name)}
              aria-describedby={reopenHintId}
              className={smallButton}
              disabled={reopen.isPending}
              onClick={() => account.id && reopen.mutate(account.id)}
            >
              {text.card.reopen}
            </button>
            <p id={reopenHintId} className="text-[13px] text-ink/70">
              {text.card.reopenHint}
            </p>
          </div>
        )}
      </div>

      {/* Desktop: the inline form replaces the amount. Phones: the form gets its own line. */}
      <span
        className={`flex min-h-11 items-center text-[15px] font-semibold tabular-nums ${
          editable ? "min-[900px]:hidden" : ""
        }`}
      >
        {balance}
      </span>
      <AccountActions account={account} />
    </li>
  );
}

/** A bank connection's account rows, for the connection's card on the settings page. */
export function AccountRows({ accounts }: { accounts: Account[] }) {
  return (
    <ul className="mt-2">
      {accounts.map((account) => (
        <AccountRow
          key={account.id}
          account={account}
          label={account.name ?? ""}
          showUpdatedLine={false}
        />
      ))}
    </ul>
  );
}

/** One institution's card: its initial, its name, and a row per account. */
export function AccountCard({ group }: { group: AccountGroup }) {
  const single = group.accounts.length === 1;
  const first = group.accounts[0];
  const subtitle = single
    ? updatedLine(first)
    : text.card.accountCount(group.accounts.length);
  const rowLabel = (account: Account) =>
    group.titledByAccount
      ? (text.kinds[account.kind ?? ""] ?? account.kind ?? "")
      : (account.name ?? "");

  return (
    <section
      aria-label={group.title}
      className={`${cardFrame} px-5 pt-5 pb-2 ${
        group.accounts.every(isDimmed) ? "bg-page" : "bg-card"
      }`}
    >
      <div className="flex items-center gap-3">
        <InstitutionMark name={group.title} />
        <div className="min-w-0">
          <h2 className="truncate text-base font-semibold">{group.title}</h2>
          {subtitle && <p className="text-[13px] text-ink/70">{subtitle}</p>}
        </div>
      </div>
      <ul className="mt-2">
        {group.accounts.map((account) => (
          <AccountRow
            key={account.id}
            account={account}
            label={rowLabel(account)}
            showUpdatedLine={!single}
          />
        ))}
      </ul>
    </section>
  );
}
