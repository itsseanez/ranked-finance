import { createContext, useContext } from "react";

export type AddAccountKind = "cash" | "investment" | "debt";

/**
 * Which liability the pop-up is for (a card also presets the debt type), or `chooseType` to open
 * on the type list first, limited to a side or showing every type.
 */
export type AddAccountPreset = {
  liability?: "card" | "loan";
  chooseType?: "all" | "asset" | "debt";
};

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
export type AddAssetOptions = {
  /** Which tab the dialog opens on; the home tab by default. */
  tab?: "home" | "other";
  /** A placeholder for the name field on the "other" tab (for example "Car"). */
  namePlaceholder?: string;
};

export const AddAssetContext = createContext<
  ((options?: AddAssetOptions) => void) | null
>(null);

export function useAddAsset(): (options?: AddAssetOptions) => void {
  const open = useContext(AddAssetContext);
  if (!open) throw new Error("useAddAsset needs an AddAccountProvider");
  return open;
}

/** Starts the one Plaid flow directly (no pop-up); its error shows on the page that started it. */
export type LinkBank = {
  /** Its accounts are shared with the household unless `visibility` is "private". */
  start: (visibility?: "private") => void;
  busy: boolean;
  error: string | null;
};

export const LinkBankContext = createContext<LinkBank | null>(null);

export function useLinkBank(): LinkBank {
  const link = useContext(LinkBankContext);
  if (!link) throw new Error("useLinkBank needs an AddAccountProvider");
  return link;
}
