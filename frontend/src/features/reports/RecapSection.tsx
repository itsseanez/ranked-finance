import type { ComponentProps } from "react";
import { ViewCard } from "@/features/reports/ViewCard";

/**
 * A recap's card. The attributes are print's hooks (styles/theme.css): a section stays on one page,
 * and one with `newPage` starts a page of its own.
 */
export function RecapSection({
  newPage = false,
  ...card
}: { newPage?: boolean } & ComponentProps<typeof ViewCard>) {
  return (
    <div data-recap-section data-recap-break={newPage || undefined}>
      <ViewCard heading="h2" {...card} />
    </div>
  );
}
