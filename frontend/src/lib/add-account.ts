import { createContext, useContext } from "react";

export type AddAccountKind = "cash" | "investment" | "debt";

/** Which liability the pop-up is for: titles it, and a card also presets the debt type. */
export type AddAccountPreset = { liability?: "card" | "loan" };

export type OpenAddAccount = (
  kind?: AddAccountKind,
  preset?: AddAccountPreset,
) => void;

/** Opens the add-account pop-up, optionally titled and preset for one kind of account. */
export const AddAccountContext = createContext<OpenAddAccount | null>(null);

export function useAddAccount(): OpenAddAccount {
  const open = useContext(AddAccountContext);
  if (!open) throw new Error("useAddAccount needs an AddAccountProvider");
  return open;
}

/**
 * Opens the add-asset pop-up (a home, car, or other). The shell owns it, like the add-account
 * pop-up, so it survives whatever opened it closing (the phone accounts sheet closes first).
 */
export const AddAssetContext = createContext<(() => void) | null>(null);

export function useAddAsset(): () => void {
  const open = useContext(AddAssetContext);
  if (!open) throw new Error("useAddAsset needs an AddAccountProvider");
  return open;
}
