import { InstitutionMark } from "@/components/InstitutionMark";
import { ChevronRight } from "lucide-react";
import { Link } from "react-router";
import { useAddAccount, type AddAccountKind } from "@/lib/add-account";
import { textLink } from "@/components/styles";
import { type NetWorthAccount, type NetWorthGroup } from "@/features/home/api";
import { text } from "@/features/home/text";
import { formatMoney } from "@/lib/money";
import { relativeDay } from "@/lib/relative-date";

const warning = "text-warn";

/** Which kind the add-account form opens on for each card. */
const addKinds: Record<string, AddAccountKind> = {
  cash: "cash",
  investments: "investment",
  liabilities: "debt",
};

/** The small line under an account name, and whether it is a warning (never color alone: it has words). */
function statusLine(
  account: NetWorthAccount,
  currency: string,
): { message: string; warn: boolean } {
  const when = account.balanceAsOf ? relativeDay(account.balanceAsOf) : "";
  if (account.inNetWorth === false)
    return {
      message:
        account.notCountedReason === "duplicate"
          ? text.card.notInNetWorth.duplicate
          : text.card.notInNetWorth.currency,
      warn: true,
    };
  if (account.connectionStatus === "needs_reconnect")
    return { message: text.card.needsReconnect, warn: true };
  if (account.needsUpdate)
    return { message: text.card.enteredByHand(when), warn: true };
  if (account.equity != null)
    return {
      message: text.card.equity(formatMoney(account.equity, currency)),
      warn: false,
    };
  return { message: when ? text.card.updated(when) : "", warn: false };
}

function AccountRow({ account }: { account: NetWorthAccount }) {
  const currency = account.currency ?? "USD";
  const status = statusLine(account, currency);
  const isDebt = account.kind === "debt";
  const institution = account.institutionName?.trim();
  return (
    <li className="border-t border-line first:border-t-0">
      <Link
        to={`/accounts/${account.id}`}
        className="flex items-center gap-3 px-4 py-3 hover:bg-black/5 focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-accent"
      >
        <InstitutionMark
          connectionId={account.connectionId}
          name={institution || account.name || ""}
        />
        {/* Left: the account, with its bank under it; long names wrap to two lines rather than being
            cut off. Right: the balance, with its status under it. */}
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
          {status.message && (
            <span
              className={`text-xs ${status.warn ? `font-medium ${warning}` : "text-ink/70"}`}
            >
              {status.message}
            </span>
          )}
        </span>
        <ChevronRight className="size-4 text-ink/70" aria-hidden />
      </Link>
    </li>
  );
}

type Props = {
  group: NetWorthGroup;
  currency: string;
  /** Opens "Add an asset"; only the Property & other card shows the button. */
  onAddAsset?: () => void;
};

/** One of the four cards on Home: the group's name, count, and server-computed subtotal, then a row per account. Every card is the same height. */
export function AccountGroupCard({ group, currency, onAddAsset }: Props) {
  const openAddAccount = useAddAccount();
  const key = group.key ?? "";
  const accounts = group.accounts ?? [];
  const empty = accounts.length === 0;
  const isProperty = key === "property";
  const name = text.groups[key] ?? key;
  const total = group.total ?? "0";

  return (
    <section
      aria-label={name}
      className={`flex h-72 flex-col overflow-hidden rounded-2xl bg-card ${
        empty && isProperty
          ? "border border-dashed border-ink/40"
          : "border border-line"
      }`}
    >
      <div className="flex items-start justify-between gap-2 border-b border-line px-4 py-3">
        {/* The count always sits on its own line under the name, whatever the card's width. */}
        <h2 className="text-sm font-semibold">
          {name}
          <span className="block text-xs font-normal text-ink/70">
            {text.card.count(group.accountCount ?? accounts.length, key)}
          </span>
        </h2>
        <span
          className={`text-lg font-semibold tabular-nums ${
            empty ? "text-ink/70" : ""
          }`}
        >
          {formatMoney(total, currency)}
        </span>
      </div>
      {empty ? (
        <p className="flex flex-1 items-center justify-center px-4 py-6 text-center text-sm text-ink/70">
          {isProperty ? text.card.emptyProperty : text.card.noAccounts}
        </p>
      ) : (
        // The card keeps its height; a long list scrolls inside it.
        <ul className="min-h-0 flex-1 overflow-y-auto">
          {accounts.map((account) => (
            <AccountRow key={account.id} account={account} />
          ))}
        </ul>
      )}
      {/* Every card ends with its own way to add to it: a text link that darkens on hover. */}
      <div className="shrink-0 border-t border-line px-4 py-3">
        {isProperty ? (
          onAddAsset && (
            <button type="button" onClick={onAddAsset} className={textLink}>
              {text.card.add[key]}
            </button>
          )
        ) : (
          <button
            type="button"
            onClick={() => openAddAccount(addKinds[key] ?? "cash")}
            className={textLink}
          >
            {text.card.add[key]}
          </button>
        )}
      </div>
    </section>
  );
}
