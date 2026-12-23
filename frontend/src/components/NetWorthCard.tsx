import { useId, useState, type ReactNode } from "react";
import { FormError } from "@/components/Field";
import { NetWorthChart } from "@/components/NetWorthChart";
import { netWorthCardText as text } from "@/components/net-worth-card-text";
import { netWorthChartText } from "@/components/net-worth-chart-text";
import { NetWorthHeader } from "@/components/NetWorthHeader";
import { SegmentedControl } from "@/components/SegmentedControl";
import { card, inputClass } from "@/components/styles";
import { messageFor } from "@/lib/errors";
import {
  useNetWorth,
  useNetWorthHistory,
  type HistoryRange,
} from "@/lib/net-worth";
import { accountGroupKeys, useAccountsFilter } from "@/lib/net-worth-filter";
import type { ViewScope } from "@/lib/view-scope";

const ALL = "all";
const filterOptions = [
  { value: ALL, label: text.filter.all },
  ...accountGroupKeys.map((key) => ({
    value: key as string,
    label: text.typeGroups[key],
  })),
];

/**
 * The type filter: a segmented control when the card is wide enough for all six options, a
 * labelled select when it isn't (a phone, or a narrow window). Both write the same `?type=`.
 */
function TypeFilter({
  value,
  onChange,
}: {
  value: string | null;
  onChange: (group: string | null) => void;
}) {
  const selectId = useId();
  const choose = (next: string) => onChange(next === ALL ? null : next);
  return (
    <>
      <div className="@max-[820px]:hidden">
        <SegmentedControl
          legend={text.filter.legend}
          options={filterOptions}
          value={value ?? ALL}
          onChange={choose}
        />
      </div>
      <div className="flex items-center gap-3 @min-[820px]:hidden">
        <label htmlFor={selectId} className="text-sm font-medium">
          {text.filter.legend}
        </label>
        <select
          id={selectId}
          value={value ?? ALL}
          onChange={(event) => choose(event.target.value)}
          className={`${inputClass} w-auto min-w-0 flex-1`}
        >
          {filterOptions.map((option) => (
            <option key={option.value} value={option.value}>
              {option.label}
            </option>
          ))}
        </select>
      </div>
    </>
  );
}

/**
 * The live net worth and this week's change, the type filter, and the chart for the chosen range
 * and type. The range is the card's own state; the type is in the URL (`?type=`), so a filtered
 * view can be linked to and survives a refresh. `badge` is drawn beside the number (Home's rank).
 * `scope` is whose accounts the total and chart cover (Home's Household | Just me).
 */
export function NetWorthCard({
  badge,
  scope = "household",
}: {
  badge?: ReactNode;
  scope?: ViewScope;
}) {
  const [range, setRange] = useState<HistoryRange>("30d");
  const [group, setGroup] = useAccountsFilter();
  const netWorth = useNetWorth(scope);
  const history = useNetWorthHistory(range, group ?? undefined, scope);
  const currency = netWorth.data?.currency ?? "USD";
  return (
    <section aria-label={text.label} className={`${card} @container p-6`}>
      {netWorth.isPending ? (
        <p className="text-sm text-ink/70">{text.loading}</p>
      ) : netWorth.isError ? (
        <FormError message={messageFor(netWorth.error)} />
      ) : (
        <NetWorthHeader
          total={netWorth.data.total ?? "0"}
          changeThisWeek={netWorth.data.changeThisWeek}
          currency={currency}
          badge={badge}
        />
      )}
      <div className="mt-5">
        <TypeFilter value={group} onChange={setGroup} />
      </div>
      {/* While the new type's history loads, the old line stays up, dimmed and marked busy. */}
      <div
        className={`mt-5 transition-opacity ${history.isPlaceholderData ? "opacity-50" : ""}`}
        aria-busy={history.isPlaceholderData}
      >
        {history.isPending || netWorth.isPending ? (
          <p className="text-sm text-ink/70">
            {netWorthChartText.loadingHistory}
          </p>
        ) : history.isError ? (
          <FormError message={netWorthChartText.historyFailed} />
        ) : (
          <NetWorthChart
            points={history.data.points ?? []}
            range={range}
            currency={currency}
            onRangeChange={setRange}
            series={group ? text.typeGroups[group] : undefined}
          />
        )}
      </div>
    </section>
  );
}
