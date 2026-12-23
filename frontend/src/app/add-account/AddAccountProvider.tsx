import { useCallback, useState, type ReactNode } from "react";
import {
  AddAccountDialog,
  type TypeChoice,
} from "@/app/add-account/AddAccountDialog";
import { AddAssetDialog } from "@/features/accounts/AddAssetDialog";
import { AddManualAccountDialog } from "@/features/accounts/AddManualAccountDialog";
import { useConnections } from "@/features/connections/api";
import { useBankLink } from "@/features/connections/use-bank-link";
import {
  AddAccountContext,
  AddAssetContext,
  LinkBankContext,
  type AddAccountKind,
  type AddAccountPreset,
  type AddAssetOptions,
} from "@/lib/add-account";

type State = {
  open: boolean;
  kind?: AddAccountKind;
  liability?: AddAccountPreset["liability"];
  manual: boolean;
  /** Set when the type list (step 1) is part of this flow, so step 2 can go back to it. */
  chooseType?: AddAccountPreset["chooseType"];
  step: "type" | "method";
  /** "Keep this account private", chosen in the pop-up; off (shared) each time it opens. */
  keepPrivate: boolean;
};

const CLOSED: State = {
  open: false,
  manual: false,
  step: "method",
  keepPrivate: false,
};

/**
 * Owns the add-account pop-up and the one Plaid flow behind it, so any page can call
 * `useAddAccount()`. Without Plaid it opens the manual form directly. Also owns the add-asset
 * pop-up (`useAddAsset()`).
 */
export function AddAccountProvider({ children }: { children: ReactNode }) {
  const connections = useConnections();
  const bankLink = useBankLink();
  const [state, setState] = useState<State>(CLOSED);
  const [asset, setAsset] = useState<AddAssetOptions | null>(null);
  const openAddAsset = useCallback(
    (options?: AddAssetOptions) => setAsset(options ?? {}),
    [],
  );
  // True when the bank link was started from a page's own button: its error shows there, not in
  // the pop-up.
  const [direct, setDirect] = useState(false);
  const { clearError } = bankLink;

  const openAddAccount = useCallback(
    (kind?: AddAccountKind, preset?: AddAccountPreset) => {
      clearError();
      setDirect(false);
      setState({
        open: true,
        kind,
        liability: preset?.liability,
        manual: false,
        chooseType: preset?.chooseType,
        step: preset?.chooseType ? "type" : "method",
        keepPrivate: false,
      });
    },
    [clearError],
  );
  const choose = (choice: TypeChoice) => {
    if ("asset" in choice) {
      // One modal at a time: the list closes, then the asset dialog opens.
      setState(CLOSED);
      setAsset(choice.asset);
      return;
    }
    setState((s) => ({
      ...s,
      kind: choice.account,
      liability: choice.liability,
      manual: false,
      step: "method",
    }));
  };
  const goBack = state.chooseType
    ? () => setState((s) => ({ ...s, step: "type", manual: false }))
    : undefined;
  const close = () => {
    clearError();
    setState(CLOSED);
  };

  // Plaid Link took over: the pop-up's job is done.
  if (state.open && bankLink.linkOpen) {
    setState({ ...state, open: false, manual: false });
  }
  // A failure after Link opened (Link error, failed exchange): bring the pop-up back to show it.
  // Closing clears the error, so this can't loop.
  if (!state.open && bankLink.error && !direct) {
    setState({ ...state, open: true, manual: false });
  }

  const plaidConfigured = connections.data?.plaidConfigured;
  const { itemLimit, itemsUsed } = connections.data ?? {};
  const atLimit =
    itemLimit != null && itemsUsed != null && itemsUsed >= itemLimit;
  const showManual =
    state.step === "method" && (state.manual || plaidConfigured === false);

  const onPlaid = () => {
    if (plaidConfigured !== true || atLimit) return;
    // Shared is the default, so only a private choice is sent.
    bankLink.start(state.keepPrivate ? "private" : undefined);
  };

  const linkBank = {
    start: (visibility?: "private") => {
      if (plaidConfigured !== true || atLimit) return;
      setDirect(true);
      bankLink.start(visibility);
    },
    busy: bankLink.busy,
    error: direct ? bankLink.error : null,
  };

  return (
    <AddAccountContext value={openAddAccount}>
      <LinkBankContext value={linkBank}>
        <AddAssetContext value={openAddAsset}>{children}</AddAssetContext>
      </LinkBankContext>
      {asset && (
        <AddAssetDialog
          initialTab={asset.tab}
          namePlaceholder={asset.namePlaceholder}
          onClose={() => setAsset(null)}
        />
      )}
      {state.open && showManual && (
        <AddManualAccountDialog
          initialKind={state.kind ?? "cash"}
          initialDebtType={state.liability === "card" ? "card" : ""}
          initialPrivate={state.keepPrivate}
          onBack={goBack}
          onClose={close}
        />
      )}
      {state.open && !showManual && (
        <AddAccountDialog
          step={state.step}
          chooseType={state.chooseType}
          kind={state.kind}
          liability={state.liability}
          plaidDisabled={plaidConfigured !== true || atLimit || bankLink.busy}
          manualDisabled={bankLink.busy}
          limit={
            atLimit && itemLimit != null && itemsUsed != null
              ? { used: itemsUsed, limit: itemLimit }
              : null
          }
          error={bankLink.error}
          keepPrivate={state.keepPrivate}
          onKeepPrivateChange={(keepPrivate) =>
            setState((s) => ({ ...s, keepPrivate }))
          }
          onChoose={choose}
          onBack={goBack}
          onPlaid={onPlaid}
          onManual={() => setState((s) => ({ ...s, manual: true }))}
          onClose={close}
        />
      )}
      {bankLink.element}
    </AddAccountContext>
  );
}
