import { PeerCaption } from "@/components/PeerCaption";
import { DataTable, type Cell } from "@/features/reports/DataTable";
import { PeerSectionCard } from "@/features/reports/PeerSectionCard";
import {
  formatRatio,
  joinList,
  showsMedian,
} from "@/features/reports/peer-figures";
import type { SectionFrame } from "@/features/reports/SectionCard";
import { text } from "@/features/reports/text";
import { formatMoney } from "@/lib/money";
import {
  groupLabel,
  sharePercent,
  standingText,
  usableShare,
  usePeers,
  type DebtsView,
  type GroupView,
} from "@/lib/peers";
import { peersText } from "@/lib/peers-text";

type RatiosView = NonNullable<DebtsView["ratios"]>;

const t = text.debt;

const rowClass =
  "grid gap-x-4 gap-y-0.5 py-3 text-[15px] sm:grid-cols-[11rem_7rem_1fr] sm:items-baseline";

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
            { value: "" },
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

  return (
    <PeerSectionCard title={t.title} frame={frame}>
      {peers.isPending ? (
        <p className="text-sm text-ink/70">{text.compare.loading}</p>
      ) : !data || !debts ? (
        <p role="alert" className="text-sm text-warn">
          {text.compare.loadFailed}
        </p>
      ) : (
        <div className="flex flex-col gap-5">
          {data.usOnly && (
            <p className="text-[15px] text-ink/70">{peersText.usOnly}</p>
          )}
          {/* In Canada nothing compares, so the table alone lists the amounts. */}
          {group && (
            <ul className="flex flex-col divide-y divide-line">
              {rows.map((row) => {
                const words = group
                  ? debtWords(row, group, currency, !!debts.totalStanding)
                  : null;
                return (
                  <li key={row.item} className={rowClass}>
                    <span className="font-medium">{name(row.item)}</span>
                    <span className="tabular-nums sm:text-right">
                      {money(row.mine)}
                    </span>
                    {words && <span className="text-ink/70">{words}</span>}
                  </li>
                );
              })}
              <li className={rowClass}>
                <span className="font-semibold">{t.total}</span>
                <span className="font-semibold tabular-nums sm:text-right">
                  {money(debts.total)}
                </span>
                {group && debts.totalStanding && (
                  <span>
                    {standingText(debts.totalStanding, "debt", group)}
                  </span>
                )}
              </li>
            </ul>
          )}
          {group && debts.ratios && (
            <Ratios ratios={debts.ratios} group={group} />
          )}
          {group && (
            <div className="space-y-1 text-sm text-ink/70">
              <p>{t.cardNote}</p>
              <PeerCaption kind="today" group={group} className="" />
            </div>
          )}
          <DataTable caption={t.tableCaption} head={head} rows={tableRows} />
        </div>
      )}
    </PeerSectionCard>
  );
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
    <div className="flex flex-col gap-1">
      <h3 className="text-[15px] font-semibold">{t.ratiosHeading}</h3>
      <ul className="flex flex-col divide-y divide-line">
        {ratios.debtToIncomePercent && (
          <li className={rowClass}>
            <span className="font-medium">{t.debtToIncome}</span>
            <span className="tabular-nums sm:text-right">
              {formatRatio(ratios.debtToIncomePercent)}
            </span>
            {ratios.debtToIncome && (
              <span>{standingText(ratios.debtToIncome, "ratio", group)}</span>
            )}
          </li>
        )}
        {ratios.paymentToIncomePercent && (
          <li className={rowClass}>
            <span className="font-medium">{t.payments}</span>
            <span className="tabular-nums sm:text-right">
              {formatRatio(ratios.paymentToIncomePercent)}
            </span>
            <span className="flex flex-col gap-0.5">
              {ratios.paymentToIncome && (
                <span>
                  {standingText(ratios.paymentToIncome, "ratio", group)}
                </span>
              )}
              {over40 && <span className="text-ink/70">{over40}</span>}
              <span className="text-sm text-ink/70">{t.paymentsNote}</span>
            </span>
          </li>
        )}
      </ul>
      {based && <p className="text-sm text-ink/70">{based}</p>}
    </div>
  );
}
