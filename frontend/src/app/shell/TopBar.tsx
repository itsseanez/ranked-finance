import { MessageCircle } from "lucide-react";
import { shellText } from "@/app/shell/text";

type TopBarProps = {
  askOpen: boolean;
  onAskToggle: () => void;
};

/**
 * Desktop top bar: only Ask, at the right. Notifications, Settings, and the theme live in the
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
          className="flex h-10 items-center gap-2 rounded-full border border-accent px-4 text-sm font-medium text-accent hover:bg-accent-tint"
        >
          <MessageCircle className="size-4" aria-hidden />
          {shellText.ask}
        </button>
      </div>
    </header>
  );
}
