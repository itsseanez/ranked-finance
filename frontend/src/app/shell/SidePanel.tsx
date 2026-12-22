import {
  useCallback,
  useContext,
  useId,
  useLayoutEffect,
  useMemo,
  useState,
  type ReactNode,
} from "react";
import { useLocation } from "react-router";
import { panelText } from "@/app/shell/nav";
import {
  RegistryContext,
  SidePanelContext,
  type Override,
  type Registry,
  SIDE_PANEL_ID,
  type SidePanel,
} from "@/app/shell/side-panel-context";
import { AccountsPanel } from "@/features/accounts/AccountsPanel";
import { useMediaQuery } from "@/lib/use-media-query";

/** Remembered per browser; a blocked or empty storage just means "open". */
const OPEN_KEY = "accounts-panel-open";

function readOpen(): boolean {
  try {
    return localStorage.getItem(OPEN_KEY) !== "false";
  } catch {
    return true;
  }
}

function saveOpen(open: boolean) {
  try {
    localStorage.setItem(OPEN_KEY, String(open));
  } catch {
    // Storage can be blocked (private windows); the choice lasts for this visit.
  }
}

/** Holds the slot's content and the hide/show choice for everything inside the shell. */
export function SidePanelProvider({ children }: { children: ReactNode }) {
  const [open, setOpenState] = useState(readOpen);
  const [override, setOverride] = useState<Override | null>(null);
  const [sheetOpen, setSheetOpen] = useState(false);

  // Any page change (an account row, a Settings section, Back) closes the phone sheet.
  const { pathname, search } = useLocation();
  const [page, setPage] = useState(pathname + search);
  if (page !== pathname + search) {
    setPage(pathname + search);
    setSheetOpen(false);
  }
  // Starting an add flow from the sheet closes it first, so the pop-up isn't a second dialog on
  // top of it. Stable, so the panel element below only changes when the choice does.
  const closeSheet = useCallback(() => setSheetOpen(false), []);
  // The hide arrow is desktop only: the phone sheet has its own close.
  const isDesktop = useMediaQuery("(min-width: 900px)");

  const setOpen = useCallback((next: boolean) => {
    setOpenState(next);
    saveOpen(next);
  }, []);
  const hide = useCallback(() => setOpen(false), [setOpen]);

  const registry = useMemo<Registry>(
    () => ({
      set: setOverride,
      // Only the page that put the content there takes it away, so a page swap can't clear the
      // next page's content.
      clear: (owner) =>
        setOverride((now) => (now?.owner === owner ? null : now)),
    }),
    [],
  );

  const value = useMemo<SidePanel>(
    () =>
      override
        ? {
            open,
            setOpen,
            content: override.children,
            label: override.label,
            hideable: false,
            sheetOpen,
            setSheetOpen,
          }
        : {
            open,
            setOpen,
            content: (
              <AccountsPanel
                id="accounts-panel"
                onAddStart={closeSheet}
                onHide={isDesktop ? hide : undefined}
                hideControls={SIDE_PANEL_ID}
                collapsed={!open}
              />
            ),
            label: panelText.accounts,
            hideable: true,
            sheetOpen,
            setSheetOpen,
          },
    [open, setOpen, override, sheetOpen, closeSheet, isDesktop, hide],
  );

  return (
    <RegistryContext.Provider value={registry}>
      <SidePanelContext.Provider value={value}>
        {children}
      </SidePanelContext.Provider>
    </RegistryContext.Provider>
  );
}

/**
 * Put into the shell's side panel in place of the accounts panel while this is mounted (Settings
 * puts its section list here). Renders nothing where it sits. `label` names the panel's landmark
 * and the phone button that opens it.
 *
 * The component that renders this must not call `useSidePanel()` (or read SidePanelContext), nor
 * be re-rendered by something that does: the effect re-runs when `children` changes, so that loops
 * forever. Pass stable `children` (a module-level element), and remember they render in the
 * shell's tree, so they can read the router but not contexts the page provides.
 */
export function SidePanelContent({
  label,
  children,
}: {
  label: string;
  children: ReactNode;
}) {
  const registry = useContext(RegistryContext);
  if (!registry) throw new Error("SidePanelContent needs a SidePanelProvider");
  const owner = useId();

  // Before paint, so the accounts panel never flashes in first. The shell re-rendering doesn't
  // re-render the page that rendered this (its route element is unchanged), so this can't loop.
  useLayoutEffect(() => {
    registry.set({ owner, label, children });
  }, [registry, owner, label, children]);
  useLayoutEffect(() => () => registry.clear(owner), [registry, owner]);

  return null;
}
