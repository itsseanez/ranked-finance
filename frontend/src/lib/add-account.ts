import { createContext, useContext } from "react";

export type AddAccountKind = "cash" | "investment" | "debt";

/** Opens the add-account pop-up, optionally titled and preset for one kind of account. */
export const AddAccountContext = createContext<
  ((kind?: AddAccountKind) => void) | null
>(null);

export function useAddAccount(): (kind?: AddAccountKind) => void {
  const open = useContext(AddAccountContext);
  if (!open) throw new Error("useAddAccount needs an AddAccountProvider");
  return open;
}
