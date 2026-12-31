import { Link } from "react-router";
import { PeerGroupChips } from "@/components/PeerGroupChips";
import { PageSubtitle } from "@/components/PageSubtitle";
import { PageTitle } from "@/components/PageTitle";
import { card, textLink } from "@/components/styles";
import { Ladder } from "@/features/ranks/Ladder";
import { NextRankCard } from "@/features/ranks/NextRankCard";
import { PeerNotices } from "@/features/ranks/PeerNotices";
import { PercentileCard } from "@/features/ranks/PercentileCard";
import { RankHistory } from "@/features/ranks/RankHistory";
import { RankBanner } from "@/components/RankBanner";
import { SourcesCard } from "@/features/ranks/SourcesCard";
import { text } from "@/features/ranks/text";
import { aboutYouHref } from "@/lib/card-links";
import { usePeers, type PeersView } from "@/lib/peers";
import { useRanks, type RanksView } from "@/lib/ranks";

/**
 * The group as chips, the same row as Reports' Compare tab, then whose About you sets it ("Based on
 * Alex", the name only, never their details) and "Edit about you".
 */
function GroupRow({ peers }: { peers: PeersView }) {
  const group = peers.rankShares?.group ?? peers.requested;
  const edit = (
    <Link to={aboutYouHref} className={textLink}>
      {text.group.edit}
    </Link>
  );
  if (!group) return edit;
  return (
    <PeerGroupChips
      group={group}
      end={
        <>
          {peers.referenceName != null && (
            <span>{text.group.basedOn(peers.referenceName)}</span>
          )}
          {edit}
        </>
      }
    />
  );
}

/** The income card's notes: what it counts, and how many months when it's under a year. */
const incomeNotes = (months: number | undefined) => [
  text.cards.incomeNote,
  ...(months != null && months < 12 ? [text.cards.months(months)] : []),
];

/** "How ranks work": the rules in a few sentences. */
function HowRanksWork({ view }: { view: RanksView }) {
  return (
    <section aria-labelledby="how-ranks-work" className={`${card} p-6`}>
      <h2 id="how-ranks-work" className="text-sm font-semibold text-ink/70">
        {text.how.heading}
      </h2>
      <div className="mt-3.5 max-w-prose space-y-3 text-sm leading-relaxed text-ink/85">
        {text.how.paragraphs(view.ladder ?? []).map((p) => (
          <p key={p}>{p}</p>
        ))}
      </div>
    </section>
  );
}

/**
 * The Ranks page is one comparison screen, top to bottom: the group, the rank and how rare it is,
 * the ladder with each rank's peer share, where the household stands (net worth, income after
 * tax), the sources, and the rank history. Canada sees the rank and ladder only. On a phone the
 * same sections stack in the same order.
 */
export function RanksPage() {
  const ranks = useRanks();
  const peersQuery = usePeers();
  const view = ranks.data;
  const peers = peersQuery.data;
  const compares = peers != null && !peers.usOnly;
  const hasNetWorth = compares && peers.netWorth != null;
  const hasIncome = compares && peers.income != null;
  const singlePercentile = hasNetWorth !== hasIncome;
  const spanMedium = "@min-[40rem]:col-span-2 @min-[58rem]:col-span-1";
  const stickySide = !compares && !peersQuery.isPending;
  return (
    <div className="flex flex-col gap-6">
      <div>
        <PageTitle>{text.title}</PageTitle>
        <PageSubtitle>{text.subtitle}</PageSubtitle>
      </div>
      {ranks.isPending ? (
        <p className="text-sm text-ink/70">{text.loading}</p>
      ) : !view ? (
        <p role="alert" className="text-sm text-warn">
          {text.loadFailed}
        </p>
      ) : (
        <>
          {peers && <PeerNotices peers={peers} />}
          {compares && <GroupRow peers={peers} />}
          {peers?.usOnly && (
            <p className="text-sm text-ink/70">{text.group.usOnly}</p>
          )}
          {peersQuery.isError && (
            <p role="alert" className="text-sm text-warn">
              {text.group.loadFailed}
            </p>
          )}
          <RankBanner view={view} peers={peers} />
          {/* Wide (>= 58rem): Ladder on the left (minmax(0,1fr)), all companion cards stacked at
              natural height in a bounded right rail; Canada/non-peer sticks at top-6 so RankHistory
              and HowRanksWork travel with the ladder. Medium (40rem to < 58rem, e.g. 1280px desktop
              with the accounts panel open): full-width Ladder, then a balanced 2-column grid with
              NextRankCard, a lone PercentileCard, and SourcesCard spanning full width. Phone
              (< 40rem): single column in reading order. */}
          <div className="grid items-start gap-6 @min-[58rem]:grid-cols-[minmax(0,1fr)_clamp(21rem,38%,27rem)]">
            <div className="min-w-0">
              <Ladder view={view} peers={peers} />
            </div>
            <div
              className={`grid min-w-0 gap-6 @min-[40rem]:grid-cols-2 @min-[58rem]:grid-cols-1 ${
                stickySide
                  ? "@min-[58rem]:sticky @min-[58rem]:top-6 print:static"
                  : ""
              }`}
            >
              {compares && (
                <NextRankCard
                  view={view}
                  peers={peers}
                  className={spanMedium}
                />
              )}
              {hasNetWorth && (
                <PercentileCard
                  id="peer-net-worth"
                  title={text.cards.netWorth}
                  what={text.cards.standingWhat.netWorth}
                  view={peers.netWorth!}
                  className={singlePercentile ? spanMedium : undefined}
                />
              )}
              {hasIncome && (
                <PercentileCard
                  id="peer-income"
                  title={text.cards.income}
                  what={text.cards.standingWhat.income}
                  view={peers.income!}
                  notes={incomeNotes(peers.income!.monthsUsed)}
                  className={singlePercentile ? spanMedium : undefined}
                />
              )}
              <RankHistory view={view} />
              <HowRanksWork view={view} />
              {compares && <SourcesCard peers={peers} className={spanMedium} />}
            </div>
          </div>
        </>
      )}
    </div>
  );
}
