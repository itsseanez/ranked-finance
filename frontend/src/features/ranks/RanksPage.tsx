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
import { RarityHero } from "@/features/ranks/RarityHero";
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
    <section aria-labelledby="how-ranks-work" className={`${card} h-full p-6`}>
      <h2 id="how-ranks-work" className="text-sm font-semibold text-ink/70">
        {text.how.heading}
      </h2>
      <div className="mt-3 max-w-prose space-y-3 text-[15px]">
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
          <RarityHero view={view} peers={peers} />
          {/* Wide: the ladder on the left; beside it, in reading order, the next rank, where you
              stand, and the sources, so the column is about as tall as the ladder. Rank history
              and how ranks work share the row below. Narrow: one column in the same order. */}
          <div className="grid gap-6 @min-[52rem]:grid-cols-[3fr_2fr]">
            <Ladder view={view} peers={peers} />
            <div className="flex flex-col gap-6">
              {compares ? (
                <>
                  <NextRankCard view={view} peers={peers} />
                  {peers.netWorth && (
                    <PercentileCard
                      id="peer-net-worth"
                      title={text.cards.netWorth}
                      what={text.cards.standingWhat.netWorth}
                      view={peers.netWorth}
                    />
                  )}
                  {peers.income && (
                    <PercentileCard
                      id="peer-income"
                      title={text.cards.income}
                      what={text.cards.standingWhat.income}
                      view={peers.income}
                      notes={incomeNotes(peers.income.monthsUsed)}
                    />
                  )}
                  <div className="flex flex-1 flex-col *:flex-1">
                    <SourcesCard peers={peers} />
                  </div>
                </>
              ) : (
                <>
                  <RankHistory view={view} />
                  <div className="flex flex-1 flex-col *:flex-1">
                    <HowRanksWork view={view} />
                  </div>
                </>
              )}
            </div>
          </div>
          {compares && (
            <div className="grid gap-6 @min-[52rem]:grid-cols-2">
              <RankHistory view={view} />
              <HowRanksWork view={view} />
            </div>
          )}
        </>
      )}
    </div>
  );
}
