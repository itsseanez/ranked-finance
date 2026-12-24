import { groupChip, type GroupView } from "@/lib/peers";
import { peersText } from "@/lib/peers-text";

/**
 * The line under every peer comparison: "Household · last 12 months · shared accounts · Couples,
 * 35–44". Flows cover the last 12 months, balances are today's; with fewer than 12 months of
 * history it says how many the figure is based on.
 */
export function PeerCaption({
  kind,
  group,
  monthsUsed,
  className = "text-sm text-ink/70",
}: {
  kind: "flows" | "today";
  group: GroupView;
  monthsUsed?: number;
  className?: string;
}) {
  const c = peersText.caption;
  const when = kind === "flows" ? c.flows : c.today;
  const based =
    kind === "flows" && monthsUsed != null && monthsUsed < 12
      ? ` (${c.basedOn(monthsUsed)})`
      : "";
  return (
    <p className={className}>
      {[c.household, `${when}${based}`, c.shared, groupChip(group)].join(" · ")}
    </p>
  );
}
