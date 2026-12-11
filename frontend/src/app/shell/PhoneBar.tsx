import { Menu, MessageCircle, X } from "lucide-react";
import { useEffect, useState } from "react";
import { NavLink } from "react-router";
import { HeaderIcons } from "@/app/shell/HeaderIcons";
import { navItems } from "@/app/shell/nav";
import { ThemeToggle } from "@/components/ThemeToggle";
import { Wordmark } from "@/components/Wordmark";
import { useScrollLock } from "@/lib/use-scroll-lock";

type PhoneBarProps = { unreadCount: number; onAsk: () => void };

/** Phone navigation (<900px): a top bar whose Menu button opens the nav list. Never bottom tabs. */
export function PhoneBar({ unreadCount, onAsk }: PhoneBarProps) {
  const [menuOpen, setMenuOpen] = useState(false);
  const close = () => setMenuOpen(false);
  useScrollLock(menuOpen);

  // Escape closes the menu, as it does for any menu or dialog.
  useEffect(() => {
    if (!menuOpen) return;
    const onKey = (event: KeyboardEvent) =>
      event.key === "Escape" && setMenuOpen(false);
    window.addEventListener("keydown", onKey);
    return () => window.removeEventListener("keydown", onKey);
  }, [menuOpen]);
  const itemClass = "flex h-[52px] items-center gap-4 rounded-2xl px-4 text-lg";

  return (
    <div className="sticky top-0 z-10 bg-card">
      <header className="grid h-14 grid-cols-[auto_1fr_auto] items-center border-b border-line pr-[max(0.5rem,env(safe-area-inset-right))] pl-[max(0.5rem,env(safe-area-inset-left))]">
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
        <Wordmark className="text-center text-[17px]" />
        <div className="flex items-center">
          <HeaderIcons unreadCount={unreadCount} />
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
            {navItems.map(({ to, label, icon: Icon }) => (
              <NavLink
                key={to}
                to={to}
                end={to === "/"}
                onClick={close}
                className={({ isActive }) =>
                  `${itemClass} ${isActive ? "bg-accent-tint font-semibold text-accent" : ""}`
                }
              >
                <Icon className="size-5" aria-hidden />
                {label}
              </NavLink>
            ))}
            <button
              type="button"
              onClick={() => {
                close();
                onAsk();
              }}
              className={`${itemClass} w-full`}
            >
              <MessageCircle className="size-5" aria-hidden />
              Ask
            </button>
            <div className="mt-3 border-t border-line px-4 pt-4 pb-6">
              <ThemeToggle />
            </div>
          </nav>
        </div>
      )}
    </div>
  );
}
