import { Plus } from "lucide-react";
import { useEffect, useId, useRef } from "react";
import { useSearchParams } from "react-router";
import { text } from "@/app/pages/text";
import { FormError } from "@/components/Field";
import { PageSubtitle } from "@/components/PageSubtitle";
import { PageTitle } from "@/components/PageTitle";
import { card } from "@/components/styles";
import { AccountRow } from "@/features/accounts/AccountRow";
import { AccountMenuActions } from "@/features/accounts/AccountMenuActions";
import { useAccounts, type Account } from "@/features/accounts/api";
import { HiddenAndClosed } from "@/features/accounts/HiddenAndClosed";
import { text as accountText } from "@/features/accounts/text";
import { text as connectionText } from "@/features/connections/text";
import { useCanEdit } from "@/lib/can-edit";
import { useMe } from "@/lib/me";
import { useAddAccount, type AddAccountKind } from "@/lib/add-account";
import { messageFor } from "@/lib/errors";
import { useNetWorth, type NetWorthGroup } from "@/lib/net-worth";
import { withoutAdd } from "@/lib/net-worth-filter";

const kinds: AddAccountKind[] = ["cash", "investment", "debt"];

const connectButtonClass =
  "inline-flex h-12 shrink-0 items-center gap-2 rounded-xl bg-accent-fill px-5 text-[15px] font-semibold text-on-accent hover:bg-accent-fill/90 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent";

/**
 * Old links (`/accounts?add=<kind>`, `/settings?add=<kind>`) arrive here with `?add=`. Open the
 * pop-up on that kind once, then drop the param so a refresh doesn't reopen it. The ref keeps
 * React StrictMode's second effect run from opening it twice.
 */
function useAddParam() {
  const openAddAccount = useAddAccount();
  // A guest adds nothing: the link's param is still removed, but no pop-up opens. It waits for the
  // role, so a member's link isn't used up before anyone knows they may add.
  const canEdit = useCanEdit();
  const roleKnown = !useMe().isPending;
  const [params, setParams] = useSearchParams();
  const requested = params.get("add");
  const handled = useRef(false);
  useEffect(() => {
    if (requested === null) {
      handled.current = false;
      return;
    }
    if (handled.current || !roleKnown) return;
    handled.current = true;
    if (canEdit && kinds.includes(requested as AddAccountKind))
      openAddAccount(requested as AddAccountKind);
    setParams(withoutAdd(params), { replace: true, preventScrollReset: true });
  }, [requested, openAddAccount, params, setParams, canEdit, roleKnown]);
}

function TypeGroup({
  group,
  currency,
  fullAccounts,
}: {
  group: NetWorthGroup;
  currency: string;
  /** The same accounts in full, by id: the menu's dialogs need more than a row shows. */
  fullAccounts: Map<string | undefined, Account>;
}) {
  const headingId = useId();
  const key = group.key ?? "";
  return (
    <section aria-labelledby={headingId} className={card}>
      <h2 id={headingId} className="px-4 pt-3 pb-2 text-[15px] font-semibold">
        {accountText.typeGroups[key] ?? key}
      </h2>
      <ul className="border-t border-line">
        {(group.accounts ?? []).map((account) => {
          const full = fullAccounts.get(account.id);
          return (
            <AccountRow
              key={account.id}
              account={account}
              currency={account.currency ?? currency}
              menu={full && <AccountMenuActions account={full} />}
            />
          );
        })}
      </ul>
    </section>
  );
}

/**
 * Settings, Accounts: every account in one plain list grouped by type (the server's groups, in
 * its order), then hidden and closed accounts in their own group at the end. Each row opens
 * Account detail and has the account's ··· menu, so it can be changed without leaving. One Connect button adds an account.
 */
export function SettingsAccountsPage() {
  const openAddAccount = useAddAccount();
  // A guest sees the household's accounts but adds none (each row's menu hides itself too).
  const canEdit = useCanEdit();
  useAddParam();
  const netWorth = useNetWorth();
  const groups = (netWorth.data?.groups ?? []).filter(
    (group) => (group.accounts?.length ?? 0) > 0,
  );
  const currency = netWorth.data?.currency ?? "USD";
  // "No accounts yet" only when there are none at all: hidden and closed ones list below.
  const accounts = useAccounts();
  const fullAccounts = new Map(
    (accounts.data ?? []).map((account) => [account.id, account]),
  );
  const anyHiddenOrClosed = (accounts.data ?? []).some(
    (account) => account.hidden || account.closedOn,
  );

  return (
    <div>
      <header className="flex items-start justify-between gap-4">
        <div>
          <PageTitle>{text.accounts.title}</PageTitle>
          <PageSubtitle>{text.accounts.subtitle}</PageSubtitle>
        </div>
        {canEdit && (
          <button
            type="button"
            onClick={() => openAddAccount(undefined, { chooseType: "all" })}
            aria-label={connectionText.connect.button}
            className={connectButtonClass}
          >
            <Plus className="size-4" aria-hidden />
            <span className="min-[900px]:hidden" aria-hidden>
              {connectionText.connect.phoneButton}
            </span>
            <span className="max-[899px]:hidden" aria-hidden>
              {connectionText.connect.button}
            </span>
          </button>
        )}
      </header>
      <div className="mt-6 flex flex-col gap-4">
        {netWorth.isPending && (
          <p className="text-sm text-ink/70">{text.accounts.loading}</p>
        )}
        {netWorth.isError && <FormError message={messageFor(netWorth.error)} />}
        {netWorth.isSuccess &&
          accounts.isSuccess &&
          groups.length === 0 &&
          !anyHiddenOrClosed && (
            <p className="text-[15px] text-ink/70">{text.accounts.empty}</p>
          )}
        {groups.map((group) => (
          <TypeGroup
            key={group.key}
            group={group}
            currency={currency}
            fullAccounts={fullAccounts}
          />
        ))}
        <HiddenAndClosed />
      </div>
    </div>
  );
}
