import { ChevronDown } from "lucide-react";
import { Menu, type MenuItem } from "@/components/Menu";
import { secondaryButton } from "@/components/styles";
import type { SavedSummary } from "@/features/reports/api";
import { text } from "@/features/reports/text";

/** What the menu asks for: open a report (null is your layout), or rename or delete the open one. */
export type SavedMenuChoice =
  { kind: "open"; id: string | null } | { kind: "rename" } | { kind: "delete" };

/**
 * "Saved reports ▾": your layout first, then each saved report with the open one checked, then
 * Rename and Delete for the open report.
 */
export function SavedReportsMenu({
  reports,
  openId,
  canEdit,
  onChoose,
}: {
  reports: SavedSummary[];
  openId: string | null;
  /** False for a guest: only opening is offered. */
  canEdit: boolean;
  onChoose: (choice: SavedMenuChoice) => void;
}) {
  const t = text.saved;
  const items: MenuItem<string>[] = [
    { id: "layout", label: t.yourLayout, checked: openId === null },
    ...reports.flatMap((r) =>
      r.id
        ? [
            {
              id: `report:${r.id}`,
              label: r.name ?? "",
              checked: r.id === openId,
            },
          ]
        : [],
    ),
    ...(openId && canEdit
      ? [
          { id: "rename", label: t.rename },
          { id: "delete", label: t.delete, danger: true },
        ]
      : []),
  ];
  return (
    <Menu
      label={t.menu}
      items={items}
      buttonClassName={`${secondaryButton} gap-1.5`}
      onSelect={(id) =>
        onChoose(
          id === "rename" || id === "delete"
            ? { kind: id }
            : {
                kind: "open",
                id: id === "layout" ? null : id.slice("report:".length),
              },
        )
      }
    >
      {t.menu}
      <ChevronDown className="size-4" aria-hidden />
    </Menu>
  );
}
