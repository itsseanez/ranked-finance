import { PeerCaption } from "@/components/PeerCaption";
import { DataTable, type Cell } from "@/features/reports/DataTable";
import { PeerSectionCard } from "@/features/reports/PeerSectionCard";
import {
  joinList,
  showsMedian,
  wholeMoney,
} from "@/features/reports/peer-figures";
import {
  assetLooks,
  assetOrder,
  fallbackLook,
  homeLook,
} from "@/features/reports/peer-looks";
import {
  BarList,
  BarRow,
  PeerDonut,
  SeriesKey,
  TableToggle,
  Verdict,
} from "@/features/reports/PeerVisuals";
import type { SectionFrame } from "@/features/reports/SectionCard";
import { text } from "@/features/reports/text";
import { formatMoney } from "@/lib/money";
import {
  groupLabel,
  sharePercent,
  standingText,
  usableShare,
  usePeers,
} from "@/lib/peers";
import { peersText } from "@/lib/peers-text";

const t = text.assets;

/**
 * The Savings & assets section: cash, retirement, investments, and home equity today, each placed
 * on 5C's track against households like this one (home equity among owners, and said so), then
 * whether the household owns its home and the kinds of accounts not compared. A table holds the
 * same figures. In Canada it shows the household's own amounts and 5C's one line.
 */
export function AssetsSection({
  frame,
  currency = "USD",
}: {
  frame?: SectionFrame;
  currency?: string;
}) {
  const peers = usePeers();
  const data = peers.data;
  const assets = data?.assets;
  const group = data?.usOnly ? undefined : assets?.group;
  const rows = assets?.rows ?? [];
  const money = (amount: string | undefined) =>
    formatMoney(amount ?? "0", currency);
  const name = (item: string | undefined) => t.items[item ?? ""] ?? item ?? "";
  const who = group ? groupLabel(group) : "";
  // "Not compared" explains a comparison, so it shows only where the rows compare.
  const notCompared = group
    ? (assets?.notComparedKinds ?? []).map((k) => t.kinds[k] ?? k)
    : [];
  const ownedShare =
    group && usableShare(assets?.homeOwnershipShare)
      ? sharePercent(assets.homeOwnershipShare)
      : null;
  const ownShare = ownedShare != null ? t.ownShare(ownedShare, who) : null;
  // The server leaves every standing out when no shared account counts, and cash always has
  // cut points where the group does, so a standing on any row means the household's zeros are real.
  const counted = rows.some((r) => r.standing != null);
  // The rows the survey compares.
  const compared = counted ? rows.filter((r) => r.standing != null) : [];
  const totalMine = rows.reduce((sum, r) => sum + Number(r.mine ?? 0), 0);
  // One scale for the card's bars, so the rows can be read against each other.
  const scale = Math.max(
    1,
    ...compared.flatMap((r) => [
      Number(r.mine ?? 0),
      Number(r.standing?.median ?? 0),
    ]),
  );
  const ordered = assetOrder
    .map((key) => rows.find((r) => r.item === key))
    .filter((r): r is NonNullable<typeof r> => r != null)
    .concat(rows.filter((r) => !assetOrder.includes(r.item ?? "")));
  const ownsHome =
    group && assets?.ownsHome != null
      ? assets.ownsHome
        ? t.youOwn
        : t.youDontOwn
      : null;
  const ownLine = ownsHome != null || ownShare != null;

  const head: Cell[] = group
    ? [
        { value: t.columns.row },
        { value: text.peers.yours, numeric: true },
        { value: t.columns.standing },
        { value: text.peers.median, numeric: true },
      ]
    : [{ value: t.columns.row }, { value: text.peers.amount, numeric: true }];
  const tableRows: Cell[][] = rows.map((row) => {
    const label = row.ownersOnly
      ? `${name(row.item)} ${t.owners}`
      : name(row.item);
    if (!group)
      return [{ value: label }, { value: money(row.mine), numeric: true }];
    return [
      { value: label },
      { value: money(row.mine), numeric: true },
      {
        value: row.standing ? standingText(row.standing, "assets", group) : "–",
      },
      {
        value: showsMedian(row.standing?.median)
          ? money(row.standing.median)
          : "–",
        numeric: true,
      },
    ];
  });

  if (group && ownLine)
    tableRows.push([
      { value: t.ownHome },
      {
        value: ownsHome ?? "–",
        numeric: true,
      },
      { value: ownShare ?? "–" },
      { value: "", numeric: true },
    ]);

  return (
    <PeerSectionCard title={t.title} frame={frame}>
      {peers.isPending ? (
        <p className="text-sm text-ink/70">{text.compare.loading}</p>
      ) : !data || !assets ? (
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
              {/* No cut points for total savings, so the headline is the total alone: a count
                  of rows "above typical" would count every $0 median as a win. */}
              {counted && (
                <Verdict
                  headline={t.verdictDetail(
                    wholeMoney(String(totalMine), currency),
                  )}
                />
              )}
              {counted && (
                <PeerDonut
                  label={t.donutLabel}
                  totalLabel={t.donutTotal}
                  total={wholeMoney(String(totalMine), currency)}
                  slices={ordered.map((r) => ({
                    key: r.item ?? "",
                    name: name(r.item),
                    value: Number(r.mine ?? 0),
                    amount: wholeMoney(r.mine, currency),
                    color: (assetLooks[r.item ?? ""] ?? fallbackLook)
                      .background,
                  }))}
                />
              )}
              <div className="flex flex-col gap-2">
                {counted && <SeriesKey group={text.peers.typicalSeries} />}
                <BarList>
                  {ordered.map((row) => {
                    // Bars once a shared account counts and the survey has a figure; a $0 median
                    // is a real figure (more than half hold none) and draws an empty gray bar.
                    const bars = counted && row.standing != null;
                    return (
                      <BarRow
                        key={row.item}
                        look={assetLooks[row.item ?? ""] ?? fallbackLook}
                        name={name(row.item)}
                        note={row.ownersOnly ? t.owners : undefined}
                        scale={scale}
                        mine={
                          bars
                            ? {
                                value: Number(row.mine ?? 0),
                                label: wholeMoney(row.mine, currency),
                              }
                            : undefined
                        }
                        typical={
                          bars
                            ? {
                                value: Number(row.standing?.median ?? 0),
                                label: wholeMoney(
                                  row.standing?.median,
                                  currency,
                                ),
                              }
                            : undefined
                        }
                        amount={wholeMoney(row.mine, currency)}
                      />
                    );
                  })}
                  {ownLine && (
                    <BarRow
                      look={homeLook}
                      name={t.ownHome}
                      scale={scale}
                      amount={ownsHome ?? undefined}
                      words={ownShare}
                    />
                  )}
                </BarList>
              </div>
            </>
          )}
          {group && (
            <div className="flex flex-col gap-1 text-xs text-ink/70">
              {(notCompared.length > 0 || rows.some((r) => r.ownersOnly)) && (
                <p>
                  {[
                    notCompared.length > 0
                      ? t.notCompared(joinList(notCompared))
                      : null,
                    rows.some((r) => r.ownersOnly) ? t.ownersNote : null,
                  ]
                    .filter(Boolean)
                    .join(" ")}
                </p>
              )}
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
