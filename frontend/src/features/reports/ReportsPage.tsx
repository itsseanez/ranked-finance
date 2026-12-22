import { useEffect, useState } from "react";
import { PageSubtitle } from "@/components/PageSubtitle";
import { PageTitle } from "@/components/PageTitle";
import { CashFlowSection } from "@/features/reports/CashFlowSection";
import { DrillDown } from "@/features/reports/DrillDown";
import { FilterBar } from "@/features/reports/FilterBar";
import { IncomeSpendingSection } from "@/features/reports/IncomeSpendingSection";
import { NetWorthSection } from "@/features/reports/NetWorthSection";
import { PeriodPicker } from "@/features/reports/PeriodPicker";
import { RankLine } from "@/features/reports/RankLine";
import { SpendingSection } from "@/features/reports/SpendingSection";
import { useReport } from "@/features/reports/api";
import type { Drill } from "@/features/reports/drill";
import {
  CURRENT_MONTH,
  rangeOf,
  resolveLegacy,
} from "@/features/reports/period";
import { text } from "@/features/reports/text";
import { useReportParams } from "@/features/reports/url-state";
import { useCategories } from "@/lib/categories";
import { fieldErrors, messageFor } from "@/lib/errors";
import { formatDate } from "@/lib/money";

export function ReportsPage() {
  const [params, setParams] = useReportParams();
  const report = useReport(params);
  const [drill, setDrill] = useState<Drill | null>(null);
  const categories = useCategories();
  const data = report.data;
  const errors = fieldErrors(report.error);
  const { range: rangeError, ...otherErrors } = errors;
  const otherMessages = Object.values(otherErrors);

  // An old link's preset (last month, last 12 months) depends on today, which only the server
  // knows: once its report arrives, the URL switches to the period the server resolved.
  const { period } = params;
  const legacy =
    period.kind === "legacy" &&
    data?.range === rangeOf(period) &&
    data.from &&
    data.to
      ? resolveLegacy(period, data.from, data.to)
      : null;
  useEffect(() => {
    if (legacy) setParams({ ...params, period: legacy });
  }, [legacy, params, setParams]);
  const shownPeriod =
    period.kind === "legacy" ? (legacy ?? CURRENT_MONTH) : period;

  const names = new Map<string, string>();
  for (const g of categories.data ?? []) {
    if (g.key) names.set(g.key, g.name ?? g.key);
    for (const c of g.categories ?? [])
      if (c.key) names.set(c.key, c.name ?? c.key);
  }
  const nameOf = (key: string | undefined) =>
    key ? (text.flowNames[key] ?? names.get(key) ?? key) : "";

  const merchantNames = Object.fromEntries(
    (data?.spending?.topMerchants ?? []).map((m) => [
      m.merchantKey ?? "",
      m.merchant ?? "",
    ]),
  );

  const sectionProps = data && {
    report: data,
    params,
    nameOf,
    onDrill: setDrill,
  };

  return (
    <div className="flex flex-col gap-6">
      <div>
        <PageTitle>{text.page.title}</PageTitle>
        {data?.from && data.to && (
          <PageSubtitle>
            {text.page.covers(formatDate(data.from), formatDate(data.to))}
          </PageSubtitle>
        )}
      </div>

      {data?.rank && <RankLine line={data.rank} />}

      <div className="flex flex-col gap-4">
        <PeriodPicker
          period={shownPeriod}
          from={data?.from}
          to={data?.to}
          today={data?.today}
          error={rangeError}
          onChange={(next) => setParams({ ...params, period: next })}
        />
        <FilterBar
          params={params}
          onChange={setParams}
          merchantNames={merchantNames}
        />
      </div>

      {report.isPending ? (
        <p className="text-sm text-ink/70">{text.page.loading}</p>
      ) : report.isError ? (
        // A refused period is already explained beside the picker.
        rangeError && otherMessages.length === 0 ? null : (
          <div role="alert" className="text-sm text-warn">
            {otherMessages.length > 0 ? (
              otherMessages.map((m) => <p key={m}>{m}</p>)
            ) : (
              <p>
                {text.page.loadFailed} {messageFor(report.error)}
              </p>
            )}
          </div>
        )
      ) : sectionProps ? (
        <div
          className={`flex flex-col gap-6 transition-opacity motion-reduce:transition-none ${report.isPlaceholderData ? "opacity-60" : ""}`}
          aria-busy={report.isFetching}
        >
          <CashFlowSection {...sectionProps} />
          <SpendingSection {...sectionProps} />
          <IncomeSpendingSection {...sectionProps} />
          <NetWorthSection {...sectionProps} />
        </div>
      ) : null}

      {drill && <DrillDown drill={drill} onClose={() => setDrill(null)} />}
    </div>
  );
}
