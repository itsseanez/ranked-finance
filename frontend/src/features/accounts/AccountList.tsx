import { Fragment, type ReactNode } from "react";
import { FormError } from "@/components/Field";
import { AccountCard, AccountRows } from "@/features/accounts/AccountCard";
import { groupAccounts, useAccounts } from "@/features/accounts/api";
import { text } from "@/features/accounts/text";
import { messageFor } from "@/lib/errors";

type AccountListProps = {
  /**
   * Wraps a bank connection's account rows in that connection's card. The settings page supplies
   * it (the connections feature owns that card); null falls back to an institution card.
   */
  connectionCard?: (connectionId: string, rows: ReactNode) => ReactNode;
};

/** Every account: one card per bank connection or institution, closed accounts last. */
export function AccountList({ connectionCard }: AccountListProps) {
  const accounts = useAccounts();

  if (accounts.isPending) {
    return <p className="text-sm text-ink/70">{text.list.loading}</p>;
  }
  if (accounts.isError) {
    return <FormError message={messageFor(accounts.error)} />;
  }
  if (accounts.data.length === 0) {
    return (
      <p className="rounded-2xl border border-line bg-card p-5 text-[15px] text-ink/70">
        {text.list.empty}
      </p>
    );
  }
  return (
    <div className="flex flex-col gap-4">
      {groupAccounts(accounts.data).map((group) => {
        const card =
          group.connectionId &&
          connectionCard?.(
            group.connectionId,
            <AccountRows accounts={group.accounts} />,
          );
        return card ? (
          <Fragment key={group.key}>{card}</Fragment>
        ) : (
          <AccountCard key={group.key} group={group} />
        );
      })}
    </div>
  );
}
