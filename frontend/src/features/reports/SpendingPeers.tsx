import { PeerCaption } from "@/components/PeerCaption";
import { DataTable } from "@/features/reports/DataTable";
import { joinList } from "@/features/reports/peer-figures";
import { PeerPart, type PeerContext } from "@/features/reports/PeerPart";
import { text } from "@/features/reports/text";
import type { ReportParams } from "@/features/reports/url-state";
import { formatMoney } from "@/lib/money";
import { surveyLabel, type PeersView, type SpendingView } from "@/lib/peers";

const t = text.spendingPeers;

/** A comparison group's name; a key the app doesn't know yet reads as words rather than a crash. */
const itemName = (item: string | undefined): string =>
  t.items[item ?? ""] ??
  (item ?? "").replace(/_/g, " ").replace(/^./, (c) => c.toUpperCase());

/** A category's name inside a sentence: "Car payment" → "car payment", but "HOA dues" stays. */
const inSentence = (name: string) =>
  /^.[a-z]/.test(name) ? name.replace(/^./, (c) => c.toLowerCase()) : name;

const cents = (v: string | undefined) => Math.round(Number(v ?? 0) * 100);

/**
 * The not-compared categories for the sentence: up to three names, largest first (the server's
 * order), then "others" when there are more.
 */
function notComparedNames(
  keys: string[],
  nameOf: (key: string) => string,
): string {
  const names = keys.slice(0, 3).map((k) => inSentence(nameOf(k)));
  return joinList(keys.length > 3 ? [...names, t.others] : names);
}

/**
 * Spending against average households like this one (CE): a pair of bars per comparison group,
 * yours and the average, largest of yours first, each with its difference in words; the same
 * figures in a table; the compared total; and what isn't compared, with its amount. It doesn't
 * follow the section's view, period, or filters (they collapse it).
 */
export function SpendingPeers({
  params,
  context,
  currency,
  nameOf,
}: {
  params: ReportParams;
  context?: PeerContext;
  currency: string;
  nameOf: (key: string | undefined) => string;
}) {
  return (
    <PeerPart params={params} context={context} heading={t.heading}>
      {(peers: PeersView) => {
        // Dollar comparisons need a U.S. dollar home currency; with no CE edition there's no
        // survey to name. Both leave the part out.
        const hasCe = (peers.sources ?? []).some((s) => s.source === "CE");
        if (currency !== "USD" || !hasCe) return null;
        if (!peers.spending)
          return (
            <p className="text-sm text-ink/70">{text.compare.fewMonths}</p>
          );
        return (
          <Comparison
            spending={peers.spending}
            currency={currency}
            nameOf={nameOf}
          />
        );
      }}
    </PeerPart>
  );
}

function Comparison({
  spending,
  currency,
  nameOf,
}: {
  spending: SpendingView;
  currency: string;
  nameOf: (key: string | undefined) => string;
}) {
  // Whole dollars: the averages carry cents no one reads.
  const dollars = (v: string | undefined) => Math.round(Number(v ?? 0));
  const whole = (v: string | undefined) =>
    formatMoney(String(dollars(v)), currency);
  const monthly = (v: string | undefined) => t.perMonth(whole(v));
  // The gap between the two amounts as shown, so "$X more" always matches what's on screen.
  const difference = (
    mine: string | undefined,
    average: string | undefined,
  ) => {
    const diff = dollars(mine) - dollars(average);
    if (diff === 0) return t.same;
    const amount = formatMoney(String(Math.abs(diff)), currency);
    return diff > 0 ? t.more(amount) : t.less(amount);
  };
  const rows = spending.rows ?? [];
  const largest = Math.max(
    1,
    ...rows.flatMap((r) => [cents(r.mine), cents(r.average)]),
  );
  const width = (v: string | undefined) =>
    `${Math.max((cents(v) / largest) * 100, 1)}%`;
  const notCompared = spending.notComparedCategories ?? [];
  const group = spending.group ?? {};
  return (
    <div className="flex flex-col gap-5">
      <ul aria-label={t.label} className="flex flex-col gap-4">
        {rows.map((row) => {
          const caveat = t.caveats[row.item ?? ""];
          return (
            <li key={row.item} className="flex flex-col gap-1.5">
              <div className="flex items-baseline justify-between gap-3 text-sm">
                <span className="font-medium">{itemName(row.item)}</span>
                <span className="shrink-0 whitespace-nowrap tabular-nums">
                  {difference(row.mine, row.average)}
                </span>
              </div>
              {caveat && <p className="text-xs text-ink/70">{caveat}</p>}
              <div className="grid grid-cols-[4rem_1fr_auto] items-center gap-x-3 gap-y-1 text-sm">
                <span className="text-ink/70">{t.you}</span>
                <span aria-hidden className="h-2.5 rounded-full bg-ink/[0.04]">
                  <span
                    className="block h-full rounded-full bg-accent"
                    style={{ width: width(row.mine) }}
                  />
                </span>
                <span className="text-right whitespace-nowrap tabular-nums">
                  {monthly(row.mine)}
                </span>
                <span className="text-ink/70">{t.average}</span>
                <span aria-hidden className="h-2.5 rounded-full bg-ink/[0.04]">
                  <span
                    className="block h-full rounded-full bg-ink/35"
                    style={{ width: width(row.average) }}
                  />
                </span>
                <span className="text-right whitespace-nowrap tabular-nums">
                  {monthly(row.average)}
                </span>
              </div>
            </li>
          );
        })}
      </ul>
      {rows.length > 0 && <p className="text-sm text-ink/70">{t.key}</p>}
      <DataTable
        caption={t.label}
        head={[
          { value: t.columns.group },
          { value: t.columns.yours, numeric: true },
          { value: t.columns.average, numeric: true },
          { value: t.columns.difference, numeric: true },
        ]}
        rows={rows.map((row) => [
          { value: itemName(row.item) },
          { value: monthly(row.mine), numeric: true },
          { value: monthly(row.average), numeric: true },
          { value: difference(row.mine, row.average), numeric: true },
        ])}
      />
      <div className="space-y-1 text-sm">
        {spending.comparedMine && spending.comparedAverage && (
          <p className="font-medium">
            {t.compared(
              whole(spending.comparedMine),
              whole(spending.comparedAverage),
            )}
          </p>
        )}
        {cents(spending.notComparedMine) > 0 && notCompared.length > 0 && (
          <p className="text-ink/70">
            {t.notCompared(
              whole(spending.notComparedMine),
              notComparedNames(notCompared, nameOf),
            )}
          </p>
        )}
      </div>
      <div className="space-y-1 text-xs text-ink/70">
        <PeerCaption
          kind="flows"
          group={group}
          monthsUsed={spending.monthsUsed}
          className=""
        />
        <p>
          {text.peerPart.source(
            surveyLabel(spending.source, spending.surveyYear),
          )}
        </p>
      </div>
    </div>
  );
}
