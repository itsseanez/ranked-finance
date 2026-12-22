import { useState } from "react";
import { FormError } from "@/components/Field";
import { NetWorthChart } from "@/components/NetWorthChart";
import { netWorthChartText } from "@/components/net-worth-chart-text";
import { NetWorthHeader } from "@/components/NetWorthHeader";
import { useNetWorth } from "@/features/home/api";
import { RankBadge } from "@/features/home/RankBadge";
import { RoadToLegend } from "@/features/home/RoadToLegend";
import { text } from "@/features/home/text";
import { messageFor } from "@/lib/errors";
import { useNetWorthHistory, type HistoryRange } from "@/lib/net-worth";
import { useRanks } from "@/lib/ranks";
import { card } from "@/components/styles";

export function HomePage() {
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
            {netWorthChartText.loadingHistory}
          </p>
        ) : history.isError ? (
          <FormError message={netWorthChartText.historyFailed} />
        ) : netWorth.data ? (
          <NetWorthChart
            points={history.data.points ?? []}
            range={range}
            currency={netWorth.data.currency ?? "USD"}
            onRangeChange={setRange}
          />
        ) : null}
      </section>
      {ranks.isError ? (
        <FormError message={text.ranks.loadFailed} />
      ) : ranks.data ? (
        <RoadToLegend view={ranks.data} />
      ) : null}
    </div>
  );
}
