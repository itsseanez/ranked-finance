import { NavLink } from "react-router";
import { navItems } from "@/app/shell/nav";
import { ProfileMenu } from "@/app/shell/ProfileMenu";
import { HouseholdSwitcher } from "@/features/households/HouseholdSwitcher";
import { Wordmark } from "@/components/Wordmark";
import { shellHeaderRow } from "@/lib/shell-layout";

/**
 * Desktop navigation (≥900px): a fixed 72px rail where each page's icon sits above its name in
 * small text, the compact wordmark at the top with the household switcher under it, and your
 * profile button at the foot (its menu holds Notifications, Settings, the theme, and Sign out).
 * The column runs the full height of the page, so its background and border never end partway
 * down a long page; its contents stay pinned to the window as the page scrolls.
 */
export function Sidebar({ unreadCount }: { unreadCount: number }) {
  return (
    <aside className="w-[72px] shrink-0 border-r border-line bg-card">
      {/* Sticky lives here, not on the aside: overflow on an ancestor would make that ancestor
          the scroll container and stop this column sticking to the window. */}
      {/* No overflow clipping: the household switcher's menu opens past the rail's edge. Sticky
          makes this column its own stacking context, so the z-index that lifts the menu above the
          side panel (sticky, z-10) goes here (the profile menu relies on it too); the Ask drawer (fixed, z-20, later) still covers it. */}
      <div className="sticky top-0 z-20 flex h-screen flex-col">
        <div className={`${shellHeaderRow} justify-center`}>
          <Wordmark compact className="text-[24px] leading-none" />
        </div>
        <HouseholdSwitcher variant="rail" />
        {/* Each link is a 60px column (6px either side of 72px): the icon centered over its name. */}
        <nav aria-label="Main" className="flex flex-col gap-1 px-1.5">
          {navItems.map(({ to, label, icon: Icon }) => (
            <NavLink
              key={to}
              to={to}
              end={to === "/"}
              className={({ isActive }) =>
                `flex h-14 flex-col items-center justify-center gap-1 rounded-[10px] text-[11px] leading-none whitespace-nowrap focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${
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
        {/* Pinned to the foot; its menu opens to the right of the rail, above the side panel. */}
        <ProfileMenu unreadCount={unreadCount} />
      </div>
    </aside>
  );
}
