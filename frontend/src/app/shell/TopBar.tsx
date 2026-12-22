import { ChevronsRight, MessageCircle } from "lucide-react";
import { HeaderIcons } from "@/app/shell/HeaderIcons";
import { panelText } from "@/app/shell/nav";
import {
  SHOW_ACCOUNTS_ID,
  SIDE_PANEL_ID,
  useSidePanel,
} from "@/app/shell/side-panel-context";

type TopBarProps = {
  unreadCount: number;
  askOpen: boolean;
  onAskToggle: () => void;
};

/**
 * Desktop top bar: "Show accounts" at the left while the accounts panel is hidden (the panel's own
 * arrow hides it); Ask, bell, gear at the right.
 */
export function TopBar({ unreadCount, askOpen, onAskToggle }: TopBarProps) {
  const { open, setOpen, hideable } = useSidePanel();

  return (
    <header className="flex items-center gap-3 px-8 pt-[18px] pb-4">
      {/* Only while the accounts panel is hidden; Settings' list can't be hidden. */}
      {hideable && !open && (
        <button
          type="button"
          id={SHOW_ACCOUNTS_ID}
          aria-label={panelText.show}
          title={panelText.show}
          aria-expanded={false}
          aria-controls={SIDE_PANEL_ID}
          onClick={() => setOpen(true)}
          className="-ml-3 grid size-10 place-items-center rounded-full text-ink/70 hover:bg-ink/5 hover:text-ink focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
        >
          <ChevronsRight className="size-5" aria-hidden />
        </button>
      )}
      <div className="ml-auto flex items-center gap-3">
        <button
          type="button"
          aria-expanded={askOpen}
          aria-controls="ask-panel"
          onClick={onAskToggle}
          className="flex h-10 items-center gap-2 rounded-full border border-accent px-4 text-sm font-medium text-accent hover:bg-accent-tint"
        >
          <MessageCircle className="size-4" aria-hidden />
          Ask
        </button>
        <HeaderIcons unreadCount={unreadCount} />
      </div>
    </header>
  );
}
