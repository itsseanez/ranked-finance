import type { ReactNode } from "react";
import { PageSubtitle } from "@/components/PageSubtitle";
import { PageTitle } from "@/components/PageTitle";
import { FilterBar } from "@/features/reports/FilterBar";
import { RangePicker } from "@/features/reports/RangePicker";
import { RankLine } from "@/features/reports/RankLine";
import { SectionCard } from "@/features/reports/SectionCard";
import { useReport, type Report } from "@/features/reports/api";
import { text } from "@/features/reports/text";
import { hasFilters, useReportParams } from "@/features/reports/url-state";
import { useCategories } from "@/lib/categories";
import { fieldErrors, messageFor } from "@/lib/errors";
import { formatDate, formatMoney, formatMonth } from "@/lib/money";

type Cell = { value: ReactNode; numeric?: boolean };

/** A plain data table; it scrolls sideways inside its card, never the page. */
function DataTable({
  caption,
  head,
  rows,
}: {
  caption: string;
  head: Cell[];
  rows: Cell[][];
}) {
  if (rows.length === 0)
    return <p className="text-sm text-ink/70">{text.section.empty}</p>;
  const align = (c: Cell) =>
    c.numeric ? "text-right tabular-nums" : "text-left";
  return (
    <div className="overflow-x-auto">
      <table className="w-full border-collapse text-sm">
        <caption className="sr-only">{caption}</caption>
        <thead>
          <tr className="border-b border-line text-ink/70">
            {head.map((c, i) => (
              <th
                key={i}
                scope="col"
                className={`px-2 py-2 font-medium whitespace-nowrap first:pl-0 last:pr-0 ${align(c)}`}
              >
                {c.value}
              </th>
            ))}
          </tr>
        </thead>
        <tbody>
          {rows.map((row, r) => (
            <tr key={r} className="border-b border-line last:border-0">
              {row.map((c, i) =>
                i === 0 ? (
                  <th
                    key={i}
                    scope="row"
                    className={`py-2 pr-2 font-normal whitespace-nowrap ${align(c)}`}
                  >
                    {c.value}
                  </th>
                ) : (
                  <td
                    key={i}
                    className={`px-2 py-2 whitespace-nowrap last:pr-0 ${align(c)}`}
                  >
                    {c.value}
                  </td>
                ),
              )}
            </tr>
          ))}
        </tbody>
      </table>
    </div>
  );
}

/** A row of headline figures: the section's totals until Task 9 draws its chart. */
function Figures({ items }: { items: { label: string; value: string }[] }) {
  return (
    <dl className="grid grid-cols-2 gap-x-6 gap-y-4 sm:grid-cols-4">
      {items.map((item) => (
        <div key={item.label} className="min-w-0">
          <dt className="text-sm text-ink/70">{item.label}</dt>
          <dd className="mt-0.5 text-xl font-semibold tabular-nums">
            {item.value}
          </dd>
        </div>
      ))}
    </dl>
  );
}

function Sections({
  report,
  nameOf,
  filtered,
}: {
  report: Report;
  nameOf: (key: string | undefined) => string;
  filtered: boolean;
}) {
  const currency = report.currency ?? "USD";
  const money = (v: string | undefined) => formatMoney(v ?? "0", currency);
  const num = (v: ReactNode): Cell => ({ value: v, numeric: true });
  const cf = report.cashFlow ?? {};
  const sp = report.spending ?? {};
  const is = report.incomeSpending ?? {};
  const nw = report.netWorth ?? {};
  const nwGroups = Object.keys(text.netWorthGroups);
  const rate = (n: number | undefined) =>
    n == null ? text.incomeSpending.noRate : text.percent(n);

  return (
    <>
      <SectionCard
        title={text.cashFlow.title}
        csvSection="cash-flow"
        chart={
          cf.noIncome ? (
            <p className="text-[15px]">{text.cashFlow.noIncome}</p>
          ) : (
            <Figures
              items={[
                { label: text.cashFlow.income, value: money(cf.income) },
                { label: text.cashFlow.spending, value: money(cf.spending) },
                { label: text.cashFlow.invested, value: money(cf.invested) },
                {
                  label: text.cashFlow.savingsRate,
                  value: rate(cf.savingsRate),
                },
              ]}
            />
          )
        }
        table={
          <DataTable
            caption={text.cashFlow.title}
            head={[
              { value: text.cashFlow.flow },
              { value: text.cashFlow.side },
              num(text.cashFlow.amount),
            ]}
            rows={[
              ...(cf.sources ?? []).map((f) => [
                { value: nameOf(f.key) },
                { value: text.cashFlow.sources },
                num(money(f.amount)),
              ]),
              ...(cf.uses ?? []).map((f) => [
                { value: nameOf(f.key) },
                { value: text.cashFlow.uses },
                num(money(f.amount)),
              ]),
            ]}
          />
        }
      />
      <SectionCard
        title={text.spending.title}
        csvSection="spending"
        chart={
          <Figures
            items={[
              { label: text.spending.amount, value: money(sp.total) },
              { label: text.spending.previous, value: money(sp.previousTotal) },
              {
                label: text.spending.monthlyAverage,
                value: money(sp.monthlyAverage),
              },
            ]}
          />
        }
        table={
          <div className="flex flex-col gap-6">
            <DataTable
              caption={text.spending.title}
              head={[
                { value: text.spending.group },
                num(text.spending.amount),
                num(text.spending.previous),
                num(text.spending.monthlyAverage),
              ]}
              rows={(sp.groups ?? []).map((g) => [
                { value: nameOf(g.key) },
                num(money(g.amount)),
                num(money(g.previous)),
                num(money(g.monthlyAverage)),
              ])}
            />
            <DataTable
              caption={text.spending.topMerchants}
              head={[
                { value: text.spending.merchant },
                num(text.spending.amount),
              ]}
              rows={(sp.topMerchants ?? []).map((m) => [
                { value: m.merchant ?? m.merchantKey },
                num(money(m.spending)),
              ])}
            />
          </div>
        }
      />
      <SectionCard
        title={text.incomeSpending.title}
        csvSection="income-spending"
        chart={
          is.noIncome ? (
            <p className="text-[15px]">{text.incomeSpending.noIncome}</p>
          ) : (
            <Figures
              items={[
                { label: text.cashFlow.income, value: money(cf.income) },
                { label: text.cashFlow.spending, value: money(cf.spending) },
                { label: text.cashFlow.saved, value: money(cf.saved) },
                {
                  label: text.cashFlow.savingsRate,
                  value: rate(cf.savingsRate),
                },
              ]}
            />
          )
        }
        table={
          <DataTable
            caption={text.incomeSpending.title}
            head={[
              { value: text.incomeSpending.month },
              num(text.incomeSpending.income),
              num(text.incomeSpending.spending),
              num(text.incomeSpending.saved),
              num(text.incomeSpending.savingsRate),
            ]}
            rows={(is.months ?? []).map((m) => [
              { value: m.month ? formatMonth(m.month) : "" },
              num(money(m.income)),
              num(money(m.spending)),
              num(money(m.saved)),
              num(rate(m.savingsRate)),
            ])}
          />
        }
      />
      <SectionCard
        title={text.netWorth.title}
        csvSection="net-worth"
        note={filtered ? text.page.netWorthIgnoresFilters : undefined}
        chart={
          <Figures
            items={nwGroups.map((g) => ({
              label: text.netWorthGroups[g],
              value: formatMoney(nw.change?.[g] ?? "0", currency, {
                signed: true,
              }),
            }))}
          />
        }
        table={
          <DataTable
            caption={text.netWorth.title}
            head={[
              { value: text.netWorth.date },
              ...nwGroups.map((g) => num(text.netWorthGroups[g])),
              num(text.netWorth.total),
            ]}
            rows={(nw.points ?? []).map((p) => [
              { value: p.date ? formatDate(p.date) : "" },
              ...nwGroups.map((g) => num(money(p.byGroup?.[g]))),
              num(money(p.total)),
            ])}
          />
        }
      />
    </>
  );
}

export function ReportsPage() {
  const [params, setParams] = useReportParams();
  const report = useReport(params);
  const categories = useCategories();
  const data = report.data;
  const errors = fieldErrors(report.error);
  const { range: rangeError, ...otherErrors } = errors;
  const otherMessages = Object.values(otherErrors);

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
        <RangePicker
          range={params.range}
          from={data?.from}
          to={data?.to}
          error={rangeError}
          onChange={(range) => setParams({ ...params, range })}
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
        // A refused range is already explained beside the picker.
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
      ) : data ? (
        <div
          className={`flex flex-col gap-6 transition-opacity motion-reduce:transition-none ${report.isPlaceholderData ? "opacity-60" : ""}`}
          aria-busy={report.isFetching}
        >
          <Sections
            report={data}
            nameOf={nameOf}
            filtered={hasFilters(params)}
          />
        </div>
      ) : null}
    </div>
  );
}
