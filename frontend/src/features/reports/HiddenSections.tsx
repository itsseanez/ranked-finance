import { Menu } from "@/components/Menu";
import { textLink } from "@/components/styles";
import type { SectionKey } from "@/features/reports/layout";
import { text } from "@/features/reports/text";

/** "2 hidden: Cash flow, Net worth", with a Show menu that puts one back where it was. */
export function HiddenSections({
  hidden,
  titleOf,
  onShow,
  editable = true,
}: {
  hidden: SectionKey[];
  titleOf: (key: SectionKey) => string;
  onShow: (key: SectionKey) => void;
  /** False for a guest: the hidden sections are named, with no Show menu. */
  editable?: boolean;
}) {
  if (hidden.length === 0) return null;
  return (
    <div className="flex flex-wrap items-center gap-3 text-sm text-ink/70 print:hidden">
      <p>{text.layout.hidden(hidden.map(titleOf))}</p>
      {editable && (
        <Menu
          label={text.layout.show}
          items={hidden.map((key) => ({ id: key, label: titleOf(key) }))}
          onSelect={onShow}
          buttonClassName={`${textLink} min-h-11 px-2`}
        >
          {text.layout.show}
        </Menu>
      )}
    </div>
  );
}
