import { PeerCaption } from "@/components/PeerCaption";
import { joinList } from "@/features/reports/peer-figures";
import { PeerPart, type PeerContext } from "@/features/reports/PeerPart";
import { spendingLook } from "@/features/reports/peer-looks";
import {
  BarList,
  BarRow,
  SeriesKey,
  TableToggle,
  Verdict,
} from "@/features/reports/PeerVisuals";
import { text } from "@/features/reports/text";
import type { ReportParams } from "@/features/reports/url-state";
import { formatMoney } from "@/lib/money";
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
 * Spending against average households like this one (CE): a bar per comparison group for yours
 * with the average as a tick, largest of yours first, each with its difference as a pill; the same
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
  // One scale for every group, so the rows read against each other.
  const scale = Math.max(
    1,
    ...rows.flatMap((r) => [Number(r.mine ?? 0), Number(r.average ?? 0)]),
  );
  return (
    <div className="flex flex-col gap-5">
      {comparedMine && comparedAverage && totalPercent != null && (
        <Verdict
          headline={t.verdict(
            Math.abs(totalPercent),
            totalPercent < 0,
            groupLabel(group),
          )}
          detail={t.verdictDetail(whole(comparedMine), whole(comparedAverage))}
        />
      )}
      <div className="flex flex-col gap-2">
        <SeriesKey group={text.peers.averageSeries} />
        <BarList label={t.label} columns={2}>
          {rows.map((row) => (
            <BarRow
              key={row.item}
              look={spendingLook(row.item)}
              name={itemName(row.item)}
              words={t.caveats[row.item ?? ""]}
              scale={scale}
              mine={{ value: Number(row.mine ?? 0), label: monthly(row.mine) }}
              typical={{
                value: Number(row.average ?? 0),
                label: monthly(row.average),
              }}
            />
          ))}
        </BarList>
      </div>
      {cents(spending.notComparedMine) > 0 && notCompared.length > 0 && (
        <p className="text-sm text-ink/70">
          {t.notCompared(
            whole(spending.notComparedMine),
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
    </div>
  );
}
