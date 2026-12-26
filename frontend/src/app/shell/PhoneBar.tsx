import { Menu, PanelLeftOpen, Search, X } from "lucide-react";
import { useCallback, useEffect, useState } from "react";
import { NavLink, useLocation } from "react-router";
import { CommandBar } from "@/app/command-bar/CommandBar";
import { useBarShortcut } from "@/app/command-bar/shortcut";
import { barText } from "@/app/command-bar/text";
import {
  footItems,
  navItems,
  NOTIFICATIONS_PATH,
  type NavItem,
} from "@/app/shell/nav";
import { shellText as t } from "@/app/shell/text";
import { ProfileBlock } from "@/app/shell/ProfileMenu";
import { SIDE_PANEL_ID, useSidePanel } from "@/app/shell/side-panel-context";
import { Modal } from "@/components/Modal";
import { Wordmark } from "@/components/Wordmark";
import { HouseholdSwitcher } from "@/features/households/HouseholdSwitcher";
import { useScrollLock } from "@/lib/use-scroll-lock";

type PhoneBarProps = { unreadCount: number };

/**
 * Phone navigation (<900px): a top bar whose Menu button opens the nav list, and a button that
 * opens the side panel's content (the accounts panel, or Settings' sections) as a sheet, and a
 * search button alone at the right that opens the search and command bar full width (so do `/`
 * and ⌘K). Under the pages the menu has Notifications and Settings, then your
 * profile block (the theme, color, Sign out).
 * Never bottom tabs.
 */
export function PhoneBar({ unreadCount }: PhoneBarProps) {
  const [menuOpen, setMenuOpen] = useState(false);
  const [searchOpen, setSearchOpen] = useState(false);
  useBarShortcut(
    useCallback(() => {
      setMenuOpen(false);
      setSearchOpen(true);
    }, []),
  );
  const panel = useSidePanel();
  const { sheetOpen, setSheetOpen } = panel;
  const close = () => setMenuOpen(false);
  useScrollLock(menuOpen);
  // Switching households goes Home from inside the menu: any page change closes it.
  const { pathname } = useLocation();
  const [menuPath, setMenuPath] = useState(pathname);
  if (menuPath !== pathname) {
    setMenuPath(pathname);
    setMenuOpen(false);
  }

  // Escape closes the menu, as it does for any menu or dialog.
  useEffect(() => {
    if (!menuOpen) return;
    const onKey = (event: KeyboardEvent) =>
      event.key === "Escape" && setMenuOpen(false);
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [menuOpen]);
  const itemClass = "flex h-[52px] items-center gap-4 rounded-2xl px-4 text-lg";

  const menuLink = ({ to, label, icon: Icon }: NavItem) => {
    const unread = to === NOTIFICATIONS_PATH ? unreadCount : 0;
    return (
      <NavLink
        key={to}
        to={to}
        end={to === "/"}
        onClick={close}
        className={({ isActive }) =>
          `${itemClass} ${isActive ? "bg-accent-tint font-semibold text-accent [&>svg]:text-accent-line" : ""}`
        }
      >
        <Icon className="size-5" aria-hidden />
        <span className="flex-1">
          {label}
          {unread > 0 && (
            <span className="sr-only">{t.notificationsUnread(unread)}</span>
          )}
        </span>
        {unread > 0 && (
          <span
            aria-hidden
            className="grid h-5 min-w-5 place-items-center rounded-full bg-debt-fill px-1.5 text-xs font-semibold text-white"
          >
            {unread}
          </span>
        )}
      </NavLink>
    );
  };

  return (
    <>
      <div className="nav-surface sticky top-0 z-20 bg-card">
        <header className="grid h-14 grid-cols-[auto_1fr_auto] items-center border-b border-line pr-[max(0.5rem,env(safe-area-inset-right))] pl-[max(0.5rem,env(safe-area-inset-left))]">
          <div className="flex items-center">
            <button
              type="button"
              aria-label={menuOpen ? "Close menu" : "Menu"}
              aria-expanded={menuOpen}
              aria-controls="phone-menu"
              onClick={() => setMenuOpen((open) => !open)}
              className="grid size-10 place-items-center rounded-full hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
            >
              {/* Both icons stay in place, stacked, and cross-fade with a quarter turn. */}
              <span className="grid size-5 [&>*]:col-start-1 [&>*]:row-start-1">
                <Menu
                  aria-hidden
                  className={`size-5 transition-[opacity,transform] duration-200 motion-reduce:transition-none ${
                    menuOpen ? "rotate-90 opacity-0" : ""
                  }`}
                />
                <X
                  aria-hidden
                  className={`size-5 transition-[opacity,transform] duration-200 motion-reduce:transition-none ${
                    menuOpen ? "" : "-rotate-90 opacity-0"
                  }`}
                />
              </span>
            </button>
            <button
              type="button"
              aria-label={panel.label}
              aria-expanded={sheetOpen}
              aria-controls={SIDE_PANEL_ID}
              onClick={() => {
                close();
                setSheetOpen(true);
              }}
              className="grid size-10 place-items-center rounded-full hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
            >
              <PanelLeftOpen className="size-5" aria-hidden />
            </button>
          </div>
          <Wordmark className="text-center text-[19px]" />
          <div className="flex items-center justify-end">
            <button
              type="button"
              aria-label={barText.open}
              aria-haspopup="dialog"
              aria-expanded={searchOpen}
              onClick={() => {
                close();
                setSearchOpen(true);
              }}
              className="grid size-10 place-items-center rounded-full hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
            >
              <Search className="size-5" aria-hidden />
            </button>
          </div>
        </header>

        {menuOpen && (
          // Phones: the menu covers the page. Tablets (≥640px): a 320px drawer over a dimmed page; tap outside to close.
          <div className="fixed inset-x-0 top-14 bottom-0">
            <button
              type="button"
              aria-label="Close menu"
              tabIndex={-1}
              onClick={close}
              className="absolute inset-0 hidden animate-fade-in bg-black/30 motion-reduce:animate-none sm:block"
            />
            <nav
              id="phone-menu"
              aria-label="Main"
              className="relative h-full overflow-y-auto overscroll-contain bg-card pt-4 pr-4 pl-[max(1rem,env(safe-area-inset-left))] motion-safe:animate-menu-down sm:w-80 sm:motion-safe:animate-drawer-in sm:border-r sm:border-line sm:shadow-xl"
            >
              <HouseholdSwitcher variant="menu" />
              {navItems.map(menuLink)}
              <div className="mt-3 border-t border-line pt-3">
                {footItems.map(menuLink)}
              </div>
              <ProfileBlock
                itemClass={`${itemClass} focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-accent`}
              />
            </nav>
          </div>
        )}
      </div>
      {/* Outside the sticky bar, so the bar's stacking context doesn't cap these sheets' z-index. */}
      {searchOpen && (
        <CommandBar variant="sheet" onClose={() => setSearchOpen(false)} />
      )}
      {sheetOpen && (
        // The same bottom sheet as other phone dialogs: focus moves in, Escape or the backdrop
        // closes it, and focus returns to the button. Following any link in it closes it too, even
        // one to the page you're on (the provider closes it on a page change).
        <Modal title={panel.label} onClose={() => setSheetOpen(false)}>
          {/* oxlint-disable-next-line jsx-a11y/click-events-have-key-events, jsx-a11y/no-static-element-interactions -- only catches clicks on the links inside, which are keyboard-usable */}
          <div
            id={SIDE_PANEL_ID}
            className="-mx-4 -my-4"
            onClick={(event) => {
              if ((event.target as Element).closest("a[href]"))
                setSheetOpen(false);
            }}
          >
            {panel.content}
          </div>
        </Modal>
      )}
    </>
  );
}
