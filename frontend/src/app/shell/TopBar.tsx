import { CommandBar } from "@/app/command-bar/CommandBar";

/**
 * Desktop top bar: only the search and command bar, at the right. Notifications, Settings, and the
 * theme live in the profile menu at the foot of the rail.
 */
export function TopBar() {
  return (
    <header className="flex items-center gap-3 px-8 pt-[18px] pb-4">
      <div className="ml-auto flex min-w-0 flex-1 justify-end">
        <CommandBar variant="bar" />
      </div>
    </header>
  );
}
