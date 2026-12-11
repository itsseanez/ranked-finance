import { useState } from "react";
import { FormError } from "@/components/Field";
import { AccountGroupCard } from "@/features/home/AccountGroupCard";
import { AddAssetDialog } from "@/features/home/AddAssetDialog";
import {
  useNetWorth,
  useNetWorthHistory,
  type HistoryRange,
} from "@/features/home/api";
import { NetWorthChart } from "@/features/home/NetWorthChart";
import { RankBadge } from "@/features/home/RankBadge";
import { RoadToLegend } from "@/features/home/RoadToLegend";
import { NetWorthHeader } from "@/features/home/NetWorthHeader";
import { text } from "@/features/home/text";
import { messageFor } from "@/lib/errors";
import { useRanks } from "@/lib/ranks";
import { card } from "@/components/styles";

export function HomePage() {
  const [addingAsset, setAddingAsset] = useState(false);
  const [range, setRange] = useState<HistoryRange>("30d");
  const netWorth = useNetWorth();
  const history = useNetWorthHistory(range);
  const ranks = useRanks();

  return (
    <div className="flex flex-col gap-6">
      <h1 className="sr-only">{text.page.title}</h1>
      <section className={`${card} p-6`}>
        {netWorth.isPending ? (
          <p className="text-sm text-ink/70">{text.netWorth.loading}</p>
        ) : netWorth.isError ? (
          <FormError message={messageFor(netWorth.error)} />
        ) : (
          <NetWorthHeader
            total={netWorth.data.total ?? "0"}
            changeThisWeek={netWorth.data.changeThisWeek}
            currency={netWorth.data.currency ?? "USD"}
            badge={ranks.data && <RankBadge view={ranks.data} />}
          />
        )}
        {history.isPending || netWorth.isPending ? (
          <p className="mt-4 text-sm text-ink/70">
            {text.chart.loadingHistory}
          </p>
        ) : history.isError ? (
          <FormError message={text.chart.historyFailed} />
        ) : netWorth.data ? (
          <NetWorthChart
            points={history.data.points ?? []}
            range={range}
            currency={netWorth.data.currency ?? "USD"}
            onRangeChange={setRange}
          />
        ) : null}
      </section>
      {/* Four across only when each card gets about 342px, enough for a name, a bank and a
          balance. A container query measures the space the cards actually have, so collapsing
          the sidebar can bring all four onto one row. */}
      {netWorth.data && (
        <div className="@container">
          <div className="grid gap-4 @min-[700px]:grid-cols-2 @min-[1416px]:grid-cols-4">
            {(netWorth.data.groups ?? []).map((group) => (
              <AccountGroupCard
                key={group.key}
                group={group}
                currency={netWorth.data.currency ?? "USD"}
                onAddAsset={() => setAddingAsset(true)}
              />
            ))}
          </div>
        </div>
      )}
      {ranks.isError ? (
        <FormError message={text.ranks.loadFailed} />
      ) : ranks.data ? (
        <RoadToLegend view={ranks.data} />
      ) : null}
      {addingAsset && <AddAssetDialog onClose={() => setAddingAsset(false)} />}
    </div>
  );
}
