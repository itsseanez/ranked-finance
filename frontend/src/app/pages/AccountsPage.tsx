import { Plus } from "lucide-react";
import { useEffect, useRef } from "react";
import { Navigate, useLocation, useSearchParams } from "react-router";
import { AccountSections } from "@/features/accounts/AccountSections";
import { AccountsNetWorth } from "@/features/accounts/AccountsNetWorth";
import { AccountsSummary } from "@/features/accounts/AccountsSummary";
import { HiddenAndClosed } from "@/features/accounts/HiddenAndClosed";
import { withoutAdd } from "@/features/accounts/accounts-filter";
import { text } from "@/features/accounts/text";
import { text as connectionText } from "@/features/connections/text";
import { useAddAccount, type AddAccountKind } from "@/lib/add-account";
import { PageSubtitle } from "@/components/PageSubtitle";
import { PageTitle } from "@/components/PageTitle";

const kinds: AddAccountKind[] = ["cash", "investment", "debt"];

const connectButtonClass =
  "inline-flex h-12 shrink-0 items-center gap-2 rounded-xl bg-accent-fill px-5 text-[15px] font-semibold text-white hover:bg-accent-fill/90 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent";

/**
 * Where an old Accounts link now lives, or null to stay. By bank is gone (Dec 22, 2026): one
 * account's row (`?account=<id>`) is now its own page, and bank logins (`?view=bank`,
 * `#connection-<id>`) are in Settings, Institutions.
 */
function redirectFor(params: URLSearchParams, hash: string): string | null {
  const account = params.get("account");
  if (account) return `/accounts/${encodeURIComponent(account)}`;
  if (params.get("view") === "bank") return "/settings#institutions";
  if (hash.startsWith("#connection-")) return `/settings${hash}`;
  return null;
}

/**
 * Accounts, laid out like Monarch's: net worth with its chart and a type filter on top, one
 * collapsible section per type, a summary by type beside them (below them on a phone), and the
 * hidden and closed accounts at the foot.
 */
export function AccountsPage() {
  const openAddAccount = useAddAccount();
  const { hash } = useLocation();
  // Old links (Home's cards used to point here) say ?add=cash|investment|debt. Open the pop-up on
  // that kind once, then drop the param so a refresh doesn't reopen it. The ref keeps React
  // StrictMode's second effect run from opening it twice.
  const [params, setParams] = useSearchParams();
  const redirect = redirectFor(params, hash);
  const requested = redirect === null ? params.get("add") : null;
  const handled = useRef(false);
  useEffect(() => {
    if (requested === null) {
      handled.current = false;
      return;
    }
    if (handled.current) return;
    handled.current = true;
    if (kinds.includes(requested as AddAccountKind))
      openAddAccount(requested as AddAccountKind);
    setParams(withoutAdd(params), { replace: true, preventScrollReset: true });
  }, [requested, openAddAccount, params, setParams]);
  if (redirect !== null) return <Navigate replace to={redirect} />;
  return (
    <div className="mx-auto max-w-[1160px]">
      <header className="flex items-start justify-between gap-4">
        <div>
          <PageTitle>{text.page.title}</PageTitle>
          <PageSubtitle className="max-[899px]:hidden">
            {text.page.subtitle}
          </PageSubtitle>
        </div>
        <button
          type="button"
          onClick={() => openAddAccount()}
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
      </header>
      <div className="mt-6 flex flex-col gap-6">
        <AccountsNetWorth />
        {/* Two columns once the summary fits beside the list; one below that, summary last. */}
        <div className="grid items-start gap-6 min-[1200px]:grid-cols-[minmax(0,1fr)_340px]">
          <div className="flex min-w-0 flex-col gap-4">
            <AccountSections />
            <HiddenAndClosed />
          </div>
          <div className="min-[1200px]:sticky min-[1200px]:top-6">
            <AccountsSummary />
          </div>
        </div>
      </div>
    </div>
  );
}
