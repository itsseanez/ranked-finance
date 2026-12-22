import { ChevronDown, Plus } from "lucide-react";
import { useId, useState } from "react";
import { AccountRow } from "@/features/accounts/AccountRow";
import {
  useAddAccount,
  type AddAccountKind,
  type AddAccountPreset,
} from "@/lib/add-account";
import { accentButton, card, cardDashed } from "@/components/styles";
import { text } from "@/features/accounts/text";
import { formatMoney } from "@/lib/money";
import type { NetWorthGroup } from "@/lib/net-worth";

/** Which kind the add-account form opens on for each card, and which liability it is titled for. */
const addKinds: Record<
  string,
  { kind: AddAccountKind; preset?: AddAccountPreset }
> = {
  cash: { kind: "cash" },
  investments: { kind: "investment" },
  credit_cards: { kind: "debt", preset: { liability: "card" } },
  loans: { kind: "debt", preset: { liability: "loan" } },
};

type Props = {
  group: NetWorthGroup;
  currency: string;
  /** Opens "Add an asset"; only the Property & other section shows the button. */
  onAddAsset?: () => void;
};

/**
 * One section of the Accounts list: a header button that opens and closes it (the group's name,
 * count, and server-computed subtotal), an Add button beside it, then a row per account. Every
 * section starts open.
 */
export function AccountGroupCard({ group, currency, onAddAsset }: Props) {
  const openAddAccount = useAddAccount();
  const [open, setOpen] = useState(true);
  const bodyId = useId();
  const key = group.key ?? "";
  const accounts = group.accounts ?? [];
  const empty = accounts.length === 0;
  const isProperty = key === "property";
  const name = text.typeGroups[key] ?? key;
  const total = group.total ?? "0";
  const onAdd = isProperty
    ? onAddAsset
    : () => {
        const add = addKinds[key] ?? addKinds.cash;
        // Cash and investments pass no preset, so their call stays `open(kind)`.
        if (add.preset) openAddAccount(add.kind, add.preset);
        else openAddAccount(add.kind);
      };

  return (
    <section
      aria-label={name}
      className={`overflow-hidden ${empty && isProperty ? cardDashed : card}`}
    >
      <div className="flex items-center gap-2 pr-4">
        <h2 className="min-w-0 flex-1">
          <button
            type="button"
            aria-expanded={open}
            aria-controls={bodyId}
            onClick={() => setOpen((v) => !v)}
            className="flex w-full items-center gap-3 rounded-tl-2xl py-3 pl-4 text-left hover:bg-ink/5 focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-accent"
          >
            <ChevronDown
              className={`size-4 shrink-0 text-ink/70 transition-transform motion-reduce:transition-none ${
                open ? "" : "-rotate-90"
              }`}
              aria-hidden
            />
            <span className="min-w-0 flex-1">
              <span className="block text-[15px] font-semibold">{name}</span>
              {/* Spaces keep the button's accessible name readable: "Cash 1 account $300". */}{" "}
              <span className="block text-xs text-ink/70">
                {text.typeCard.count(
                  group.accountCount ?? accounts.length,
                  key,
                )}
              </span>
            </span>{" "}
            <span
              className={`pr-2 text-lg font-semibold tabular-nums ${
                empty ? "text-ink/70" : ""
              }`}
            >
              {formatMoney(total, currency)}
            </span>
          </button>
        </h2>
        {onAdd && (
          <button
            type="button"
            onClick={onAdd}
            aria-label={text.typeCard.add[key]}
            className={accentButton}
          >
            <Plus className="size-3.5" aria-hidden />
            {text.typeCard.addShort}
          </button>
        )}
      </div>
      <div id={bodyId} hidden={!open} className="border-t border-line">
        {empty ? (
          <p className="px-4 py-6 text-center text-sm text-ink/70">
            {isProperty
              ? text.typeCard.emptyProperty
              : text.typeCard.noAccounts}
          </p>
        ) : (
          <ul>
            {accounts.map((account) => (
              <AccountRow
                key={account.id}
                account={account}
                currency={account.currency ?? currency}
              />
            ))}
          </ul>
        )}
      </div>
    </section>
  );
}
