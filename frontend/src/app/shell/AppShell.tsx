import { ChevronLeft } from "lucide-react";
import { useEffect, useState } from "react";
import { Outlet, ScrollRestoration } from "react-router";
import { AddAccountProvider } from "@/app/add-account/AddAccountProvider";
import { panelText } from "@/app/shell/nav";
import { PhoneBar } from "@/app/shell/PhoneBar";
import { SidePanelProvider } from "@/app/shell/SidePanel";
import { SIDE_PANEL_ID, useSidePanel } from "@/app/shell/side-panel-context";
import { Sidebar } from "@/app/shell/Sidebar";
import { TopBar } from "@/app/shell/TopBar";
import {
  useColumnScrollKeys,
  useColumnScrollRestoration,
} from "@/app/shell/use-column-scroll";
import { HouseholdNotice } from "@/features/households/HouseholdNotice";
import { PageScrollContext } from "@/lib/page-scroll";
import { unlockedRanks, useRanks } from "@/lib/ranks";
import { DESKTOP_MEDIA_QUERY } from "@/lib/shell-layout";
import { followRank } from "@/lib/theme";
import { useMediaQuery } from "@/lib/use-media-query";

/**
 * Layout around every signed-in page. Desktop: the 72px rail, the 300px side panel (the accounts
 * panel, or what a page put there), then the page under its top bar. The rail stays fixed without
 * scrolling, while the side panel and the page each scroll on their own in a shell exactly as tall
 * as the window. Phones: a top bar with a menu and a button that opens the
 * side panel as a sheet, and the window scrolls the page.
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
  const ranks = useRanks().data;
  // The "Your rank" color theme follows the rank, on every page.
  useEffect(() => {
    if (ranks) followRank(ranks.rank ?? null, unlockedRanks(ranks));
  }, [ranks]);
  const isDesktop = useMediaQuery(DESKTOP_MEDIA_QUERY);
  const unreadCount = 0; // Notifications arrive in a later milestone.
  const shown = panel.open || !panel.hideable;
  // State, not a ref: the page's lists need to render again once their scroller exists.
  const [column, setColumn] = useState<HTMLElement | null>(null);
  useColumnScrollRestoration(column);
  useColumnScrollKeys(column);

  return (
    <PageScrollContext value={column}>
      <div
        // theme.css stops the document from scrolling, or bouncing, while this is on the page.
        data-shell-columns={isDesktop || undefined}
        className={`${isDesktop ? "flex h-dvh" : "min-h-screen"} print:block print:h-auto print:min-h-0`}
      >
        {isDesktop ? (
          <>
            <div className="contents print:hidden">
              <Sidebar unreadCount={unreadCount} />
            </div>
            {/* The wrapper follows the column's width, so the edge tab (outside the column, so it is
                neither clipped nor inert) slides with it and ends up against the rail. */}
            <div className="relative z-10 h-full shrink-0 print:hidden">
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
                {/* Focusable by a click, so the scroll keys then move the panel, not the page. */}
                <div
                  tabIndex={-1}
                  className="h-full w-[300px] overflow-y-auto overscroll-contain border-r border-line bg-card outline-none"
                >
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
            <PhoneBar unreadCount={unreadCount} />
          </div>
        )}
        {/* `relative` contains absolutely positioned descendants (`sr-only`, chart SVGs) so they
            can't stretch the document past the viewport and let `scrollIntoView` shift the shell.
            No z-index: dialogs opened by a page sit in this column and must cover the rail. */}
        <div
          ref={isDesktop ? setColumn : undefined}
          className={`min-w-0 flex-1 ${
            isDesktop
              ? "relative overflow-y-auto overscroll-contain [scrollbar-gutter:stable] in-data-scroll-lock:overflow-hidden print:overflow-visible print:[scrollbar-gutter:auto]"
              : "flex flex-col"
          }`}
        >
          {isDesktop && (
            <div className="print:hidden">
              <TopBar />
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
      </div>
      {/* Back (the browser's or Account detail's) returns to where you were on the page; a new page
          starts at the top. This one handles the window (phones) and links to an #id;
          useColumnScrollRestoration does the rest for the desktop column. */}
      <ScrollRestoration />
    </PageScrollContext>
  );
}

/**
 * The one hide/show button: a slim half-pill drawer handle on the panel's right edge, vertically
 * centered with the header controls (the rail's logo, the panel's tabs, and the command bar). It
 * shares the panel's border and card color and has no border where it meets the panel (covering the
 * panel's edge line by a pixel), so it reads as part of it. It sits inside the page's 32px gutter,
 * clear of the page's own controls, with a slightly wider invisible hit area so it stays easy to
 * click. Focus stays on it when it's pressed.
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
      className="group absolute top-[22px] left-full -ml-px grid h-8 w-[22px] place-items-center rounded-r-full border border-l-0 border-line bg-card pr-0.5 text-ink/70 after:absolute after:-inset-y-1.5 after:-right-1.5 after:left-0 hover:border-ink/25 hover:bg-accent-tint hover:text-ink focus-visible:bg-accent-tint focus-visible:text-ink focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
    >
      <ChevronLeft
        aria-hidden
        className={`size-4 transition-transform duration-200 ease-out motion-reduce:transition-none ${
          open
            ? "group-hover:-translate-x-px motion-reduce:group-hover:translate-x-0"
            : "rotate-180 group-hover:translate-x-px motion-reduce:group-hover:translate-x-0"
        }`}
      />
    </button>
  );
}
