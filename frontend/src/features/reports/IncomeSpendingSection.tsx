import { DataTable, drillButton } from "@/features/reports/DataTable";
import { IncomeSpendingChart } from "@/features/reports/IncomeSpendingChart";
import { SavedPeers } from "@/features/reports/IncomePeers";
import { SectionCard } from "@/features/reports/SectionCard";
import { bucketFlowDrill, type SectionProps } from "@/features/reports/drill";
import {
  incomeSpendingRows,
  isRunning,
  type Bucket,
  type Row,
} from "@/features/reports/income-spending-rows";
import { text } from "@/features/reports/text";
import { hasFilters } from "@/features/reports/url-state";

/**
 * Income and spending as a bar pair per day, week, month, or year (the server picks which suits the
 * period). By day and week a line adds up what's saved so far; by month and year it is each one's
 * savings rate, on its own axis.
 */
export function IncomeSpendingSection({
  report,
  params,
  onDrill,
  frame,
  peerContext,
}: SectionProps) {
  const currency = report.currency ?? "USD";
  const is = report.incomeSpending ?? {};
  const unit = is.unit ?? "month";
  const running = isRunning(unit);
  const buckets = is.buckets ?? [];
  const data = incomeSpendingRows(buckets, unit, currency);
  // Early in a month there is often no paycheck yet, so by day and week spending alone still draws.
  const showNoIncome =
    is.noIncome && !(running && data.some((row) => row.income || row.spending));

  const drillBucket = (
    row: Row,
    bucket: Bucket | undefined,
    flow: "income" | "spending",
  ) => {
    if (!bucket || row[flow] === null) return;
    const amount = row.shown[flow];
    const title = text.drill.inPeriod(text.incomeSpending[flow], row.label);
    onDrill(
      bucketFlowDrill(
        params,
        { start: row.start, end: bucket.end ?? row.start },
        report.to ?? row.start,
        flow,
        { title, total: amount },
      ),
    );
  };

  /** A bucket's income or spending, as a button that narrows the transactions behind it. */
  const flowCell = (row: Row, bucket: Bucket, flow: "income" | "spending") => {
    const amount = row.shown[flow];
    const title = text.drill.inPeriod(text.incomeSpending[flow], row.label);
    return (
      <button
        type="button"
        className={drillButton}
        aria-label={text.incomeSpending.drill(title)}
        onClick={() => drillBucket(row, bucket, flow)}
      >
        {amount}
      </button>
    );
  };

  return (
    <SectionCard
      title={text.incomeSpending.title}
      subtitle={text.incomeSpending.by[unit]}
      csvSection="income-spending"
      {...frame}
      peer={
        <SavedPeers params={params} context={peerContext} currency={currency} />
      }
      chart={
        showNoIncome ? (
          <p className="text-[15px]">
            {hasFilters(params)
              ? text.incomeSpending.noIncome
              : text.incomeSpending.noIncomeUnfiltered}
          </p>
        ) : data.length === 0 ? (
          <p className="text-sm text-ink/70">{text.section.empty}</p>
        ) : (
          <IncomeSpendingChart
            rows={data}
            unit={unit}
            currency={currency}
            onDrill={(index, flow) =>
              drillBucket(data[index], buckets[index], flow)
            }
          />
        )
      }
      table={
        <DataTable
          caption={text.incomeSpending.title}
          head={[
            { value: text.incomeSpending.unit[unit] },
            { value: text.incomeSpending.income, numeric: true },
            { value: text.incomeSpending.spending, numeric: true },
            { value: text.incomeSpending.saved, numeric: true },
            {
              value: running
                ? text.incomeSpending.savedSoFar
                : text.incomeSpending.savingsRate,
              numeric: true,
            },
          ]}
          rows={data.flatMap((row, i) =>
            // A day or week to come has nothing to list yet.
            row.income === null
              ? []
              : [
                  [
                    { value: row.label },
                    {
                      value: flowCell(row, buckets[i], "income"),
                      numeric: true,
                    },
                    {
                      value: flowCell(row, buckets[i], "spending"),
                      numeric: true,
                    },
                    { value: row.shown.saved, numeric: true },
                    {
                      value: running ? row.shown.savedSoFar : row.shown.rate,
                      numeric: true,
                    },
                  ],
                ],
          )}
        />
      }
    />
  );
}
