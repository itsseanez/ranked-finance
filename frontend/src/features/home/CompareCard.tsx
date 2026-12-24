import { Link } from "react-router";
import { PeerCaption } from "@/components/PeerCaption";
import { card, textLink } from "@/components/styles";
import { text } from "@/features/home/text";
import { formatMoney } from "@/lib/money";
import {
  groupLabel,
  reportsSectionHref,
  sameGroup,
  standing,
  standingText,
  usePeers,
  type GroupView,
} from "@/lib/peers";
import { peersText } from "@/lib/peers-text";

const t = text.compare;

/** One line: what it compares, the words, and the caption that says which money and window. */
function Line({
  label,
  words,
  caption,
}: {
  label: string;
  words: string;
  caption: React.ReactNode;
}) {
  return (
    <div>
      <dt className="text-sm text-ink/70">{label}</dt>
      <dd className="text-[15px] font-medium">{words}</dd>
      <dd>{caption}</dd>
    </div>
  );
}

/**
 * Home's last card: three lines from the peer comparison (net worth percentile, compared spending
 * against the average, total debt standing), each only when present, then a link to the Reports
 * scorecard. Canada gets the one line instead; a U.S. household with nothing to compare yet, or a
 * load failure, shows nothing: the rest of Home doesn't depend on it.
 */
export function CompareCard() {
  const peers = usePeers().data;
  if (!peers) return null;
  const { netWorth, spending, debts } = peers;
  const debtGroup = debts?.group;
  const lines = [
    netWorth?.percentile != null && { key: "netWorth", group: netWorth.group },
    spending?.comparedMine &&
      spending.comparedAverage && { key: "spending", group: spending.group },
    debtGroup && debts.totalStanding && { key: "debt", group: debtGroup },
  ].filter((l) => !!l);
  // A U.S. household with nothing to compare yet gets no card; only Canada gets the one line.
  if (!peers.usOnly && lines.length === 0) return null;
  const empty = peers.usOnly;
  // One group line only when every line compares with the same group; each caption names its own.
  const group: GroupView | undefined = lines[0]?.group;
  const sharedGroup = lines.every((l) => sameGroup(l.group, group));
  const small = "text-xs text-ink/70";
  const currency = "USD";

  return (
    <section aria-labelledby="home-compare" className={`${card} p-6`}>
      <h2 id="home-compare" className="text-sm font-semibold text-ink/70">
        {t.heading}
      </h2>
      {empty ? (
        <p className="mt-3 max-w-prose text-[15px]">{peersText.usOnly}</p>
      ) : (
        <>
          {sharedGroup && (
            <p className="mt-3 text-[15px]">
              {t.group(group ? groupLabel(group) : peersText.allHouseholds)}
            </p>
          )}
          <dl className="mt-4 grid gap-4 sm:grid-cols-3">
            {netWorth?.group && netWorth.percentile != null && (
              <Line
                label={t.netWorth}
                words={(() => {
                  const s = standing(netWorth.percentile!);
                  return t.percentile(
                    s.kind,
                    s.percent,
                    groupLabel(netWorth.group),
                  );
                })()}
                caption={
                  <PeerCaption
                    kind="today"
                    group={netWorth.group}
                    className={small}
                  />
                }
              />
            )}
            {spending?.comparedMine &&
              spending.comparedAverage &&
              spending.group && (
                <Line
                  label={t.spending}
                  words={t.spendingLine(
                    formatMoney(spending.comparedMine, currency),
                    formatMoney(spending.comparedAverage, currency),
                  )}
                  caption={
                    <PeerCaption
                      kind="flows"
                      group={spending.group}
                      monthsUsed={spending.monthsUsed}
                      className={small}
                    />
                  }
                />
              )}
            {debtGroup && debts.totalStanding && (
              <Line
                label={t.debt}
                words={standingText(debts.totalStanding, "debt", debtGroup)}
                caption={
                  <PeerCaption
                    kind="today"
                    group={debtGroup}
                    className={small}
                  />
                }
              />
            )}
          </dl>
          <p className="mt-4">
            <Link to={reportsSectionHref("compare")} className={textLink}>
              {t.link}
            </Link>
          </p>
        </>
      )}
    </section>
  );
}
