import { useEffect, useRef, useState } from "react";
import { Outlet, ScrollRestoration } from "react-router";
import { AddAccountProvider } from "@/app/add-account/AddAccountProvider";
import { PhoneBar } from "@/app/shell/PhoneBar";
import { SidePanelProvider } from "@/app/shell/SidePanel";
import {
  SHOW_ACCOUNTS_ID,
  SIDE_PANEL_ID,
  useSidePanel,
} from "@/app/shell/side-panel-context";
import { Sidebar } from "@/app/shell/Sidebar";
import { TopBar } from "@/app/shell/TopBar";
import { useMediaQuery } from "@/lib/use-media-query";

/**
 * Layout around every signed-in page. Desktop: the 72px rail, the 300px side panel (the accounts
 * panel, or what a page put there), then the page under its top bar. Phones: a top bar with a
 * menu and a button that opens the side panel as a sheet.
 */
export function AppShell() {
  return (
    <AddAccountProvider>
      <SidePanelProvider>
        <ShellLayout />
      </SidePanelProvider>
    </AddAccountProvider>
  );
}

function ShellLayout() {
  const panel = useSidePanel();
  const isDesktop = useMediaQuery("(min-width: 900px)");
  const [askOpen, setAskOpen] = useState(false);
  const unreadCount = 0; // Notifications arrive in a later milestone.
  const shown = panel.open || !panel.hideable;
  usePanelFocus(shown, isDesktop);

  return (
    <>
      <div className={isDesktop ? "flex min-h-screen" : "min-h-screen"}>
        {isDesktop ? (
          <>
            <Sidebar />
            {/* Hidden, it slides to no width and nothing in it can take focus (inert); it stays
                mounted so the width can animate. Settings' sections can't be hidden. The inner
                column keeps its 300px so the content doesn't reflow while the width changes. */}
            <aside
              id={SIDE_PANEL_ID}
              aria-label={panel.label}
              inert={!shown}
              className={`sticky top-0 h-screen shrink-0 overflow-hidden transition-[width] duration-200 ease-out motion-reduce:transition-none ${
                shown ? "w-[300px]" : "w-0"
              }`}
            >
              <div className="h-full w-[300px] overflow-y-auto overscroll-contain border-r border-line bg-card">
                {panel.content}
              </div>
            </aside>
          </>
        ) : (
          <PhoneBar unreadCount={unreadCount} onAsk={() => setAskOpen(true)} />
        )}
        <div className="flex min-w-0 flex-1 flex-col">
          {isDesktop && (
            <TopBar
              unreadCount={unreadCount}
              askOpen={askOpen}
              onAskToggle={() => setAskOpen((open) => !open)}
            />
          )}
          <main
            className={
              isDesktop
                ? "px-8 pb-8"
                : "py-4 pr-[max(1rem,env(safe-area-inset-right))] pl-[max(1rem,env(safe-area-inset-left))]"
            }
          >
            <Outlet />
          </main>
        </div>
        {askOpen && (
          <aside
            id="ask-panel"
            aria-label="Ask"
            className="fixed inset-y-0 right-0 z-20 w-full max-w-[400px] border-l border-line bg-card p-6 shadow-xl"
          >
            <div className="flex items-center justify-between">
              <h2 className="text-lg font-semibold">Ask</h2>
              <button
                type="button"
                onClick={() => setAskOpen(false)}
                className="text-sm text-accent"
              >
                Close
              </button>
            </div>
          </aside>
        )}
      </div>
      {/* Back (the browser's or Account detail's) returns to where you were on the page; a new page
          starts at the top. */}
      <ScrollRestoration />
    </>
  );
}

/**
 * When the accounts panel hides or shows, the button that was pressed goes away (into the inert
 * column, or out of the top bar), so focus moves to the one that replaced it instead of falling to
 * the page. Focus that's already somewhere else is left alone.
 */
function usePanelFocus(shown: boolean, isDesktop: boolean) {
  const was = useRef(shown);
  useEffect(() => {
    if (was.current === shown) return;
    was.current = shown;
    if (!isDesktop) return;
    const column = document.getElementById(SIDE_PANEL_ID);
    const active = document.activeElement;
    const lost =
      !active || active === document.body || column?.contains(active);
    if (!lost) return;
    const target = shown
      ? column?.querySelector<HTMLElement>(`[aria-controls="${SIDE_PANEL_ID}"]`)
      : document.getElementById(SHOW_ACCOUNTS_ID);
    target?.focus();
  }, [shown, isDesktop]);
}
