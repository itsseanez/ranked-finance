import { useId } from "react";
import { card } from "@/components/styles";
import {
  assetGroupKeys,
  liabilityGroupKeys,
} from "@/features/accounts/accounts-filter";
import {
  useNetWorthSummary,
  type NetWorthGroup,
} from "@/features/accounts/api";
import { text } from "@/features/accounts/text";
import { formatMoney } from "@/lib/money";

function SummaryList({
  title,
  groups,
  currency,
}: {
  title: string;
  groups: NetWorthGroup[];
  currency: string;
}) {
  const id = useId();
  if (groups.length === 0) return null;
  return (
    <div className="border-t border-line px-5 py-4 first-of-type:border-t-0">
      <h3
        id={id}
        className="text-xs font-semibold tracking-wide text-ink/70 uppercase"
      >
        {title}
      </h3>
      <ul aria-labelledby={id} className="mt-2 flex flex-col gap-2">
        {groups.map((group) => (
          <li
            key={group.key}
            className="flex items-baseline justify-between gap-3 text-[15px]"
          >
            <span>
              <span>{text.typeGroups[group.key ?? ""] ?? group.key}</span>
              <span className="block text-xs text-ink/70">
                {text.typeCard.count(group.accountCount ?? 0, group.key ?? "")}
              </span>
            </span>
            <span className="font-semibold tabular-nums">
              {formatMoney(group.total ?? "0", currency)}
            </span>
          </li>
        ))}
      </ul>
    </div>
  );
}

/**
 * The summary beside the list (below it on a phone): Assets (cash, investments, property) and
 * Liabilities (credit cards, loans), each type with its server subtotal. Types with nothing in
 * them are left out, and so is the whole card on a new install; nothing is added up here.
 */
export function AccountsSummary() {
  const titleId = useId();
  const netWorth = useNetWorthSummary();
  if (!netWorth.data) return null;
  const currency = netWorth.data.currency ?? "USD";
  // The server's count leaves hidden accounts out but its total includes them, so a group stays
  // when it has a visible account or a total other than zero (a check on the string, no adding).
  const withAccounts = (netWorth.data.groups ?? []).filter(
    (group) =>
      (group.accountCount ?? group.accounts?.length ?? 0) > 0 ||
      /[1-9]/.test(group.total ?? ""),
  );
  if (withAccounts.length === 0) return null;
  const pick = (keys: readonly string[]) =>
    withAccounts.filter((group) => keys.includes(group.key ?? ""));
  return (
    <aside aria-labelledby={titleId} className={card}>
      <h2 id={titleId} className="px-5 pt-4 text-[15px] font-semibold">
        {text.summary.title}
      </h2>
      <SummaryList
        title={text.summary.assets}
        groups={pick(assetGroupKeys)}
        currency={currency}
      />
      <SummaryList
        title={text.summary.liabilities}
        groups={pick(liabilityGroupKeys)}
        currency={currency}
      />
    </aside>
  );
}
