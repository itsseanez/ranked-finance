import { NavLink } from "react-router";
import {
  footItems,
  navItems,
  NOTIFICATIONS_PATH,
  type NavItem,
} from "@/app/shell/nav";
import { shellText as t } from "@/app/shell/text";
import { ProfileMenu } from "@/app/shell/ProfileMenu";
import { HouseholdSwitcher } from "@/features/households/HouseholdSwitcher";
import { Wordmark } from "@/components/Wordmark";
import { shellHeaderRow } from "@/lib/shell-layout";

/**
 * Desktop navigation (≥900px): a fixed 72px rail where each page's icon sits above its name in
 * small text, the compact wordmark at the top with the household switcher under it, and at the
 * foot Notifications and Settings, then your profile button (its menu holds the theme, color, and Sign out).
 * The column runs the full height of the page, so its background and border never end partway
 * down a long page; its contents stay pinned to the window as the page scrolls.
 */
export function Sidebar({ unreadCount }: { unreadCount: number }) {
  return (
    <aside className="nav-surface w-[72px] shrink-0 border-r border-line bg-card">
      {/* Sticky lives here, not on the aside: overflow on an ancestor would make that ancestor
          the scroll container and stop this column sticking to the window. */}
      {/* No overflow clipping: the household switcher's menu opens past the rail's edge. Sticky
          makes this column its own stacking context, so the z-index that lifts the menu above the
          side panel (sticky, z-10) goes here (the profile menu relies on it too). */}
      <div className="sticky top-0 z-20 flex h-screen flex-col">
        <div className={`${shellHeaderRow} justify-center`}>
          <Wordmark compact className="text-[24px] leading-none" />
        </div>
        <HouseholdSwitcher variant="rail" />
        {/* Each link is a 60px column (6px either side of 72px): the icon centered over its name. */}
        <nav aria-label="Main" className="flex flex-col gap-1 px-1.5">
          {navItems.map((item) => (
            <RailLink key={item.to} {...item} />
          ))}
        </nav>
        {/* Pinned to the foot; its menu opens to the right of the rail, above the side panel. */}
        <nav
          aria-label={t.footNav}
          className="mt-auto flex flex-col gap-1 px-1.5"
        >
          {footItems.map((item) => (
            <FootLink
              key={item.to}
              {...item}
              unread={item.to === NOTIFICATIONS_PATH ? unreadCount : 0}
            />
          ))}
        </nav>
        <ProfileMenu />
      </div>
    </aside>
  );
}

/** Shorter on a short window, so the profile button at the foot always stays in reach. */
function RailLink({ to, label, icon: Icon }: NavItem) {
  return (
    <NavLink
      to={to}
      end={to === "/"}
      className={({ isActive }) =>
        `flex h-14 shrink-0 flex-col items-center justify-center gap-1 rounded-[10px] text-[11px] leading-none whitespace-nowrap focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent [@media(max-height:700px)]:h-11 ${
          isActive
            ? "bg-accent-tint font-semibold text-accent [&>svg]:text-accent-line"
            : "hover:bg-ink/5"
        }`
      }
    >
      <Icon className="size-[18px] shrink-0" aria-hidden />
      <span>{label}</span>
    </NavLink>
  );
}

/**
 * Notifications and Settings: a circle the size of the profile picture under them, with no written
 * name (it's the tooltip and the accessible name). The empty space beside it is as wide as the
 * profile button's chevron, so all three circles line up.
 */
function FootLink({
  to,
  label,
  icon: Icon,
  unread = 0,
}: NavItem & { unread?: number }) {
  const name = unread > 0 ? label + t.notificationsUnread(unread) : label;
  return (
    <NavLink
      to={to}
      aria-label={name}
      title={name}
      className={({ isActive }) =>
        `flex h-11 shrink-0 items-center justify-center rounded-[10px] hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${
          isActive
            ? "[&>span]:border-accent-line [&>span]:bg-accent-tint [&_svg]:text-accent-line"
            : ""
        }`
      }
    >
      <span className="relative mr-3.5 grid size-9 place-items-center rounded-full border-2 border-line">
        <Icon className="size-[18px]" aria-hidden />
        {unread > 0 && (
          <span
            aria-hidden
            className="absolute -top-1.5 -right-2 grid h-4 min-w-4 place-items-center rounded-full bg-debt-fill px-1 text-[10px] leading-none font-semibold text-white"
          >
            {unread}
          </span>
        )}
      </span>
    </NavLink>
  );
}
