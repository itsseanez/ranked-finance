import { Fragment, useRef, useState, type ReactNode } from "react";
import {
  AllCardsHidden,
  CardLayoutSaveFailed,
  CustomizeButton,
  CustomizePanel,
} from "@/components/CustomizePanel";
import { FormError } from "@/components/Field";
import { NetWorthCard } from "@/components/NetWorthCard";
import { CompareCard } from "@/features/home/CompareCard";
import { RankBadge } from "@/features/home/RankBadge";
import { RoadToLegend } from "@/features/home/RoadToLegend";
import { text } from "@/features/home/text";
import { useCanEdit } from "@/lib/can-edit";
import { shownKeys, usePageCardLayout } from "@/lib/card-layouts";
import { useRanks } from "@/lib/ranks";

/**
 * Home: the household's net worth, the road to Legend, and how you compare, in the person's own
 * order (that one by default) with the cards they hid left out.
 */
export function HomePage() {
  const ranks = useRanks();
  // A guest can't save a layout (the server refuses their writes), so they get no Customize.
  const canEdit = useCanEdit();
  const layout = usePageCardLayout("home", canEdit);
  const [customizing, setCustomizing] = useState(false);
  const customizeButton = useRef<HTMLButtonElement>(null);
  const shown = shownKeys(layout.cards);

  const cards: Record<string, ReactNode> = {
    net_worth: (
      <NetWorthCard badge={ranks.data && <RankBadge view={ranks.data} />} />
    ),
    road_to_legend: ranks.isError ? (
      <FormError message={text.ranks.loadFailed} />
    ) : ranks.data ? (
      <RoadToLegend view={ranks.data} />
    ) : null,
    // Shows nothing without peers data, but keeps its place in the panel.
    compare: <CompareCard />,
  };

  return (
    <div className="flex flex-col gap-6">
      <h1 className="sr-only">{text.page.title}</h1>
      {canEdit && (
        <div className="-mb-2 flex justify-end print:hidden">
          <CustomizeButton
            ref={customizeButton}
            onClick={() => setCustomizing(true)}
          />
        </div>
      )}
      {!customizing && layout.saveFailed && (
        <CardLayoutSaveFailed onRetry={layout.retry} />
      )}
      {/* Wait for the layout, so a hidden card never flashes up first. */}
      {layout.isPending ? null : shown.length === 0 ? (
        <AllCardsHidden
          message={text.cards.allHidden}
          onCustomize={canEdit ? () => setCustomizing(true) : undefined}
        />
      ) : (
        shown.map((key) => <Fragment key={key}>{cards[key]}</Fragment>)
      )}
      {customizing && canEdit && !layout.isPending && (
        <CustomizePanel
          pageName={text.page.title}
          cards={layout.cards}
          names={text.cards.names}
          onChange={layout.setCards}
          onReset={layout.reset}
          onClose={() => setCustomizing(false)}
          returnFocus={customizeButton}
          saveFailed={layout.saveFailed}
          onRetry={layout.retry}
        />
      )}
    </div>
  );
}
