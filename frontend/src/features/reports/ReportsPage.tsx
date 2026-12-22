import { Printer } from "lucide-react";
import { useCallback, useEffect, useState } from "react";
import { PageSubtitle } from "@/components/PageSubtitle";
import { PageTitle } from "@/components/PageTitle";
import { ghostButton } from "@/components/styles";
import { CashFlowSection } from "@/features/reports/CashFlowSection";
import { DrillDown } from "@/features/reports/DrillDown";
import { FilterBar } from "@/features/reports/FilterBar";
import { IncomeSpendingSection } from "@/features/reports/IncomeSpendingSection";
import { NetWorthSection } from "@/features/reports/NetWorthSection";
import { PeriodPicker } from "@/features/reports/PeriodPicker";
import { RankLine } from "@/features/reports/RankLine";
import { SpendingSection } from "@/features/reports/SpendingSection";
import { useAccountOptions, useReport } from "@/features/reports/api";
import type { Drill } from "@/features/reports/drill";
import {
  CURRENT_MONTH,
  describePeriod,
  resolveLegacy,
  type Period,
  type ShownPeriod,
} from "@/features/reports/period";
import { text } from "@/features/reports/text";
import {
  useReportParams,
  type ReportParams,
} from "@/features/reports/url-state";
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
  const legacyRange = period.kind === "legacy" ? period.range : null;
  const resolvedRange = data?.range;
  const resolvedFrom = data?.from;
  const resolvedTo = data?.to;
  useEffect(() => {
    if (!legacyRange || resolvedRange !== legacyRange) return;
    if (!resolvedFrom || !resolvedTo) return;
    setParams({
      ...params,
      period: resolveLegacy(
        { kind: "legacy", range: legacyRange },
        resolvedFrom,
        resolvedTo,
      ),
    });
  }, [legacyRange, resolvedRange, resolvedFrom, resolvedTo, params, setParams]);
  const shownPeriod: ShownPeriod =
    period.kind === "legacy" ? CURRENT_MONTH : period;

  // Stable, so the picker's effect (a period after today → the current month) runs only on change.
  const setPeriod = useCallback(
    (next: Period) => setParams({ ...params, period: next }),
    [params, setParams],
  );

  const names = new Map<string, string>();
  for (const g of categories.data ?? []) {
    if (g.key) names.set(g.key, g.name ?? g.key);
    for (const c of g.categories ?? [])
      if (c.key) names.set(c.key, c.name ?? c.key);
  }
  const nameOf = (key: string | undefined) =>
    key ? (text.flowNames[key] ?? names.get(key) ?? key) : "";

  // Merchants picked from a search keep their names after the search changes (chips and print).
  const [picked, setPicked] = useState<Record<string, string>>({});
  const merchantNames = {
    ...Object.fromEntries(
      (data?.spending?.topMerchants ?? []).map((m) => [
        m.merchantKey ?? "",
        m.merchant ?? "",
      ]),
    ),
    ...picked,
  };
  const accounts = useAccountOptions();
  const accountNames = new Map(
    (accounts.data ?? []).map((a) => [a.id ?? "", a.name ?? ""]),
  );

  const sectionProps = data && {
    report: data,
    params,
    nameOf,
    onDrill: setDrill,
  };

  return (
    <div className="flex flex-col gap-6 print:gap-4">
      <div data-testid="print-title" className="hidden print:block">
        <h1 className="text-xl font-semibold">{text.print.title}</h1>
        <p className="text-[15px]">
          {describePeriod(shownPeriod, data?.today)}
        </p>
        <p className="text-sm">
          {filterWords(params, {
            accounts: (id) => accountNames.get(id) || id,
            categories: (key) => names.get(key) ?? key,
            merchants: (key) => merchantNames[key] ?? key,
          })}
        </p>
      </div>

      <div className="flex flex-wrap items-start justify-between gap-3 print:hidden">
        <div>
          <PageTitle>{text.page.title}</PageTitle>
          {data?.from && data.to && (
            <PageSubtitle>
              {text.page.covers(formatDate(data.from), formatDate(data.to))}
            </PageSubtitle>
          )}
        </div>
        <button
          type="button"
          onClick={() => window.print()}
          className={ghostButton}
        >
          <Printer className="size-4" aria-hidden />
          {text.print.button}
        </button>
      </div>

      {/* The period sets what every section shows, so it comes first, right under the title. */}
      <div className="print:hidden">
        <PeriodPicker
          period={shownPeriod}
          from={data?.from}
          to={data?.to}
          today={data?.today}
          error={rangeError}
          onChange={setPeriod}
        />
      </div>

      {data?.rank && <RankLine line={data.rank} />}

      <div className="print:hidden">
        <FilterBar
          params={params}
          onChange={setParams}
          merchantNames={merchantNames}
          onMerchantPicked={(key, name) =>
            setPicked((now) => ({ ...now, [key]: name }))
          }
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

      {drill && (
        <div className="print:hidden">
          <DrillDown drill={drill} onClose={() => setDrill(null)} />
        </div>
      )}
    </div>
  );
}

/** The active filters in words for the printed title: "Accounts: Checking, Savings · Merchant: Starbucks". */
function filterWords(
  params: ReportParams,
  nameOf: Record<
    "accounts" | "categories" | "merchants",
    (key: string) => string
  >,
): string {
  const lists = [
    ["accounts", params.accountIds],
    ["categories", params.categoryKeys],
    ["merchants", params.merchantKeys],
  ] as const;
  return lists
    .filter(([, keys]) => keys.length > 0)
    .map(([field, keys]) => {
      const [one, many] = text.print[field];
      return text.print.filter(one, many, keys.map(nameOf[field]));
    })
    .join(text.print.separator);
}
