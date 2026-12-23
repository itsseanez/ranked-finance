import { ChevronsLeft } from "lucide-react";
import { useState } from "react";
import { Outlet, ScrollRestoration } from "react-router";
import { AddAccountProvider } from "@/app/add-account/AddAccountProvider";
import { panelText } from "@/app/shell/nav";
import { PhoneBar } from "@/app/shell/PhoneBar";
import { SidePanelProvider } from "@/app/shell/SidePanel";
import { SIDE_PANEL_ID, useSidePanel } from "@/app/shell/side-panel-context";
import { Sidebar } from "@/app/shell/Sidebar";
import { TopBar } from "@/app/shell/TopBar";
import { HouseholdNotice } from "@/features/households/HouseholdNotice";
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

  return (
    <>
      <div
        className={`${isDesktop ? "flex min-h-screen" : "min-h-screen"} print:block print:min-h-0`}
      >
        {isDesktop ? (
          <>
            <div className="contents print:hidden">
              <Sidebar />
            </div>
            {/* The wrapper follows the column's width, so the edge tab (outside the column, so it is
                neither clipped nor inert) slides with it and ends up against the rail. */}
            <div className="sticky top-0 z-10 h-screen shrink-0 print:hidden">
              {/* Hidden, it slides to no width and nothing in it can take focus (inert); it stays
                  mounted so the width can animate. Settings' sections can't be hidden. The inner
                  column keeps its 300px so the content doesn't reflow while the width changes. */}
              <aside
                id={SIDE_PANEL_ID}
                aria-label={panel.label}
                inert={!shown}
                className={`h-full overflow-hidden transition-[width] duration-200 ease-out motion-reduce:transition-none ${
                  shown ? "w-[300px]" : "w-0"
                }`}
              >
                <div className="h-full w-[300px] overflow-y-auto overscroll-contain border-r border-line bg-card">
                  {panel.content}
                </div>
              </aside>
              {panel.hideable && (
                <PanelEdgeTab
                  open={panel.open}
                  onToggle={() => panel.setOpen(!panel.open)}
                />
              )}
            </div>
          </>
        ) : (
          <div className="print:hidden">
            <PhoneBar
              unreadCount={unreadCount}
              onAsk={() => setAskOpen(true)}
            />
          </div>
        )}
        <div className="flex min-w-0 flex-1 flex-col">
          {isDesktop && (
            <div className="print:hidden">
              <TopBar
                unreadCount={unreadCount}
                askOpen={askOpen}
                onAskToggle={() => setAskOpen((open) => !open)}
              />
            </div>
          )}
          {/* A container: page layouts split into columns by the width they actually get (the window
              minus the rail and the accounts panel), not by the window's width. */}
          <main
            className={`@container ${
              isDesktop
                ? "px-8 pb-8 print:p-0"
                : "py-4 pr-[max(1rem,env(safe-area-inset-right))] pl-[max(1rem,env(safe-area-inset-left))] print:p-0"
            }`}
          >
            <HouseholdNotice />
            <Outlet />
          </main>
        </div>
        {askOpen && (
          <aside
            id="ask-panel"
            aria-label="Ask"
            className="fixed inset-y-0 right-0 z-20 w-full max-w-[400px] border-l border-line bg-card p-6 shadow-xl print:hidden"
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
 * The one hide/show button: a drawer handle on the panel's right edge, level with its header. It
 * shares the panel's border and card color and has no border where it meets the panel (it covers
 * the panel's edge line by a pixel), so it reads as part of it. It sits in the page's 32px gutter,
 * clear of the page's own controls. Focus stays on it when it's pressed.
 */
function PanelEdgeTab({
  open,
  onToggle,
}: {
  open: boolean;
  onToggle: () => void;
}) {
  const label = open ? panelText.hide : panelText.show;
  return (
    <button
      type="button"
      aria-label={label}
      title={label}
      aria-expanded={open}
      aria-controls={SIDE_PANEL_ID}
      onClick={onToggle}
      className="absolute top-[18px] left-full -ml-px grid h-10 w-6 place-items-center rounded-r-lg border border-l-0 border-line bg-card text-ink/70 hover:text-ink focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
    >
      <ChevronsLeft
        aria-hidden
        className={`size-4 transition-transform duration-200 ease-out motion-reduce:transition-none ${
          open ? "" : "rotate-180"
        }`}
      />
    </button>
  );
}
