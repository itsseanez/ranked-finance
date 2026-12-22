import { createContext, useContext, type ReactNode } from "react";

/** The element id of the slot's landmark (desktop) or sheet body (phones); toggles point at it. */
export const SIDE_PANEL_ID = "side-panel";
/** The top bar's "Show accounts" button, so focus can move to it when the panel hides. */
export const SHOW_ACCOUNTS_ID = "show-accounts";

export type Override = { owner: string; label: string; children: ReactNode };

export type SidePanel = {
  /** Desktop only: whether the accounts panel is shown. Remembered across reloads. */
  open: boolean;
  setOpen: (open: boolean) => void;
  /** What the slot shows: the accounts panel, or what a page supplied through SidePanelContent. */
  content: ReactNode;
  /** Names the slot's landmark and the phone button ("Accounts", or "Settings"). */
  label: string;
  /** True only for the accounts panel; a page's own content (Settings' sections) always shows. */
  hideable: boolean;
  /** Phones only: whether the slot's content is open as a sheet. Closes on any page change. */
  sheetOpen: boolean;
  setSheetOpen: (open: boolean) => void;
};

export type Registry = {
  set: (override: Override) => void;
  clear: (owner: string) => void;
};

export const SidePanelContext = createContext<SidePanel | null>(null);
export const RegistryContext = createContext<Registry | null>(null);

/** The shell's side panel: its content, label, and the desktop hide/show choice. */
export function useSidePanel(): SidePanel {
  const panel = useContext(SidePanelContext);
  if (!panel) throw new Error("useSidePanel needs a SidePanelProvider");
  return panel;
}
