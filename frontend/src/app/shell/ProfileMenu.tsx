import { Bell, ChevronDown, LogOut, Settings } from "lucide-react";
import { useEffect, useId, useRef, useState } from "react";
import { Link } from "react-router";
import { shellText as t } from "@/app/shell/text";
import { Avatar } from "@/components/Avatar";
import { FormError } from "@/components/Field";
import { AccentPicker } from "@/components/AccentPicker";
import { ThemeToggle } from "@/components/ThemeToggle";
import { messageFor } from "@/lib/errors";
import { useMe } from "@/lib/me";
import { personPhotoUrl } from "@/lib/person-photo";
import { rankAccent, useRanks } from "@/lib/ranks";
import { useSignOut } from "@/lib/sign-out";

const focusRing =
  "focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-accent";

/**
 * The rail's foot (desktop): your avatar, with a count badge when there are unread notifications.
 * It opens a small menu to the right of the rail, lined up with its bottom: who you are, then
 * Notifications, Settings, the theme, and Sign out. Focus moves in on open; Escape closes it and
 * returns focus to the button; a click outside, or tabbing out, closes it.
 */
/** The household's rank color for the avatar's ring, the same as the household badge's. */
function useRankRing(): string {
  return rankAccent(useRanks().data?.rank);
}

export function ProfileMenu({ unreadCount }: { unreadCount: number }) {
  const me = useMe().data;
  const rankRing = useRankRing();
  const [open, setOpen] = useState(false);
  const popoverId = useId();
  const button = useRef<HTMLButtonElement>(null);
  const popover = useRef<HTMLDialogElement>(null);
  const wrapper = useRef<HTMLDivElement>(null);

  useEffect(() => {
    if (!open) return;
    popover.current?.querySelector<HTMLElement>("a[href], button")?.focus();
    const onPointerDown = (event: PointerEvent) => {
      if (!wrapper.current?.contains(event.target as Node)) setOpen(false);
    };
    const onKeyDown = (event: KeyboardEvent) => {
      if (event.key !== "Escape") return;
      setOpen(false);
      button.current?.focus();
    };
    document.addEventListener("pointerdown", onPointerDown);
    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.removeEventListener("pointerdown", onPointerDown);
      document.removeEventListener("keydown", onKeyDown);
    };
  }, [open]);

  return (
    <div
      ref={wrapper}
      className="relative mt-auto flex justify-center px-1.5 pb-6"
      onBlur={(event) => {
        // Tabbing past the last item (or back before the button) closes the menu. Only when focus
        // lands somewhere else: Safari and Firefox on macOS don't focus what's clicked, so a click
        // inside the menu blurs with no new target (clicks outside close it via pointerdown).
        const next = event.relatedTarget as Node | null;
        if (open && next && !wrapper.current?.contains(next)) setOpen(false);
      }}
    >
      <button
        ref={button}
        type="button"
        aria-label={t.openAccountMenu(unreadCount)}
        title={t.openAccountMenu(unreadCount)}
        aria-haspopup="dialog"
        aria-expanded={open}
        aria-controls={open ? popoverId : undefined}
        onClick={() => setOpen((o) => !o)}
        className="relative flex h-14 w-full items-center justify-center rounded-[10px] hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
      >
        <span className="relative">
          <Avatar
            name={me?.displayName ?? ""}
            photoUrl={me ? personPhotoUrl(me) : null}
            ringColor={rankRing}
          />
          {unreadCount > 0 && (
            <span
              aria-hidden
              className="absolute -top-1 -right-1.5 grid h-4 min-w-4 place-items-center rounded-full border-2 border-card bg-debt-fill px-1 text-[10px] leading-none font-semibold text-white"
            >
              {unreadCount}
            </span>
          )}
        </span>
        {/* Like the household badge's chevron: says the avatar opens a menu. */}
        <ChevronDown
          className={`ml-0.5 size-3 shrink-0 transition-transform motion-reduce:transition-none ${open ? "rotate-180" : ""}`}
          aria-hidden
        />
      </button>
      {open && (
        // A non-modal <dialog open>: no backdrop and the page stays usable. The UA's centering
        // (margin auto, insets 0) is undone so it sits beside the rail, bottom-aligned with the button.
        <dialog
          ref={popover}
          open
          id={popoverId}
          aria-label={t.accountMenu}
          className="absolute top-auto right-auto bottom-6 left-full z-30 m-0 ml-2 max-h-[calc(100dvh-3rem)] w-72 overflow-y-auto origin-bottom-left animate-menu-up rounded-xl border border-line bg-card p-0 py-1 text-ink shadow-lg motion-reduce:animate-none"
        >
          <ProfileItems
            unreadCount={unreadCount}
            onNavigate={() => setOpen(false)}
            itemClass={`flex w-full items-center gap-3 px-4 py-2.5 text-[15px] hover:bg-ink/5 ${focusRing}`}
            padding="px-4"
          />
        </dialog>
      )}
    </div>
  );
}

/** The phone menu's profile block: the same items as the rail's menu, laid out for touch. */
export function ProfileBlock({
  unreadCount,
  onNavigate,
  itemClass,
}: {
  unreadCount: number;
  onNavigate: () => void;
  itemClass: string;
}) {
  return (
    <div className="mt-3 border-t border-line pb-6">
      <ProfileItems
        unreadCount={unreadCount}
        onNavigate={onNavigate}
        itemClass={`${itemClass} w-full`}
        padding="px-4"
      />
    </div>
  );
}

function ProfileItems({
  unreadCount,
  onNavigate,
  itemClass,
  padding,
}: {
  unreadCount: number;
  onNavigate: () => void;
  itemClass: string;
  padding: string;
}) {
  const me = useMe().data;
  const rankRing = useRankRing();
  const signOut = useSignOut();
  const name = me?.displayName ?? "";
  const email = me?.email ?? "";

  return (
    <>
      <div className={`flex items-center gap-3 ${padding} py-3`}>
        <Avatar
          name={name}
          photoUrl={me ? personPhotoUrl(me) : null}
          ringColor={rankRing}
        />
        <div className="min-w-0">
          <p className="truncate text-[15px] font-semibold">{name}</p>
          {email && email !== name && (
            <p className="truncate text-sm text-ink/70">{email}</p>
          )}
        </div>
      </div>
      <div className="border-t border-line pt-1">
        <Link to="/notifications" onClick={onNavigate} className={itemClass}>
          <Bell className="size-[18px] shrink-0" aria-hidden />
          <span className="flex-1">
            {t.notifications}
            {unreadCount > 0 && (
              <span className="sr-only">
                {t.notificationsUnread(unreadCount)}
              </span>
            )}
          </span>
          {unreadCount > 0 && (
            <span
              aria-hidden
              className="grid h-5 min-w-5 place-items-center rounded-full bg-debt-fill px-1.5 text-xs font-semibold text-white"
            >
              {unreadCount}
            </span>
          )}
        </Link>
        <Link to="/settings" onClick={onNavigate} className={itemClass}>
          <Settings className="size-[18px] shrink-0" aria-hidden />
          {t.settings}
        </Link>
        <div className={`${padding} py-2`}>
          <p aria-hidden className="mb-1.5 text-sm text-ink/70">
            {t.theme}
          </p>
          <ThemeToggle />
          <div className="mt-3">
            <AccentPicker />
          </div>
        </div>
      </div>
      <div className="mt-1 border-t border-line pt-1">
        <button
          type="button"
          disabled={signOut.isPending}
          onClick={() => signOut.mutate()}
          className={itemClass}
        >
          <LogOut className="size-[18px] shrink-0" aria-hidden />
          {signOut.isPending ? t.signingOut : t.signOut}
        </button>
        {signOut.isError && (
          <div className={`${padding} pb-2`}>
            <FormError message={messageFor(signOut.error)} />
          </div>
        )}
      </div>
    </>
  );
}
