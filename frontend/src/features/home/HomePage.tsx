import { FormError } from "@/components/Field";
import { NetWorthCard } from "@/components/NetWorthCard";
import { SegmentedControl } from "@/components/SegmentedControl";
import { RankBadge } from "@/features/home/RankBadge";
import { RoadToLegend } from "@/features/home/RoadToLegend";
import { useHomeScope } from "@/features/home/scope";
import { text } from "@/features/home/text";
import { useCanEdit } from "@/lib/can-edit";
import { useRanks } from "@/lib/ranks";
import type { ViewScope } from "@/lib/view-scope";

export function HomePage() {
  const ranks = useRanks();
  // Guests own no accounts: they see the household only, with no switch.
  const canEdit = useCanEdit();
  const [scope, setScope] = useHomeScope(canEdit);
  // The rank is the household's in both views (shared accounts only); Just me says so.
  const justMe = scope === "me";

  return (
    <div className="flex flex-col gap-6">
      <h1 className="sr-only">{text.page.title}</h1>
      {canEdit && (
        <SegmentedControl<ViewScope>
          legend={text.scope.legend}
          options={[
            { value: "household", label: text.scope.household },
            { value: "me", label: text.scope.me },
          ]}
          value={scope}
          onChange={setScope}
          className="self-start"
        />
      )}
      <NetWorthCard
        scope={scope}
        badge={
          ranks.data && (
            <RankBadge
              view={ranks.data}
              label={justMe ? text.scope.householdRank : undefined}
            />
          )
        }
      />
      {ranks.isError ? (
        <FormError message={text.ranks.loadFailed} />
      ) : ranks.data ? (
        <RoadToLegend view={ranks.data} household={justMe} />
      ) : null}
    </div>
  );
}
