import { useState } from "react";
import { FormError } from "@/components/Field";
import { AccountGroupCard } from "@/features/accounts/AccountGroupCard";
import { AddAssetDialog } from "@/features/accounts/AddAssetDialog";
import { useNetWorthSummary } from "@/features/accounts/api";
import { text } from "@/features/accounts/text";
import { messageFor } from "@/lib/errors";

/**
 * Accounts by type: Cash, Investments, Liabilities, and Property & other, each with its
 * server-computed subtotal, every account's status (needs reconnect, entered by hand, not in net
 * worth), and an Add button. These cards were on Home until Dec 22, 2026.
 */
export function AccountsByType() {
  const [addingAsset, setAddingAsset] = useState(false);
  const netWorth = useNetWorthSummary();
  if (netWorth.isPending)
    return <p className="text-sm text-ink/70">{text.list.loading}</p>;
  if (netWorth.isError)
    return <FormError message={messageFor(netWorth.error)} />;
  const currency = netWorth.data.currency ?? "USD";
  return (
    // Two across only when each card gets about 342px, enough for a name, a bank and a balance.
    // A container query measures the space the cards actually have.
    <div className="@container">
      <div className="grid gap-4 @min-[700px]:grid-cols-2">
        {(netWorth.data.groups ?? []).map((group) => (
          <AccountGroupCard
            key={group.key}
            group={group}
            currency={currency}
            onAddAsset={() => setAddingAsset(true)}
          />
        ))}
      </div>
      {addingAsset && <AddAssetDialog onClose={() => setAddingAsset(false)} />}
    </div>
  );
}
