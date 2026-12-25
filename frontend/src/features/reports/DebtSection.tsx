import { PeerCaption } from "@/components/PeerCaption";
import { paymentsStrip } from "@/features/reports/compare-rows";
import { DataTable, type Cell } from "@/features/reports/DataTable";
import { PeerSectionCard } from "@/features/reports/PeerSectionCard";
import {
  formatRatio,
  joinList,
  showsMedian,
  trackPosition,
  wholeMoney,
} from "@/features/reports/peer-figures";
import {
  debtLooks,
  debtOrder,
  fallbackLook,
} from "@/features/reports/peer-looks";
import {
  BarList,
  PeerDonut,
  StripRow,
  TableToggle,
  TileStrip,
  Verdict,
} from "@/features/reports/PeerVisuals";
import type { SectionFrame } from "@/features/reports/SectionCard";
import { text } from "@/features/reports/text";
import { formatMoney } from "@/lib/money";
import { figureStrip, percentileStrip } from "@/lib/peer-strip";
import {
  groupLabel,
  sharePercent,
  standingText,
  usableShare,
  usePeers,
  type DebtsView,
  type GroupView,
  type PeerStandingView,
} from "@/lib/peers";
import { peersText } from "@/lib/peers-text";

type RatiosView = NonNullable<DebtsView["ratios"]>;

const t = text.debt;

/**
 * One debt type's peer sentence: who carries it and the typical balance, or "You don't carry one".
 * Without a total standing (no counted shared account) a zero is missing data, not "none", so the
 * row only describes the group.
 */
function debtWords(
  row: NonNullable<DebtsView["rows"]>[number],
  group: GroupView,
  currency: string,
  counted: boolean,
): string | null {
  const who = groupLabel(group);
  const share = usableShare(row.holderShare)
    ? sharePercent(row.holderShare)
    : null;
  if (counted && Number(row.mine ?? 0) === 0)
    return share != null ? t.none(share, who) : t.noneNoShare;
  if (share == null) return null;
  const carry = t.carry(share, who);
  return showsMedian(row.holderMedian)
    ? `${carry} · ${t.typical(formatMoney(row.holderMedian, currency))}`
    : carry;
}

/**
 * A debt type row's words beside its strip: who carries it (the strip has the typical balance).
 * Without a counted account it's the group's full sentence, since there's no strip.
 */
function shareWords(
  row: NonNullable<DebtsView["rows"]>[number],
  group: GroupView,
  currency: string,
  counted: boolean,
): string | null {
  if (!counted || row.holderMedian == null)
    return debtWords(row, group, currency, counted);
  const share = usableShare(row.holderShare)
    ? sharePercent(row.holderShare)
    : null;
  if (Number(row.mine ?? 0) === 0)
    return share != null ? t.none(share, groupLabel(group)) : t.noneNoShare;
  return share != null ? t.carry(share, groupLabel(group)) : null;
}

/**
 * The Debt section: each debt type today against households like this one (who carries it and the
 * typical balance among those who do), the total's standing, then debt-to-income and payments to
 * income once someone has entered income before tax. A table holds the same figures. In Canada it
 * shows the household's own amounts and 5C's one line.
 */
export function DebtSection({
  frame,
  currency = "USD",
}: {
  frame?: SectionFrame;
  currency?: string;
}) {
  const peers = usePeers();
  const data = peers.data;
  const debts = data?.debts;
  const group = data?.usOnly ? undefined : debts?.group;
  const rows = debts?.rows ?? [];
  const money = (amount: string | undefined) =>
    formatMoney(amount ?? "0", currency);
  const name = (item: string | undefined) => t.items[item ?? ""] ?? item ?? "";

  const head: Cell[] = group
    ? [
        { value: t.columns.type },
        { value: text.peers.yours, numeric: true },
        { value: t.columns.share, numeric: true },
        { value: t.columns.typical, numeric: true },
        { value: t.columns.compared },
      ]
    : [{ value: t.columns.type }, { value: text.peers.amount, numeric: true }];
  const tableRows: Cell[][] = [
    ...rows.map((row) =>
      group
        ? [
            { value: name(row.item) },
            { value: money(row.mine), numeric: true },
            {
              value: usableShare(row.holderShare)
                ? `${sharePercent(row.holderShare)}%`
                : "–",
              numeric: true,
            },
            {
              value: showsMedian(row.holderMedian)
                ? money(row.holderMedian)
                : "–",
              numeric: true,
            },
            {
              value:
                debtWords(row, group, currency, !!debts?.totalStanding) ?? "",
            },
          ]
        : [
            { value: name(row.item) },
            { value: money(row.mine), numeric: true },
          ],
    ),
    group
      ? [
          { value: t.total },
          { value: money(debts?.total), numeric: true },
          { value: "", numeric: true },
          { value: "", numeric: true },
          {
            value: debts?.totalStanding
              ? standingText(debts.totalStanding, "debt", group)
              : "",
          },
        ]
      : [{ value: t.total }, { value: money(debts?.total), numeric: true }],
    ...(group && debts?.ratios ? ratioTableRows(debts.ratios, group) : []),
  ];

  const counted = !!debts?.totalStanding;
  const whole = (raw: string) => wholeMoney(raw, currency);
  const ordered = debtOrder
    .map((key) => rows.find((r) => r.item === key))
    .filter((r): r is NonNullable<typeof r> => r != null)
    .concat(rows.filter((r) => !debtOrder.includes(r.item ?? "")));
  return (
    <PeerSectionCard title={t.title} frame={frame}>
      {peers.isPending ? (
        <p className="text-sm text-ink/70">{text.compare.loading}</p>
      ) : !data || !debts ? (
        <p role="alert" className="text-sm text-warn">
          {text.compare.loadFailed}
        </p>
      ) : (
        <div className="flex flex-col gap-6">
          {data.usOnly && (
            <p className="text-[15px] text-ink/70">{peersText.usOnly}</p>
          )}
          {/* In Canada nothing compares, so the table alone lists the amounts. */}
          {group && (
            <>
              {debts.totalStanding && (
                <Verdict
                  headline={debtVerdict(debts.totalStanding, groupLabel(group))}
                  detail={t.verdictDetail(
                    wholeMoney(debts.total, currency),
                    standingText(debts.totalStanding, "debt", group),
                  )}
                />
              )}
              {debts.totalStanding && (
                <TileStrip
                  strip={percentileStrip(
                    trackPosition(debts.totalStanding),
                    { ...debts.totalStanding, mine: debts.total ?? "0" },
                    whole,
                  )}
                  className="w-full max-w-xl"
                />
              )}
              {counted && (
                <PeerDonut
                  label={t.donutLabel}
                  totalLabel={t.donutTotal}
                  total={wholeMoney(debts.total, currency)}
                  slices={ordered.map((r) => ({
                    key: r.item ?? "",
                    name: name(r.item),
                    value: Number(r.mine ?? 0),
                    amount: wholeMoney(r.mine, currency),
                    color: (debtLooks[r.item ?? ""] ?? fallbackLook).background,
                  }))}
                />
              )}
              <BarList>
                {ordered.map((row) => (
                  <StripRow
                    key={row.item}
                    look={debtLooks[row.item ?? ""] ?? fallbackLook}
                    name={name(row.item)}
                    // Holder medians have no spread: a $0-to-max strip with the median's tick.
                    strip={
                      counted && row.holderMedian != null
                        ? figureStrip(
                            row.mine ?? "0",
                            row.holderMedian,
                            "medianHolders",
                            whole,
                          )
                        : null
                    }
                    amount={wholeMoney(row.mine, currency)}
                    // Who carries it, in words. Without a counted account a zero is missing data:
                    // the row says only what the group does.
                    words={shareWords(row, group, currency, counted)}
                  />
                ))}
              </BarList>
            </>
          )}
          {group && debts.ratios && (
            <Ratios ratios={debts.ratios} group={group} />
          )}
          {group && (
            <div className="flex flex-wrap gap-x-3 gap-y-1 text-xs text-ink/70">
              <p>{t.cardNote}</p>
              <PeerCaption kind="today" group={group} className="" />
            </div>
          )}
          {group ? (
            <TableToggle
              caption={t.tableCaption}
              head={head}
              rows={tableRows}
            />
          ) : (
            <DataTable caption={t.tableCaption} head={head} rows={tableRows} />
          )}
        </div>
      )}
    </PeerSectionCard>
  );
}

/** The card's verdict from where the total stands: more, less, or about as much as most. */
function debtVerdict(s: PeerStandingView, group: string): string {
  if (s.kind === "none") return t.verdictNone;
  const p = trackPosition(s);
  return p > 55
    ? t.verdictMore(group)
    : p < 45
      ? t.verdictLess(group)
      : t.verdictSame(group);
}

/** The ratio rows in the Debt table: debt-to-income, payments to income, and over 40%. */
function ratioTableRows(ratios: RatiosView, group: GroupView): Cell[][] {
  const rows: Cell[][] = [];
  const blank = { value: "", numeric: true };
  if (ratios.debtToIncomePercent)
    rows.push([
      { value: t.debtToIncome },
      { value: formatRatio(ratios.debtToIncomePercent), numeric: true },
      blank,
      blank,
      {
        value: ratios.debtToIncome
          ? standingText(ratios.debtToIncome, "ratio", group)
          : "",
      },
    ]);
  if (ratios.paymentToIncomePercent)
    rows.push([
      { value: t.payments },
      { value: formatRatio(ratios.paymentToIncomePercent), numeric: true },
      blank,
      blank,
      {
        value: ratios.paymentToIncome
          ? standingText(ratios.paymentToIncome, "ratio", group)
          : "",
      },
    ]);
  if (ratios.over40 != null)
    rows.push([
      { value: t.over40 },
      { value: ratios.over40 ? t.yes : t.no, numeric: true },
      {
        value: usableShare(ratios.over40Share)
          ? `${sharePercent(ratios.over40Share)}%`
          : "–",
        numeric: true,
      },
      blank,
      { value: "" },
    ]);
  return rows;
}

/** "Based on Alex's income; Sam hasn't added theirs." */
function basedOn(ratios: RatiosView): string | null {
  const included = ratios.includedNames ?? [];
  if (included.length === 0) return null;
  const missing = ratios.missingNames ?? [];
  return t.basedOn(
    joinList(included.map(t.possessive)),
    missing.length > 0 ? joinList(missing) : null,
    missing.length,
  );
}

/** Debt-to-income, payments to income, and the over-40% line, against income before tax. */
function Ratios({ ratios, group }: { ratios: RatiosView; group: GroupView }) {
  const who = groupLabel(group);
  const over40Share = usableShare(ratios.over40Share)
    ? sharePercent(ratios.over40Share)
    : null;
  const over40 =
    ratios.over40 == null
      ? null
      : over40Share != null
        ? ratios.over40
          ? t.over40Yes(over40Share, who)
          : t.over40No(over40Share, who)
        : ratios.over40
          ? t.over40YesNoShare
          : t.over40NoNoShare;
  const based = basedOn(ratios);
  return (
    <div className="flex flex-col gap-3">
      <h3 className="text-[15px] font-semibold">{t.ratiosHeading}</h3>
      <div className="grid gap-px overflow-hidden rounded-xl border border-line bg-line sm:grid-cols-2">
        {ratios.debtToIncomePercent && (
          <div className="flex flex-col gap-2 bg-card p-4 sm:p-5">
            <span className="text-sm font-medium text-ink/70">
              {t.debtToIncome}
            </span>
            <span className="text-[1.75rem] leading-tight font-semibold tracking-tight tabular-nums">
              {formatRatio(ratios.debtToIncomePercent)}
            </span>
            {ratios.debtToIncome && (
              <TileStrip
                strip={percentileStrip(
                  trackPosition(ratios.debtToIncome),
                  {
                    ...ratios.debtToIncome,
                    mine: ratios.debtToIncomePercent,
                  },
                  formatRatio,
                )}
              />
            )}
            {ratios.debtToIncome && (
              <span className="text-sm text-ink/80">
                {standingText(ratios.debtToIncome, "ratio", group)}
              </span>
            )}
          </div>
        )}
        {ratios.paymentToIncomePercent && (
          <div className="flex flex-col gap-2 bg-card p-4 sm:p-5">
            <span className="text-sm font-medium text-ink/70">
              {t.payments}
            </span>
            <span className="text-[1.75rem] leading-tight font-semibold tracking-tight tabular-nums">
              {formatRatio(ratios.paymentToIncomePercent)}
            </span>
            {ratios.paymentToIncome && (
              <TileStrip
                strip={paymentsStrip(
                  percentileStrip(
                    trackPosition(ratios.paymentToIncome),
                    {
                      ...ratios.paymentToIncome,
                      mine: ratios.paymentToIncomePercent,
                    },
                    formatRatio,
                  ),
                  ratios.over40Position,
                )}
              />
            )}
            {ratios.paymentToIncome && (
              <span className="text-sm text-ink/80">
                {standingText(ratios.paymentToIncome, "ratio", group)}
              </span>
            )}
            {over40 && <span className="text-sm text-ink/70">{over40}</span>}
          </div>
        )}
      </div>
      <p className="text-xs text-ink/70">
        {[ratios.paymentToIncomePercent ? t.paymentsNote : null, based]
          .filter(Boolean)
          .join(" ")}
      </p>
    </div>
  );
}
