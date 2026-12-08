import { NavLink } from "react-router";
import { navItems } from "@/app/shell/nav";
import { HealthLine } from "@/features/accounts/HealthLine";
import { ReviewCount } from "@/features/money/ReviewCount";

/**
 * Desktop navigation (≥900px), 220px wide. The column runs the full height of the page, so its
 * background and border never end partway down a long page; its contents stay pinned to the
 * window as the page scrolls.
 */
export function Sidebar() {
  return (
    <aside className="w-[220px] shrink-0 border-r border-line bg-card">
      <div className="sticky top-0 flex h-screen flex-col">
        <div className="px-7 pt-6 pb-5 text-[15px] font-semibold">
          Ranked Finance
        </div>
        <nav aria-label="Main" className="flex flex-col gap-1 px-4">
          {navItems.map(({ to, label, icon: Icon }) => (
            <NavLink
              key={to}
              to={to}
              end={to === "/"}
              className={({ isActive }) =>
                `flex h-11 items-center gap-3 rounded-[10px] px-3 text-[15px] ${
                  isActive
                    ? "bg-accent-tint font-semibold text-accent"
                    : "hover:bg-black/5"
                }`
              }
            >
              <Icon className="size-[18px]" aria-hidden />
              {label}
            </NavLink>
          ))}
        </nav>
        <div className="mt-auto flex flex-col gap-1 px-7 pb-6 text-xs text-ink/70">
          <HealthLine className="flex items-start gap-2" dotClassName="mt-1" />
          <ReviewCount className="ml-4 rounded font-medium text-accent underline hover:text-accent-dark focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent" />
        </div>
      </div>
    </aside>
  );
}
