import { useCallback, useState, type ReactNode } from "react";
import { AddAccountDialog } from "@/app/add-account/AddAccountDialog";
import { AddAssetDialog } from "@/features/accounts/AddAssetDialog";
import { AddManualAccountDialog } from "@/features/accounts/AddManualAccountDialog";
import { useConnections } from "@/features/connections/api";
import { useBankLink } from "@/features/connections/use-bank-link";
import {
  AddAccountContext,
  AddAssetContext,
  type AddAccountKind,
  type AddAccountPreset,
} from "@/lib/add-account";

type State = {
  open: boolean;
  kind?: AddAccountKind;
  liability?: AddAccountPreset["liability"];
  manual: boolean;
};

const CLOSED: State = { open: false, manual: false };

/**
 * Owns the add-account pop-up and the one Plaid flow behind it, so any page can call
 * `useAddAccount()`. Without Plaid it opens the manual form directly. Also owns the add-asset
 * pop-up (`useAddAsset()`).
 */
export function AddAccountProvider({ children }: { children: ReactNode }) {
  const connections = useConnections();
  const bankLink = useBankLink();
  const [state, setState] = useState<State>(CLOSED);
  const [addingAsset, setAddingAsset] = useState(false);
  const openAddAsset = useCallback(() => setAddingAsset(true), []);
  const { clearError } = bankLink;

  const openAddAccount = useCallback(
    (kind?: AddAccountKind, preset?: AddAccountPreset) => {
      clearError();
      setState({
        open: true,
        kind,
        liability: preset?.liability,
        manual: false,
      });
    },
    [clearError],
  );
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
  if (!state.open && bankLink.error) {
    setState({ ...state, open: true, manual: false });
  }

  const plaidConfigured = connections.data?.plaidConfigured;
  const { itemLimit, itemsUsed } = connections.data ?? {};
  const atLimit =
    itemLimit != null && itemsUsed != null && itemsUsed >= itemLimit;
  const showManual = state.manual || plaidConfigured === false;

  const onPlaid = () => {
    if (plaidConfigured !== true || atLimit) return;
    bankLink.start();
  };

  return (
    <AddAccountContext value={openAddAccount}>
      <AddAssetContext value={openAddAsset}>{children}</AddAssetContext>
      {addingAsset && <AddAssetDialog onClose={() => setAddingAsset(false)} />}
      {state.open && showManual && (
        <AddManualAccountDialog
          initialKind={state.kind ?? "cash"}
          initialDebtType={state.liability === "card" ? "card" : ""}
          onClose={close}
        />
      )}
      {state.open && !showManual && (
        <AddAccountDialog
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
          onPlaid={onPlaid}
          onManual={() => setState((s) => ({ ...s, manual: true }))}
          onClose={close}
        />
      )}
      {bankLink.element}
    </AddAccountContext>
  );
}
