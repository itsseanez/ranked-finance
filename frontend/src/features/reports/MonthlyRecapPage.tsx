import { useParams } from "react-router";
import { categoryLook } from "@/components/category-icons";
import { IconTile } from "@/components/IconTile";
import { TagChip } from "@/components/TagChip";
import {
  monthlyRecapCsvUrl,
  useMonthlyRecap,
  type MonthlyRecap,
} from "@/features/reports/api";
import { categoryNames, nameIn } from "@/features/reports/category-names";
import { DataTable } from "@/features/reports/DataTable";
import { RecapNetWorthSection } from "@/features/reports/RecapNetWorthSection";
import { RecapPage } from "@/features/reports/RecapPage";
import { RecapRankSection } from "@/features/reports/RecapRankSection";
import { RecapSection } from "@/features/reports/RecapSection";
import { RecapSummarySection } from "@/features/reports/RecapSummarySection";
import { RecapTagsSection } from "@/features/reports/RecapTagsSection";
import { signedPercent, text } from "@/features/reports/text";
import { useReportScope } from "@/features/reports/useReportScope";
import { useCategories } from "@/lib/categories";
import { formatDate, formatMoney, formatMonth } from "@/lib/money";

type NameOf = (key: string | undefined) => string;

const AT = /^\d{4}-(0[1-9]|1[0-2])$/;

/** The calendar month before "2026-01": "2025-12". */
function monthBefore(month: string): string {
  const [year, number] = month.split("-").map(Number);
  // Months count from 0 here, so this is two back from the 1-based number.
  return new Date(Date.UTC(year, number - 2, 1)).toISOString().slice(0, 7);
}

function CategoryName({ id, nameOf }: { id?: string; nameOf: NameOf }) {
  return (
    <span className="flex items-center gap-2.5">
      <IconTile picture={categoryLook(id).picture} size="sm" />
      {nameOf(id)}
    </span>
  );
}

/** The month's five largest categories, and the five that moved most from their average. */
function Categories({
  recap,
  nameOf,
  currency,
  previousName,
}: {
  recap: MonthlyRecap;
  nameOf: NameOf;
  currency: string;
  previousName: string;
}) {
  const t = text.recaps.categories;
  const months = recap.averageMonths ?? 0;
  const money = (v: string | null | undefined, signed = false) =>
    v == null
      ? text.recaps.noValue
      : formatMoney(v, currency, { cents: true, signed });
  const top = recap.topCategories ?? [];
  const changes = recap.biggestChanges ?? [];
  return (
    <div className="grid gap-6 xl:grid-cols-2 print:grid-cols-1 print:gap-4">
      <RecapSection title={t.top}>
        {top.length === 0 ? (
          <p className="text-sm text-ink/70">{t.noSpending}</p>
        ) : (
          <DataTable
            caption={t.top}
            head={[
              { value: t.category },
              { value: t.amount, numeric: true },
              { value: previousName, numeric: true },
              { value: t.average(months), numeric: true },
            ]}
            rows={top.map((c) => [
              { value: <CategoryName id={c.key} nameOf={nameOf} /> },
              { value: money(c.amount), numeric: true },
              { value: money(c.previous), numeric: true },
              { value: money(c.monthlyAverage), numeric: true },
            ])}
          />
        )}
      </RecapSection>
      <RecapSection title={t.changes}>
        {changes.length === 0 ? (
          <p className="text-sm text-ink/70">
            {months < 2 ? t.tooFewMonths : t.noChanges}
          </p>
        ) : (
          <div className="flex flex-col gap-3">
            <DataTable
              caption={t.changes}
              head={[
                { value: t.category },
                { value: t.amount, numeric: true },
                { value: t.change, numeric: true },
                { value: t.percent, numeric: true },
              ]}
              rows={changes.map((c) => [
                { value: <CategoryName id={c.key} nameOf={nameOf} /> },
                { value: money(c.amount), numeric: true },
                { value: money(c.change, true), numeric: true },
                { value: signedPercent(c.percentChange), numeric: true },
              ])}
            />
            <p className="text-sm text-ink/70">
              {t.changesNote(text.recaps.summary.averageOf(months))}
            </p>
          </div>
        )}
      </RecapSection>
    </div>
  );
}

function LargestTransactions({
  rows,
  nameOf,
  currency,
}: {
  rows: NonNullable<MonthlyRecap["largestTransactions"]>;
  nameOf: NameOf;
  currency: string;
}) {
  const t = text.recaps.transactions;
  return (
    <RecapSection title={t.title}>
      {rows.length === 0 ? (
        <p className="text-sm text-ink/70">{t.empty}</p>
      ) : (
        <DataTable
          caption={t.title}
          head={[
            { value: t.name },
            { value: t.date },
            { value: t.category },
            { value: t.tags },
            { value: t.amount, numeric: true },
          ]}
          rows={rows.map((row) => [
            {
              value: (
                <span className="block max-w-64 truncate font-medium print:max-w-none print:whitespace-normal">
                  {row.merchant?.trim() || row.description?.trim() || ""}
                </span>
              ),
            },
            { value: row.date ? formatDate(row.date) : "" },
            {
              value: row.categoryKey
                ? nameOf(row.categoryKey)
                : nameOf("uncategorized"),
            },
            {
              value: (
                <span className="flex flex-wrap gap-1">
                  {(row.tags ?? []).map((tag) => (
                    <TagChip key={tag.id} tag={tag} link />
                  ))}
                </span>
              ),
            },
            {
              value: formatMoney(row.amount ?? "0", row.currency ?? currency, {
                signed: true,
              }),
              numeric: true,
            },
          ])}
        />
      )}
    </RecapSection>
  );
}

/** One complete month looked back on (`/reports/recaps/monthly/2026-11`). */
export function MonthlyRecapPage() {
  const { month = "" } = useParams();
  const scope = useReportScope();
  const query = useMonthlyRecap(month, scope.scope, scope.ready);
  const recap = query.data;
  const nameOf = nameIn(categoryNames(useCategories().data ?? []));
  const currency = recap?.currency ?? "USD";
  const path = (to: string) => scope.withScope(`/reports/recaps/monthly/${to}`);
  // The address can hold anything; only a real month is formatted.
  const period = AT.test(month) ? formatMonth(month) : month;
  const previousName = AT.test(month) ? formatMonth(monthBefore(month)) : "";
  return (
    <RecapPage
      scope={scope}
      period={period}
      covers={
        recap?.from && recap.to
          ? text.page.covers(formatDate(recap.from), formatDate(recap.to))
          : null
      }
      previous={
        recap?.previousMonth
          ? {
              to: path(recap.previousMonth),
              label: text.recaps.previous(formatMonth(recap.previousMonth)),
            }
          : null
      }
      next={
        recap?.nextMonth
          ? {
              to: path(recap.nextMonth),
              label: text.recaps.next(formatMonth(recap.nextMonth)),
            }
          : null
      }
      reportsPath={`/reports?period=month&at=${month}`}
      csvUrl={monthlyRecapCsvUrl(month, scope.scope)}
      query={{
        error: query.error,
        loaded: recap !== undefined,
        stale: query.isPlaceholderData,
      }}
    >
      {recap && (
        <>
          <RecapRankSection
            line={recap.rank ?? {}}
            to={recap.to ?? ""}
            householdNote={scope.showSwitch && scope.scope === "me"}
            currency={currency}
          />
          <RecapSummarySection
            summary={recap.summary ?? {}}
            previousName={previousName}
            currency={currency}
          />
          <RecapNetWorthSection netWorth={recap.netWorth} currency={currency} />
          <Categories
            recap={recap}
            nameOf={nameOf}
            currency={currency}
            previousName={previousName}
          />
          <LargestTransactions
            rows={recap.largestTransactions ?? []}
            nameOf={nameOf}
            currency={currency}
          />
          <RecapTagsSection
            title={text.recaps.tags.title}
            tags={recap.tags ?? []}
            currency={currency}
            withScope={scope.withScope}
          />
        </>
      )}
    </RecapPage>
  );
}
