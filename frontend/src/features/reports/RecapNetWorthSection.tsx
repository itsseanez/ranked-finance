import type { MonthlyRecap } from "@/features/reports/api";
import { DataTable } from "@/features/reports/DataTable";
import {
  changeText,
  groupName,
  TOTAL,
} from "@/features/reports/net-worth-change";
import { RecapSection } from "@/features/reports/RecapSection";
import { text } from "@/features/reports/text";
import { formatDate, formatMoney } from "@/lib/money";

/** Net worth from the period's first balances to its last, in total and by account type. */
export function RecapNetWorthSection({
  netWorth,
  currency,
}: {
  netWorth: MonthlyRecap["netWorth"] | null;
  currency: string;
}) {
  const t = text.recaps.netWorth;
  if (!netWorth)
    return (
      <RecapSection title={t.title}>
        <p className="text-sm text-ink/70">{t.empty}</p>
      </RecapSection>
    );
  const money = (v: string | undefined) =>
    formatMoney(v ?? "0", currency, { cents: true });
  const change = netWorth.changeTotal ?? "0";
  const size = money(change.replace(/^-/, ""));
  const value = Number(change);
  const row = (
    key: string,
    start: string | undefined,
    end: string | undefined,
    by: string | undefined,
  ) => [
    { value: groupName(key) },
    { value: money(start), numeric: true },
    { value: money(end), numeric: true },
    { value: changeText(key, by ?? "0", currency), numeric: true },
  ];
  return (
    <RecapSection title={t.title}>
      <p className="text-2xl font-semibold tabular-nums">
        {value > 0 ? t.up(size) : value < 0 ? t.down(size) : t.same}
      </p>
      <p className="mb-4 text-[15px] text-ink/70 tabular-nums">
        {t.fromTo(money(netWorth.startTotal), money(netWorth.endTotal))}
      </p>
      <DataTable
        caption={t.title}
        head={[
          { value: t.type },
          {
            value: netWorth.startDate ? formatDate(netWorth.startDate) : "",
            numeric: true,
          },
          {
            value: netWorth.endDate ? formatDate(netWorth.endDate) : "",
            numeric: true,
          },
          { value: t.change, numeric: true },
        ]}
        rows={[
          ...(netWorth.groups ?? []).map((g) =>
            row(g.group ?? "", g.start, g.end, g.change),
          ),
          row(TOTAL, netWorth.startTotal, netWorth.endTotal, change),
        ]}
      />
    </RecapSection>
  );
}
