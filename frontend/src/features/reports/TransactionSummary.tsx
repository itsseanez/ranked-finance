import { useId, type ReactNode } from "react";
import { card } from "@/components/styles";
import { useReportSummary, type DrillTarget } from "@/features/reports/api";
import { text } from "@/features/reports/text";
import type { ReportParams } from "@/features/reports/url-state";
import { messageFor } from "@/lib/errors";
import { formatDate, formatMoney } from "@/lib/money";

const countFormat = new Intl.NumberFormat();

function SummaryRow({
  label,
  value,
  detail,
}: {
  label: string;
  value: ReactNode;
  detail?: ReactNode;
}) {
  return (
    <div className="flex flex-wrap items-baseline justify-between gap-x-4 gap-y-0.5 py-3 first:pt-0 last:pb-0">
      <dt className="shrink-0 text-sm text-ink/70">{label}</dt>
      <dd className="min-w-0 text-right text-sm font-semibold tabular-nums">
        {value}
      </dd>
      {detail}
    </div>
  );
}

/**
 * Summary card beside the report's transactions list (above it on phones). Always describes the
 * exact transactions matched by `params` and `target`: on a narrowed flow (`income`, `spending`,
 * or `invested`) only that flow's total shows, while on Cash flow "Total income" and "Total
 * spending" always show and "Total invested" appears only when non-zero.
 */
export function TransactionSummary({
  params,
  target,
  currency,
  subtitle,
  enabled = true,
}: {
  params: ReportParams;
  target: DrillTarget;
  currency: string;
  /** What a chart click narrowed the summary to, kept visible in print where the chip hides. */
  subtitle?: string;
  enabled?: boolean;
}) {
  const headingId = useId();
  const query = useReportSummary(params, target, enabled);
  const data = query.data;
  const count = data?.count ?? 0;
  const empty = count === 0;
  const showIncome = target.flow !== "spending" && target.flow !== "invested";
  const showSpending = target.flow !== "income" && target.flow !== "invested";
  const showInvested =
    target.flow === "invested" ||
    (!empty && Number(data?.invested ?? "0") !== 0);
  const dash = text.summary.emptyValue;

  return (
    <section
      aria-labelledby={headingId}
      className={`${card} flex flex-col gap-4 p-5 print:break-inside-avoid print:border-0 print:p-0`}
    >
      <div>
        <h2 id={headingId} className="text-base font-semibold">
          {text.summary.heading}
        </h2>
        {subtitle && <p className="text-sm text-ink/70">{subtitle}</p>}
      </div>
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
                <span
                  className={
                    Number(data.largest.amount ?? "0") > 0 ? "text-gain" : ""
                  }
                >
                  {formatMoney(data.largest.amount ?? "0", currency, {
                    signed: true,
                  })}
                </span>
              )
            }
            detail={
              !empty &&
              data?.largest &&
              (data.largest.merchant || data.largest.date) ? (
                <dd className="flex basis-full items-center justify-end gap-1 overflow-hidden text-xs font-normal text-ink/70">
                  {data.largest.merchant && (
                    <span className="truncate">{data.largest.merchant}</span>
                  )}
                  {data.largest.merchant && data.largest.date && (
                    <span aria-hidden className="shrink-0">
                      ·
                    </span>
                  )}
                  {data.largest.date && (
                    <span className="shrink-0">
                      {formatDate(data.largest.date)}
                    </span>
                  )}
                </dd>
              ) : undefined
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
          {showIncome && (
            <SummaryRow
              label={text.summary.totalIncome}
              value={
                empty
                  ? dash
                  : formatMoney(data?.income ?? "0", currency, { cents: true })
              }
            />
          )}
          {showSpending && (
            <SummaryRow
              label={text.summary.totalSpending}
              value={
                empty
                  ? dash
                  : formatMoney(data?.spending ?? "0", currency, {
                      cents: true,
                    })
              }
            />
          )}
          {showInvested && (
            <SummaryRow
              label={text.summary.totalInvested}
              value={
                empty
                  ? dash
                  : formatMoney(data?.invested ?? "0", currency, {
                      cents: true,
                    })
              }
            />
          )}
        </dl>
      )}
    </section>
  );
}
