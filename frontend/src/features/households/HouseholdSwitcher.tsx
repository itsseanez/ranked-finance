import { ChevronDown } from "lucide-react";
import { useState } from "react";
import { FormError } from "@/components/Field";
import { Menu, type MenuItem } from "@/components/Menu";
import { useSwitchHousehold } from "@/features/households/api";
import { householdInitials } from "@/lib/initials";
import { NewHouseholdDialog } from "@/features/households/NewHouseholdDialog";
import { text } from "@/features/households/text";
import { useMe } from "@/lib/me";
import { rankColors, useRanks } from "@/lib/ranks";

const NEW = "new-household";

// `group` lets the chevron flip while the menu is open (the button's aria-expanded), like the
// profile button's.
const railButton =
  "group flex h-14 w-full items-center justify-center rounded-[10px] hover:bg-ink/5 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent";

/**
 * The household's initials in a round badge colored like its rank medal (an unranked household gets
 * Iron's outline color), so it never looks like a page link. The rank color is the ring and a light
 * wash; the initials stay in ink, because the rank colors only promise 3:1 against the card, short
 * of the 4.5:1 that text this small needs.
 */
function Badge({
  name,
  rank,
  className,
}: {
  name: string;
  rank: string | null;
  className: string;
}) {
  const color = (rank && rankColors[rank]) || "var(--color-medal-iron)";
  return (
    <span
      aria-hidden
      className={`flex shrink-0 items-center justify-center rounded-full font-semibold text-ink ${className}`}
      style={{
        border: `2px solid ${color}`,
        backgroundColor: `color-mix(in srgb, ${color} 14%, transparent)`,
      }}
    >
      {householdInitials(name)}
    </span>
  );
}
const menuButton =
  "group flex h-[52px] w-full items-center gap-4 rounded-2xl px-4 text-left text-lg hover:bg-ink/5 focus-visible:outline-2 focus-visible:-outline-offset-2 focus-visible:outline-accent";

/**
 * The household switcher: the person's households, the current one checked, and "New household".
 * `rail` is the compact button under the wordmark on desktop; `menu` is a full-width row in the
 * phone menu. Switching resets every query and goes Home (useSwitchHousehold).
 */
export function HouseholdSwitcher({ variant }: { variant: "rail" | "menu" }) {
  const me = useMe();
  const ranks = useRanks();
  const switchHousehold = useSwitchHousehold();
  const [creating, setCreating] = useState(false);
  // One household has nothing to switch to; "New household" lives in Settings then.
  if (!me.data || (me.data.households ?? []).length < 2) return null;
  const rank = ranks.data?.rank ?? null;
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

  const content = (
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
          <span aria-hidden title={currentName} className="flex items-center">
            <Badge
              name={currentName}
              rank={rank}
              className="size-9 text-[13px]"
            />
            <ChevronDown className="ml-0.5 size-3 shrink-0 transition-transform group-aria-expanded:rotate-180 motion-reduce:transition-none" />
          </span>
        ) : (
          <>
            <Badge
              name={currentName}
              rank={rank}
              className="size-8 text-[12px]"
            />
            <span aria-hidden className="min-w-0 flex-1 truncate">
              {currentName}
            </span>
            <ChevronDown
              className="size-4 shrink-0 transition-transform group-aria-expanded:rotate-180 motion-reduce:transition-none"
              aria-hidden
            />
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
  // The bordered slot belongs to the switcher, so a hidden switcher leaves no empty slot behind.
  return variant === "rail" ? (
    <div className="mb-2 border-b border-line px-1.5 pb-2">{content}</div>
  ) : (
    <div className="mb-3 border-b border-line pb-3">{content}</div>
  );
}
