import { PeerCaption } from "@/components/PeerCaption";
import { PeerTrack } from "@/components/PeerTrack";
import { DataTable, type Cell } from "@/features/reports/DataTable";
import { PeerSectionCard } from "@/features/reports/PeerSectionCard";
import {
  joinList,
  showsMedian,
  trackPosition,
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
} from "@/lib/peers";
import { peersText } from "@/lib/peers-text";

const t = text.assets;

const rowClass =
  "grid gap-x-4 gap-y-1 py-3 text-[15px] sm:grid-cols-[11rem_7rem_1fr] sm:items-center";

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
  const ownShare =
    group && usableShare(assets?.homeOwnershipShare)
      ? t.ownShare(sharePercent(assets.homeOwnershipShare), who)
      : null;
  const ownsHome =
    assets?.ownsHome == null ? null : assets.ownsHome ? t.youOwn : t.youDontOwn;
  const ownLine = [ownsHome, ownShare].filter(Boolean).join(" · ");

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

  if (group && (ownsHome || ownShare))
    tableRows.push([
      { value: t.ownHome },
      {
        value: assets?.ownsHome == null ? "–" : assets.ownsHome ? t.yes : t.no,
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
        <div className="flex flex-col gap-5">
          {data.usOnly && (
            <p className="text-[15px] text-ink/70">{peersText.usOnly}</p>
          )}
          {/* In Canada nothing compares, so the table alone lists the amounts. */}
          {group && (
            <ul className="flex flex-col divide-y divide-line">
              {rows.map((row) => (
                <li key={row.item} className={rowClass}>
                  <span className="font-medium">
                    {name(row.item)}
                    {row.ownersOnly && group && (
                      <span className="font-normal text-ink/70">
                        {" "}
                        {t.owners}
                      </span>
                    )}
                  </span>
                  <span className="tabular-nums sm:text-right">
                    {money(row.mine)}
                  </span>
                  {group && row.standing && (
                    <span className="flex min-w-0 flex-col gap-1.5 sm:flex-row sm:items-center sm:gap-4">
                      <PeerTrack
                        position={trackPosition(row.standing)}
                        median={showsMedian(row.standing.median)}
                        labels={{
                          you: text.peers.you,
                          median: text.peers.median,
                        }}
                        className="w-full shrink-0 sm:w-40"
                      />
                      <span className="flex min-w-0 flex-col">
                        <span>
                          {standingText(row.standing, "assets", group)}
                        </span>
                        {showsMedian(row.standing.median) && (
                          <span className="text-sm text-ink/70">
                            {t.typical(money(row.standing.median))}
                          </span>
                        )}
                      </span>
                    </span>
                  )}
                </li>
              ))}
              {group && ownLine && (
                <li className={rowClass}>
                  <span className="font-medium">{t.ownHome}</span>
                  <span className="sm:col-span-2">{ownLine}</span>
                </li>
              )}
            </ul>
          )}
          {group && (
            <div className="space-y-1 text-sm text-ink/70">
              {notCompared.length > 0 && (
                <p>{t.notCompared(joinList(notCompared))}</p>
              )}
              {rows.some((r) => r.ownersOnly) && <p>{t.ownersNote}</p>}
              <PeerCaption kind="today" group={group} className="" />
            </div>
          )}
          <DataTable caption={t.tableCaption} head={head} rows={tableRows} />
        </div>
      )}
    </PeerSectionCard>
  );
}
