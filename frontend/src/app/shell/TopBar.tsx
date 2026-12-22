import { MessageCircle, PanelLeftClose, PanelLeftOpen } from "lucide-react";
import { HeaderIcons } from "@/app/shell/HeaderIcons";
import { panelText } from "@/app/shell/nav";
import { SIDE_PANEL_ID, useSidePanel } from "@/app/shell/side-panel-context";

type TopBarProps = {
  unreadCount: number;
  askOpen: boolean;
  onAskToggle: () => void;
};

/** Desktop top bar: the accounts panel's hide/show button at the left; Ask, bell, gear at the right. */
export function TopBar({ unreadCount, askOpen, onAskToggle }: TopBarProps) {
  const { open, setOpen, hideable } = useSidePanel();
  const label = open ? panelText.hide : panelText.show;
  const Icon = open ? PanelLeftClose : PanelLeftOpen;

  return (
    <header className="flex items-center gap-3 px-8 pt-[18px] pb-4">
      {/* Shown only while the slot holds the accounts panel; Settings' list can't be hidden. */}
      {hideable && (
        <button
          type="button"
          aria-label={label}
          title={label}
          aria-expanded={open}
          aria-controls={SIDE_PANEL_ID}
          onClick={() => setOpen(!open)}
          className="-ml-3 grid size-10 place-items-center rounded-full text-ink/70 hover:bg-ink/5 hover:text-ink focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
        >
          <Icon className="size-5" aria-hidden />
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
