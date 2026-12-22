import { useState } from "react";
import { FormError } from "@/components/Field";
import { AccountGroupCard } from "@/features/accounts/AccountGroupCard";
import { useAccountsFilter } from "@/features/accounts/accounts-filter";
import { AddAssetDialog } from "@/features/accounts/AddAssetDialog";
import { useNetWorthSummary } from "@/features/accounts/api";
import { text } from "@/features/accounts/text";
import { messageFor } from "@/lib/errors";

/**
 * The Accounts list: one collapsible section per type (Cash, Investments, Credit cards, Loans,
 * Property & other), in the server's order, each with its server-computed subtotal and an Add
 * button. With a type filter on, only that type's section shows.
 */
export function AccountSections() {
  const [addingAsset, setAddingAsset] = useState(false);
  const [filter] = useAccountsFilter();
  const netWorth = useNetWorthSummary();
  if (netWorth.isPending)
    return <p className="text-sm text-ink/70">{text.list.loading}</p>;
  if (netWorth.isError)
    return <FormError message={messageFor(netWorth.error)} />;
  const currency = netWorth.data.currency ?? "USD";
  const groups = (netWorth.data.groups ?? []).filter(
    (group) => filter === null || group.key === filter,
  );
  return (
    <div className="flex flex-col gap-4">
      {groups.map((group) => (
        <AccountGroupCard
          key={group.key}
          group={group}
          currency={currency}
          onAddAsset={() => setAddingAsset(true)}
        />
      ))}
      {addingAsset && <AddAssetDialog onClose={() => setAddingAsset(false)} />}
    </div>
  );
}
