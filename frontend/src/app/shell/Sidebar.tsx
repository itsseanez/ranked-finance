import { ChevronsLeft } from "lucide-react";
import { useState } from "react";
import { NavLink } from "react-router";
import { navItems, sidebarText } from "@/app/shell/nav";
import { ThemeToggle } from "@/components/ThemeToggle";
import { Wordmark } from "@/components/Wordmark";

/** Remembered per browser; a convenience, so a blocked or empty storage just means "expanded". */
const STORAGE_KEY = "sidebar-collapsed";

function readCollapsed(): boolean {
  try {
    return window.localStorage.getItem(STORAGE_KEY) === "true";
  } catch {
    return false;
  }
}

function saveCollapsed(value: boolean) {
  try {
    window.localStorage.setItem(STORAGE_KEY, String(value));
  } catch {
    // Storage can be blocked (private windows); the sidebar still works for this visit.
  }
}

/**
 * Desktop navigation (≥900px): 220px wide, or 72px when collapsed, where each page's icon sits
 * above its name in small text (like Sure's sidebar), so the pages stay readable. The column runs
 * the full height of the page, so its background and border never end partway down a long page;
 * its contents stay pinned to the window as the page scrolls.
 */
export function Sidebar() {
  const [collapsed, setCollapsed] = useState(readCollapsed);
  const toggle = () => {
    setCollapsed((was) => {
      saveCollapsed(!was);
      return !was;
    });
  };

  return (
    <aside
      className={`shrink-0 border-r border-line bg-card transition-[width] duration-200 ease-out motion-reduce:transition-none ${
        collapsed ? "w-[72px]" : "w-[220px]"
      }`}
    >
      {/* Clipping lives here, not on the aside: overflow on an ancestor would make that ancestor
          the scroll container and stop this column sticking to the window. */}
      <div className="sticky top-0 flex h-screen flex-col overflow-hidden">
        {/* The toggle sits top-left, lined up with the nav icons, so it stays put while the width
            animates; the name beside it fades out rather than leaving, so nothing below moves. */}
        {/* gap-px: the 40px button plus 1px puts the name at 57px, where the page names start
            (16px row padding + 11px link padding + 18px icon + 12px gap). */}
        <div className="flex items-center gap-px px-4 pt-4 pb-3">
          <button
            type="button"
            onClick={toggle}
            aria-label={collapsed ? sidebarText.expand : sidebarText.collapse}
            aria-expanded={!collapsed}
            title={collapsed ? sidebarText.expand : sidebarText.collapse}
            className="flex h-11 shrink-0 items-center rounded-[10px] px-[11px] text-ink/70 hover:bg-ink/5 hover:text-ink focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
          >
            <ChevronsLeft
              aria-hidden
              className={`size-[18px] transition-transform duration-200 motion-reduce:transition-none ${
                collapsed ? "rotate-180" : ""
              }`}
            />
          </button>
          <span
            aria-hidden={collapsed}
            className={`transition-opacity duration-200 motion-reduce:transition-none ${
              collapsed ? "opacity-0" : ""
            }`}
          >
            <Wordmark className="text-[17px]" />
          </span>
        </div>
        {/* Collapsed, each link is a 60px column (6px either side of 72px): the icon centered over
            its name, so the icons stay lined up with the toggle above (both centered at 36px). */}
        <nav
          aria-label="Main"
          className={`flex flex-col gap-1 ${collapsed ? "px-1.5" : "px-4"}`}
        >
          {navItems.map(({ to, label, icon: Icon }) => (
            <NavLink
              key={to}
              to={to}
              end={to === "/"}
              className={({ isActive }) =>
                `flex rounded-[10px] whitespace-nowrap focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${
                  collapsed
                    ? "h-14 flex-col items-center justify-center gap-1 text-[11px] leading-none"
                    : "h-11 items-center gap-3 px-[11px] text-[15px]"
                } ${
                  isActive
                    ? "bg-accent-tint font-semibold text-accent"
                    : "hover:bg-ink/5"
                }`
              }
            >
              <Icon className="size-[18px] shrink-0" aria-hidden />
              <span>{label}</span>
            </NavLink>
          ))}
        </nav>
        {/* Light / Dark / Match system at the foot; collapsed, one button lined up with the icons. */}
        <div className="mt-auto px-4 pb-6">
          <ThemeToggle compact={collapsed} />
        </div>
      </div>
    </aside>
  );
}
