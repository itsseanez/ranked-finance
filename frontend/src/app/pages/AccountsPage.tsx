import { Plus } from "lucide-react";
import { useEffect, useRef } from "react";
import { useSearchParams } from "react-router";
import { AccountsByType } from "@/features/accounts/AccountsByType";
import { withoutAdd } from "@/features/accounts/accounts-view";
import { text } from "@/features/accounts/text";
import { text as connectionText } from "@/features/connections/text";
import { useAddAccount, type AddAccountKind } from "@/lib/add-account";
import { PageSubtitle } from "@/components/PageSubtitle";
import { PageTitle } from "@/components/PageTitle";

const kinds: AddAccountKind[] = ["cash", "investment", "debt"];

const connectButtonClass =
  "inline-flex h-12 shrink-0 items-center gap-2 rounded-xl bg-accent-fill px-5 text-[15px] font-semibold text-white hover:bg-accent-fill/90 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent";

/** Accounts by type: the Cash, Investments, Liabilities, and Property & other cards. */
export function AccountsPage() {
  const openAddAccount = useAddAccount();
  // Old links (Home's cards used to point here) say ?add=cash|investment|debt. Open the pop-up on
  // that kind once, then drop the param so a refresh doesn't reopen it. The ref keeps React
  // StrictMode's second effect run from opening it twice.
  const [params, setParams] = useSearchParams();
  const requested = params.get("add");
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
    setParams(withoutAdd(params), { replace: true });
  }, [requested, openAddAccount, params, setParams]);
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
      <div className="mt-6">
        <AccountsByType />
      </div>
    </div>
  );
}
