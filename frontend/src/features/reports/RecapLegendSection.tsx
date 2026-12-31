import type { YearlyRecap } from "@/features/reports/api";
import { DataTable } from "@/features/reports/DataTable";
import { RecapSection } from "@/features/reports/RecapSection";
import { text } from "@/features/reports/text";
import { formatDate, formatMoney } from "@/lib/money";

type Legend = NonNullable<YearlyRecap["legend"]>;
type Point = NonNullable<Legend["start"]>;

const yearsFormatter = new Intl.NumberFormat(undefined, {
  maximumFractionDigits: 1,
});

/** One date's years saved as a bar out of Legend's; past the target it is simply full. */
function YearsBar({ point, target }: { point: Point; target: number }) {
  const t = text.recaps.legend;
  const years = point.yearsCovered;
  const width =
    years == null || target <= 0
      ? 0
      : Math.min(100, Math.max(0, (Number(years) / target) * 100));
  return (
    <li className="flex flex-col gap-1.5">
      <div className="flex justify-between gap-3 text-sm">
        <span>{point.date ? formatDate(point.date) : ""}</span>
        <span className="font-medium tabular-nums">
          {years == null
            ? t.unknown
            : t.years(yearsFormatter.format(Number(years)))}
        </span>
      </div>
      <div aria-hidden className="h-2.5 rounded-full bg-accent-track">
        <div
          className="h-full rounded-full bg-accent-line"
          style={{ width: `${width}%` }}
        />
      </div>
    </li>
  );
}

/**
 * How many years of expenses the household had saved at the start and end of the year, against what
 * Legend asks for. The server works both out with the rank rule's own formula, for that date.
 */
export function RecapLegendSection({
  legend,
  householdNote,
  currency,
}: {
  legend: Legend | null | undefined;
  /** Show the note saying Legend progress is the whole household's (multi-person Just me view). */
  householdNote: boolean;
  currency: string;
}) {
  const t = text.recaps.legend;
  const points = [legend?.start, legend?.end].filter((p): p is Point => !!p);
  const target = legend?.targetYears ?? 0;
  const now = legend?.end?.yearsCovered;
  const change = legend?.yearsChange;
  const money = (v: string | null | undefined) =>
    v == null ? text.recaps.noValue : formatMoney(v, currency, { cents: true });
  const changed = () => {
    if (change == null) return null;
    const by = yearsFormatter.format(Math.abs(Number(change)));
    if (by === yearsFormatter.format(0)) return t.same;
    return Number(change) > 0 ? t.gained(by) : t.lost(by);
  };
  const known = points.some((p) => p.yearsCovered != null);
  return (
    <RecapSection title={t.title}>
      <div className="flex flex-col gap-4">
        {!known ? (
          <p className="text-[15px] text-ink/70">{t.missing}</p>
        ) : (
          <>
            {now != null && (
              <div>
                <p className="text-2xl font-semibold tabular-nums">
                  {t.headline(yearsFormatter.format(Number(now)), target)}
                </p>
                {change != null && (
                  <p className="text-[15px] text-ink/70">{changed()}</p>
                )}
              </div>
            )}
            <ul aria-label={t.bars(target)} className="flex flex-col gap-3">
              {points.map((point, i) => (
                <YearsBar key={i} point={point} target={target} />
              ))}
            </ul>
          </>
        )}
        {points.length > 0 && (
          <DataTable
            caption={t.title}
            head={[
              { value: t.date },
              { value: t.savings, numeric: true },
              { value: t.yearlySpending, numeric: true },
              { value: t.covered, numeric: true },
            ]}
            rows={points.map((p) => [
              { value: p.date ? formatDate(p.date) : "" },
              { value: money(p.assets), numeric: true },
              { value: money(p.yearlySpending), numeric: true },
              {
                value:
                  p.yearsCovered == null
                    ? text.recaps.noValue
                    : yearsFormatter.format(Number(p.yearsCovered)),
                numeric: true,
              },
            ])}
          />
        )}
        {householdNote && <p className="text-sm text-ink/70">{t.household}</p>}
      </div>
    </RecapSection>
  );
}
