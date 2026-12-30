import { useId, type ReactNode } from "react";
import { card } from "@/components/styles";
import { useReportSummary, type DrillTarget } from "@/features/reports/api";
import { text } from "@/features/reports/text";
import type { ReportParams } from "@/features/reports/url-state";
import { messageFor } from "@/lib/errors";
import { formatDate, formatMoney } from "@/lib/money";

const countFormat = new Intl.NumberFormat();

function SummaryRow({ label, value }: { label: string; value: ReactNode }) {
  return (
    <div className="flex items-baseline justify-between gap-4 py-3 first:pt-0 last:pb-0">
      <dt className="text-sm text-ink/70">{label}</dt>
      <dd className="min-w-0 text-right text-sm font-semibold tabular-nums">
        {value}
      </dd>
    </div>
  );
}

/**
 * Summary card beside the report's transactions list (above it on phones). Always describes the
 * exact transactions matched by `params` and `target`, and shows "Total invested" only when the
 * listed rows hold invested money.
 */
export function TransactionSummary({
  params,
  target,
  currency,
  enabled = true,
}: {
  params: ReportParams;
  target: DrillTarget;
  currency: string;
  enabled?: boolean;
}) {
  const headingId = useId();
  const query = useReportSummary(params, target, enabled);
  const data = query.data;
  const count = data?.count ?? 0;
  const empty = count === 0;
  const hasInvested = !empty && Number(data?.invested ?? "0") !== 0;
  const dash = text.summary.emptyValue;

  return (
    <section
      aria-labelledby={headingId}
      className={`${card} flex flex-col gap-4 p-5 print:break-inside-avoid print:border-0 print:p-0`}
    >
      <h2 id={headingId} className="text-base font-semibold">
        {text.summary.heading}
      </h2>
      {query.isPending ? (
        <p className="text-sm text-ink/70">{text.summary.loading}</p>
      ) : query.isError ? (
        <p role="alert" className="text-sm text-debt">
          {text.summary.failed} {messageFor(query.error)}
        </p>
      ) : (
        <dl
          aria-busy={query.isFetching}
          className={`flex flex-col divide-y divide-line transition-opacity motion-reduce:transition-none ${
            query.isPlaceholderData ? "opacity-60" : ""
          }`}
        >
          <SummaryRow
            label={text.summary.totalTransactions}
            value={empty ? dash : countFormat.format(count)}
          />
          <SummaryRow
            label={text.summary.largestTransaction}
            value={
              empty || !data?.largest ? (
                dash
              ) : (
                <div className="flex flex-col items-end gap-0.5">
                  <span
                    className={
                      Number(data.largest.amount ?? "0") > 0 ? "text-gain" : ""
                    }
                  >
                    {formatMoney(data.largest.amount ?? "0", currency, {
                      signed: true,
                    })}
                  </span>
                  <span className="max-w-full truncate text-xs font-normal text-ink/70">
                    {data.largest.merchant}
                    {data.largest.merchant && data.largest.date ? " · " : ""}
                    {data.largest.date ? formatDate(data.largest.date) : ""}
                  </span>
                </div>
              )
            }
          />
          <SummaryRow
            label={text.summary.averageTransaction}
            value={
              empty || !data?.average
                ? dash
                : formatMoney(data.average, currency, { cents: true })
            }
          />
          <SummaryRow
            label={text.summary.totalIncome}
            value={
              empty
                ? dash
                : formatMoney(data?.income ?? "0", currency, { cents: true })
            }
          />
          <SummaryRow
            label={text.summary.totalSpending}
            value={
              empty
                ? dash
                : formatMoney(data?.spending ?? "0", currency, { cents: true })
            }
          />
          {hasInvested && (
            <SummaryRow
              label={text.summary.totalInvested}
              value={formatMoney(data?.invested ?? "0", currency, {
                cents: true,
              })}
            />
          )}
        </dl>
      )}
    </section>
  );
}
