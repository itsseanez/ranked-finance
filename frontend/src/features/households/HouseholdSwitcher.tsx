import { ChevronDown } from "lucide-react";
import { useState } from "react";
import { FormError } from "@/components/Field";
import { Menu, type MenuItem } from "@/components/Menu";
import { useSwitchHousehold } from "@/features/households/api";
import { householdInitials } from "@/features/households/initials";
import { NewHouseholdDialog } from "@/features/households/NewHouseholdDialog";
import { text } from "@/features/households/text";
import { useMe } from "@/lib/me";

const NEW = "new-household";

const railButton =
  "flex h-14 w-full items-center justify-center rounded-[10px] hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent";

/** The household's initials in a round accent-tint badge, so it never looks like a page link. */
function Badge({ name, className }: { name: string; className: string }) {
  return (
    <span
      aria-hidden
      className={`flex shrink-0 items-center justify-center rounded-full bg-accent-tint font-semibold text-accent ${className}`}
    >
      {householdInitials(name)}
    </span>
  );
}
const menuButton =
  "flex h-[52px] w-full items-center gap-4 rounded-2xl px-4 text-left text-lg hover:bg-ink/5 focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-accent";

/**
 * The household switcher: the person's households, the current one checked, and "New household".
 * `rail` is the compact button under the wordmark on desktop; `menu` is a full-width row in the
 * phone menu. Switching resets every query and goes Home (useSwitchHousehold).
 */
export function HouseholdSwitcher({ variant }: { variant: "rail" | "menu" }) {
  const me = useMe();
  const switchHousehold = useSwitchHousehold();
  const [creating, setCreating] = useState(false);
  if (!me.data) return null;
  const current = me.data.household;
  const households = me.data.households ?? [];
  const currentName = current?.name ?? "";

  const items: MenuItem<string>[] = [
    ...households.map((household) => ({
      id: household.id ?? "",
      label: household.name ?? "",
      checked: household.id === current?.id,
    })),
    { id: NEW, label: text.switcher.newHousehold },
  ];

  const onSelect = (id: string) => {
    if (id === NEW) {
      setCreating(true);
      return;
    }
    if (id === current?.id) return;
    switchHousehold.mutate(id);
  };

  return (
    <>
      <Menu
        label={text.switcher.menuLabel}
        items={items}
        onSelect={onSelect}
        align="start"
        buttonClassName={variant === "rail" ? railButton : menuButton}
      >
        {/* The rail shows only initials; the label always says the full name. */}
        <span className="sr-only">
          {text.switcher.buttonLabel(currentName)}
        </span>
        {variant === "rail" ? (
          <span
            aria-hidden
            title={currentName}
            className="flex items-center gap-0.5"
          >
            <Badge name={currentName} className="size-9 text-[13px]" />
            <ChevronDown className="size-3 shrink-0" />
          </span>
        ) : (
          <>
            <Badge name={currentName} className="size-8 text-[12px]" />
            <span aria-hidden className="min-w-0 flex-1 truncate">
              {currentName}
            </span>
            <ChevronDown className="size-4 shrink-0" aria-hidden />
          </>
        )}
      </Menu>
      {switchHousehold.isError && (
        <div className={variant === "rail" ? "sr-only" : "px-4 pt-1"}>
          <FormError message={text.switcher.switchFailed} />
        </div>
      )}
      {creating && <NewHouseholdDialog onClose={() => setCreating(false)} />}
    </>
  );
}
