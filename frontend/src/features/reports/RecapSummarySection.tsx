import type { MonthlyRecap } from "@/features/reports/api";
import { RecapSection } from "@/features/reports/RecapSection";
import { text } from "@/features/reports/text";
import { formatMoney } from "@/lib/money";

type Summary = NonNullable<MonthlyRecap["summary"]>;

/** "$200.00 less than October 2026": the direction in words, never color alone. */
function moneyChange(
  change: string | undefined,
  than: string,
  currency: string,
): string {
  const t = text.recaps.summary;
  const value = Number(change ?? 0);
  if (value === 0) return t.same(than);
  const amount = formatMoney((change ?? "0").replace(/^-/, ""), currency, {
    cents: true,
  });
  return value > 0 ? t.more(amount, than) : t.less(amount, than);
}

function rateChange(
  points: number | null | undefined,
  than: string,
): string | null {
  if (points == null) return null;
  return points === 0
    ? text.recaps.summary.same(than)
    : text.recaps.summary.points(points, than);
}

/**
 * Income, spending, saved, and the savings rate, each against the period before and, on a monthly
 * recap, the average month.
 */
export function RecapSummarySection({
  summary,
  previousName,
  currency,
}: {
  summary: Summary;
  /** What the period before is called: "October 2026", "2025", "the same days in 2025". */
  previousName: string;
  currency: string;
}) {
  const t = text.recaps.summary;
  const { previous, average } = summary;
  const compared = [
    ...(previous ? [{ than: previousName, by: previous }] : []),
    ...(average
      ? [{ than: t.averageOf(average.months ?? 0), by: average }]
      : []),
  ];
  const money = (v: string | undefined) =>
    formatMoney(v ?? "0", currency, { cents: true });
  const rate = summary.savingsRate;
  const invested = Number(summary.invested ?? 0);
  const tiles = [
    {
      label: t.income,
      value: money(summary.income),
      lines: compared.map((c) =>
        moneyChange(c.by.incomeChange, c.than, currency),
      ),
    },
    {
      label: t.spending,
      value: money(summary.spending),
      lines: compared.map((c) =>
        moneyChange(c.by.spendingChange, c.than, currency),
      ),
    },
    {
      label: t.saved,
      value: money(summary.saved),
      // More can be invested than was saved, when some came from cash.
      note:
        invested > 0
          ? (invested <= Number(summary.saved ?? 0)
              ? t.invested
              : t.investedMore)(money(summary.invested))
          : undefined,
      lines: compared.map((c) =>
        moneyChange(c.by.savedChange, c.than, currency),
      ),
    },
    {
      label: t.savingsRate,
      value: rate == null ? text.recaps.noValue : text.percent(rate),
      note: rate == null ? t.noIncome : undefined,
      lines: compared.map((c) => rateChange(c.by.savingsRateChange, c.than)),
    },
  ];
  return (
    <RecapSection title={t.title}>
      <dl className="grid gap-x-6 gap-y-5 sm:grid-cols-2 xl:grid-cols-4 print:grid-cols-2">
        {tiles.map(({ label, value, note, lines }) => (
          <div key={label} className="min-w-0">
            <dt className="text-sm text-ink/70">{label}</dt>
            <dd className="text-2xl font-semibold tabular-nums">{value}</dd>
            {note && <dd className="text-sm">{note}</dd>}
            {lines.map(
              (line, i) =>
                line && (
                  <dd key={i} className="text-sm text-ink/70">
                    {line}
                  </dd>
                ),
            )}
          </div>
        ))}
      </dl>
      {compared.length === 0 && (
        <p className="mt-4 text-sm text-ink/70">{t.noPrevious}</p>
      )}
    </RecapSection>
  );
}
