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
 * It is as tall as the window. On a short one the links scroll on their own between the wordmark
 * and switcher above and your profile button below, which always stay in reach.
 */
export function Sidebar({ unreadCount }: { unreadCount: number }) {
  return (
    // The z-index lifts the switcher's and the profile's menus above the side panel (z-10).
    <aside
      data-rail
      className="nav-surface relative z-20 flex h-full w-[72px] shrink-0 flex-col border-r border-line bg-card"
    >
      <div className={`${shellHeaderRow} justify-center`}>
        <Wordmark compact className="text-[24px] leading-none" />
      </div>
      <HouseholdSwitcher variant="rail" />
      {/* Only the links scroll: a scroller clips what opens past its edge, and the switcher's and
          the profile's menus open past the rail's. The 4px in and back out leaves room for the
          first and last links' focus rings. */}
      <div className="-my-1 flex min-h-0 flex-1 flex-col overflow-y-auto overscroll-contain py-1 [scrollbar-width:thin]">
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
      </div>
      <ProfileMenu />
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
 * Notifications and Settings: only an icon, a little larger than the pages' and centered under
 * them. The name is the tooltip and the accessible name.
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
        `grid size-11 shrink-0 place-items-center self-center rounded-[10px] hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${
          isActive ? "bg-accent-tint [&_svg]:text-accent-line" : ""
        }`
      }
    >
      <span className="relative">
        <Icon className="size-6" strokeWidth={1.75} aria-hidden />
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
