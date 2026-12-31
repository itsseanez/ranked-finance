import {
  incomeText,
  RANGE_END,
  RANGE_START,
  rangePosition,
} from "@/features/plan/income-text";
import { formatMoney } from "@/lib/money";

const t = incomeText.range;

/**
 * How far a payer's paydays spread: a rail with the range shaded, a dot at the steady amount the
 * plan would count on, and a tick at the average. The key under it names each mark with its amount,
 * so nothing rests on color or position alone, and screen readers hear just the key.
 */
export function PayRange({
  low,
  steady,
  average,
  high,
  currency,
}: {
  low: string;
  steady: string;
  average: string;
  high: string;
  currency: string;
}) {
  const money = (v: string) => formatMoney(v, currency);
  const at = (amount: string) => `${rangePosition(amount, low, high)}%`;
  const key = [
    { label: t.low, value: low },
    {
      label: t.steady,
      value: steady,
      mark: "size-2.5 rounded-full bg-accent-line",
    },
    {
      label: t.average,
      value: average,
      mark: "h-3 w-0.5 rounded-full bg-ink/60",
    },
    { label: t.high, value: high },
  ];
  return (
    <div className="max-w-2xl">
      <div aria-hidden className="relative h-5">
        <span className="absolute inset-x-0 top-1/2 h-1 -translate-y-1/2 rounded-full bg-accent-track" />
        <span
          className="absolute top-1/2 h-2 -translate-y-1/2 rounded-full bg-ink/25"
          style={{
            left: `${RANGE_START}%`,
            width: `${RANGE_END - RANGE_START}%`,
          }}
        />
        <span
          className="absolute top-1/2 h-4 w-0.5 -translate-1/2 rounded-full bg-ink/60"
          style={{ left: at(average) }}
        />
        <span
          className="absolute top-1/2 size-4 -translate-1/2 rounded-full border-[3px] border-card bg-accent-line ring-1 ring-accent-line"
          style={{ left: at(steady) }}
        />
      </div>
      <dl className="mt-2 grid grid-cols-2 gap-x-4 gap-y-2 text-xs @min-[26rem]:grid-cols-4">
        {key.map(({ label, value, mark }) => (
          <div key={label} className="min-w-0">
            <dt className="flex items-center gap-1.5 text-ink/70">
              {mark && <span aria-hidden className={`shrink-0 ${mark}`} />}
              {label}
            </dt>
            <dd className="mt-0.5 text-[13px] font-semibold tabular-nums">
              {money(value)}
            </dd>
          </div>
        ))}
      </dl>
    </div>
  );
}
