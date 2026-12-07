import { RankMedal } from "@/components/RankMedal";
import { Ladder } from "@/features/ranks/Ladder";
import { RankHistory } from "@/features/ranks/RankHistory";
import { text } from "@/features/ranks/text";
import { nextRank, percentTo, useRanks, type RanksView } from "@/lib/ranks";

const focus =
  "focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent";

/** Two views: Ladder is on, and "How you compare" waits for a later version. */
function Tabs() {
  return (
    <fieldset
      aria-label={text.tabs.label}
      className="m-0 inline-flex w-fit min-w-0 gap-1 rounded-full border-0 bg-black/5 p-1"
    >
      <button
        type="button"
        aria-pressed
        className={`rounded-full bg-card px-4 py-2 text-sm font-semibold text-accent ${focus}`}
      >
        {text.tabs.ladder}
      </button>
      <button
        type="button"
        disabled
        aria-pressed={false}
        className="rounded-full px-4 py-2 text-sm font-semibold text-ink/70"
      >
        {text.tabs.compare}
        <span className="ml-2 text-xs font-medium">
          {text.tabs.comingLater}
        </span>
      </button>
    </fieldset>
  );
}

/** The purple band: your rank, the next rank's requirement, and how far along you are. */
function YourRank({ view }: { view: RanksView }) {
  const currency = view.currency ?? "USD";
  const current = (view.ladder ?? []).find((r) => r.key === view.rank);
  const next = nextRank(view);
  const percent = percentTo(view);
  const detail = next ? text.requirement(next, currency) : "";
  const parts = next ? text.parts(next, currency) : null;
  return (
    <section
      aria-label={text.banner.yourRank}
      className="flex flex-wrap items-center gap-6 rounded-2xl bg-accent p-6 text-white"
    >
      <div className="flex items-center gap-4">
        <RankMedal rank={view.rank ?? null} size="lg" />
        <div>
          <p className="text-xs font-semibold tracking-wider text-white/80 uppercase">
            {text.banner.yourRank}
          </p>
          <p className="text-3xl font-bold">
            {current?.name ?? text.banner.unranked}
          </p>
        </div>
      </div>
      <div className="min-w-64 flex-1">
        {next ? (
          <>
            <div className="flex justify-between gap-4">
              <p className="text-[15px]">
                <span className="font-semibold">{text.banner.next}</span>{" "}
                {next.name}, {text.goal(next, currency)}
              </p>
              {percent != null && <p className="font-semibold">{percent}%</p>}
              {text.ladder.earning(next) && (
                <p className="font-semibold">{text.ladder.earning(next)}</p>
              )}
            </div>
            {percent != null && (
              <progress
                className="rank-bar rank-bar-on-accent mt-2 h-2 w-full"
                max={100}
                value={percent}
                aria-label={text.banner.progress(next.name ?? "")}
              />
            )}
            {parts && (
              <div className="mt-2 space-y-1 text-sm">
                <p>{parts.debt}</p>
                <p>{parts.invested}</p>
              </div>
            )}
            {detail && <p className="mt-2 text-sm text-white/90">{detail}</p>}
          </>
        ) : (
          <p className="font-semibold">{text.banner.topRank}</p>
        )}
      </div>
    </section>
  );
}

export function RanksPage() {
  const ranks = useRanks();
  const view = ranks.data;
  return (
    <div className="flex flex-col gap-6">
      <div>
        <h1 className="text-2xl font-semibold">{text.title}</h1>
        <p className="mt-1 text-sm text-ink/70">{text.subtitle}</p>
      </div>
      <Tabs />
      {ranks.isPending ? (
        <p className="text-sm text-ink/70">{text.loading}</p>
      ) : !view ? (
        <p role="alert" className="text-sm text-warn">
          {text.loadFailed}
        </p>
      ) : (
        <>
          <YourRank view={view} />
          <div className="grid items-start gap-6 lg:grid-cols-[3fr_2fr]">
            <Ladder view={view} />
            <div className="flex flex-col gap-6">
              <section
                aria-labelledby="how-ranks-work"
                className="rounded-2xl border border-line bg-card p-6"
              >
                <h2
                  id="how-ranks-work"
                  className="text-xs font-semibold tracking-wider text-ink/70 uppercase"
                >
                  {text.how.heading}
                </h2>
                <div className="mt-4 space-y-3 text-[15px]">
                  {text.how.paragraphs(view.ladder ?? []).map((p) => (
                    <p key={p}>{p}</p>
                  ))}
                </div>
              </section>
              <RankHistory view={view} />
            </div>
          </div>
        </>
      )}
    </div>
  );
}
