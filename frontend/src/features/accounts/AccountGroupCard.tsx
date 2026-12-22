import { InstitutionMark } from "@/components/InstitutionMark";
import { ChevronRight, Plus } from "lucide-react";
import { Link } from "react-router";
import { useAddAccount, type AddAccountKind } from "@/lib/add-account";
import { accentButton, card, cardDashed } from "@/components/styles";
import {
  type NetWorthAccount,
  type NetWorthGroup,
} from "@/features/accounts/api";
import { text } from "@/features/accounts/text";
import { formatMoney } from "@/lib/money";
import { relativeDay } from "@/lib/relative-date";

const warning = "text-warn";

/** Which kind the add-account form opens on for each card. */
const addKinds: Record<string, AddAccountKind> = {
  cash: "cash",
  investments: "investment",
  credit_cards: "debt",
  loans: "debt",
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
          ? text.typeCard.notInNetWorth.duplicate
          : text.typeCard.notInNetWorth.currency,
      warn: true,
    };
  if (account.connectionStatus === "needs_reconnect")
    return { message: text.typeCard.needsReconnect, warn: true };
  if (account.needsUpdate)
    return { message: text.typeCard.enteredByHand(when), warn: true };
  if (account.equity != null)
    return {
      message: text.typeCard.equity(formatMoney(account.equity, currency)),
      warn: false,
    };
  return { message: when ? text.typeCard.updated(when) : "", warn: false };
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
        className="flex items-center gap-3 px-4 py-3 hover:bg-ink/5 focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-accent"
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

/** One of the four cards in Accounts, By type: the group's name, count, and server-computed subtotal, then a row per account. Every card is the same height. */
export function AccountGroupCard({ group, currency, onAddAsset }: Props) {
  const openAddAccount = useAddAccount();
  const key = group.key ?? "";
  const accounts = group.accounts ?? [];
  const empty = accounts.length === 0;
  const isProperty = key === "property";
  const name = text.typeGroups[key] ?? key;
  const total = group.total ?? "0";
  const onAdd = isProperty
    ? onAddAsset
    : () => openAddAccount(addKinds[key] ?? "cash");
  const addButton = onAdd && (
    <button
      type="button"
      onClick={onAdd}
      aria-label={text.typeCard.add[key]}
      className={accentButton}
    >
      <Plus className="size-3.5" aria-hidden />
      {text.typeCard.addShort}
    </button>
  );

  return (
    <section
      aria-label={name}
      className={`flex h-72 flex-col overflow-hidden ${
        empty && isProperty ? cardDashed : card
      }`}
    >
      <div className="flex items-start justify-between gap-2 border-b border-line px-4 py-3">
        {/* The add button sits to the right of the name and count, centered on the two lines. */}
        <div className="flex min-w-0 items-center gap-3">
          <div className="min-w-0">
            <h2 className="text-sm font-semibold">{name}</h2>
            <p className="text-xs text-ink/70">
              {text.typeCard.count(group.accountCount ?? accounts.length, key)}
            </p>
          </div>
          {addButton}
        </div>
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
          {isProperty ? text.typeCard.emptyProperty : text.typeCard.noAccounts}
        </p>
      ) : (
        // The card keeps its height; a long list scrolls inside it.
        <ul className="min-h-0 flex-1 overflow-y-auto">
          {accounts.map((account) => (
            <AccountRow key={account.id} account={account} />
          ))}
        </ul>
      )}
    </section>
  );
}
