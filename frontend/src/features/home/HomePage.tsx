import { useState } from "react";
import { FormError } from "@/components/Field";
import {
  useNetWorth,
  useNetWorthHistory,
  type HistoryRange,
} from "@/features/home/api";
import { NetWorthChart } from "@/features/home/NetWorthChart";
import { NetWorthHeader } from "@/features/home/NetWorthHeader";
import { text } from "@/features/home/text";
import { messageFor } from "@/lib/errors";

export function HomePage() {
  const [range, setRange] = useState<HistoryRange>("30d");
  const netWorth = useNetWorth();
  const history = useNetWorthHistory(range);

  return (
    <div className="flex flex-col gap-6">
      <h1 className="sr-only">{text.page.title}</h1>
      <section className="rounded-2xl border border-line bg-card p-6">
        {netWorth.isPending ? (
          <p className="text-sm text-ink/70">{text.netWorth.loading}</p>
        ) : netWorth.isError ? (
          <FormError message={messageFor(netWorth.error)} />
        ) : (
          <NetWorthHeader
            total={netWorth.data.total ?? "0"}
            changeThisWeek={netWorth.data.changeThisWeek}
            currency={netWorth.data.currency ?? "USD"}
          />
        )}
        {history.isPending || netWorth.isPending ? (
          <p className="mt-4 text-sm text-ink/70">
            {text.chart.loadingHistory}
          </p>
        ) : history.isError ? (
          <FormError message={messageFor(history.error)} />
        ) : netWorth.data ? (
          <NetWorthChart
            points={history.data.points ?? []}
            range={range}
            currency={netWorth.data.currency ?? "USD"}
            onRangeChange={setRange}
          />
        ) : null}
      </section>
    </div>
  );
}
