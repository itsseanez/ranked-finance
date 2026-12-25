import { PeerCaption } from "@/components/PeerCaption";
import { joinList } from "@/features/reports/peer-figures";
import { PeerPart, type PeerContext } from "@/features/reports/PeerPart";
import { spendingLook } from "@/features/reports/peer-looks";
import {
  BarList,
  StripRow,
  TableToggle,
  Verdict,
} from "@/features/reports/PeerVisuals";
import type { Period } from "@/features/reports/period";
import { text, type PeerPer } from "@/features/reports/text";
import type { ReportParams } from "@/features/reports/url-state";
import { formatMoney } from "@/lib/money";
import { figureStrip } from "@/lib/peer-strip";
import {
  groupLabel,
  surveyLabel,
  type PeersView,
  type SpendingView,
} from "@/lib/peers";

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
 * How much time the comparison covers, from the report's period: the survey's monthly figures
 * times 3 for a quarter, 12 for a year. A custom range (any length) stays monthly.
 */
function perOf(period: Period): { per: PeerPer; months: number } {
  if (period.kind === "period" && period.unit === "quarter")
    return { per: "quarter", months: 3 };
  if (period.kind === "period" && period.unit === "year")
    return { per: "year", months: 12 };
  return { per: "month", months: 1 };
}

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
 * Spending against average households like this one (CE): the shared strip per comparison group,
 * $0 to a little past the larger of yours and the average, largest of yours first; the same
 * figures in a table; the compared total; and what isn't compared, with its amount. It doesn't
 * follow the section's view, and filters collapse it; its amounts follow the period (per month,
 * quarter, or year).
 */
export function SpendingPeers({
  params,
  context,
  currency,
  nameOf,
  heading = t.heading,
  card,
}: {
  params: ReportParams;
  context?: PeerContext;
  currency: string;
  nameOf: (key: string | undefined) => string;
  /** The Spending tab's card names it; elsewhere the part's own heading. */
  heading?: string;
  card?: boolean;
}) {
  return (
    <PeerPart params={params} context={context} heading={heading} card={card}>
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
            period={params.period}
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
  period,
}: {
  spending: SpendingView;
  currency: string;
  nameOf: (key: string | undefined) => string;
  period: Period;
}) {
  const { per, months } = perOf(period);
  // The survey's monthly amount over the period, in whole cents so nothing drifts.
  const over = (v: string | undefined) =>
    v == null ? v : ((cents(v) * months) / 100).toFixed(2);
  // Whole dollars: the averages carry cents no one reads.
  const dollars = (v: string | undefined) => Math.round(Number(over(v) ?? 0));
  const whole = (v: string | undefined) =>
    formatMoney(String(dollars(v)), currency);
  const perPeriod = (v: string | undefined) => t.per(whole(v), per);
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
  const notCompared = spending.notComparedCategories ?? [];
  const group = spending.group ?? {};
  const comparedMine = spending.comparedMine;
  const comparedAverage = spending.comparedAverage;
  // The total's difference as a percent of the average, from the whole-dollar amounts shown.
  const totalPercent =
    comparedMine && comparedAverage && dollars(comparedAverage) > 0
      ? Math.round(
          ((dollars(comparedMine) - dollars(comparedAverage)) /
            dollars(comparedAverage)) *
            100,
        )
      : null;
  return (
    <div className="flex flex-col gap-5">
      {comparedMine && comparedAverage && totalPercent != null && (
        <Verdict
          headline={t.verdict(
            Math.abs(totalPercent),
            totalPercent < 0,
            groupLabel(group),
          )}
          detail={t.verdictDetail(
            perPeriod(comparedMine),
            perPeriod(comparedAverage),
          )}
        />
      )}
      <BarList label={t.label(per)} columns={2}>
        {rows.map((row) => (
          <StripRow
            key={row.item}
            look={spendingLook(row.item)}
            name={itemName(row.item)}
            words={t.caveats[row.item ?? ""]}
            strip={
              row.average != null
                ? figureStrip(
                    over(row.mine) ?? "0",
                    over(row.average) ?? "0",
                    "average",
                    (raw) =>
                      formatMoney(String(Math.round(Number(raw))), currency),
                  )
                : null
            }
            amount={perPeriod(row.mine)}
          />
        ))}
      </BarList>
      {cents(spending.notComparedMine) > 0 && notCompared.length > 0 && (
        <p className="text-sm text-ink/70">
          {t.notCompared(
            perPeriod(spending.notComparedMine),
            notComparedNames(notCompared, nameOf),
          )}
        </p>
      )}
      <div className="flex flex-col gap-0.5 text-xs text-ink/70">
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
      <TableToggle
        caption={t.label(per)}
        head={[
          { value: t.columns.group },
          { value: t.columns.yours(per), numeric: true },
          { value: t.columns.average(per), numeric: true },
          { value: t.columns.difference, numeric: true },
        ]}
        rows={rows.map((row) => [
          { value: itemName(row.item) },
          { value: perPeriod(row.mine), numeric: true },
          { value: perPeriod(row.average), numeric: true },
          { value: difference(row.mine, row.average), numeric: true },
        ])}
      />
    </div>
  );
}
