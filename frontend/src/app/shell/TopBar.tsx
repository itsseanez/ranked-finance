import { MessageCircle } from "lucide-react";
import { shellText } from "@/app/shell/text";

type TopBarProps = {
  askOpen: boolean;
  onAskToggle: () => void;
};

/**
 * Desktop top bar: only Ask, as an icon button at the right (its name stays "Ask"). Notifications, Settings, and the theme live in the
 * profile menu at the foot of the rail.
 */
export function TopBar({ askOpen, onAskToggle }: TopBarProps) {
  return (
    <header className="flex items-center gap-3 px-8 pt-[18px] pb-4">
      <div className="ml-auto flex items-center gap-3">
        <button
          type="button"
          aria-expanded={askOpen}
          aria-controls="ask-panel"
          onClick={onAskToggle}
          aria-label={shellText.ask}
          title={shellText.ask}
          className="grid size-10 place-items-center rounded-full text-accent hover:bg-accent-tint focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
        >
          <MessageCircle className="size-5" aria-hidden />
        </button>
      </div>
    </header>
  );
}
