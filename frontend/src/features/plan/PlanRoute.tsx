import { RankMedal } from "@/components/RankMedal";
import { GoalCard } from "@/features/plan/GoalCard";
import { PayoffOrderToggle } from "@/features/plan/PayoffOrderToggle";
import { StepCard } from "@/features/plan/StepCard";
import { text, type StepContext } from "@/features/plan/text";
import {
  offersPayoffOrder,
  type PlanSection,
  type PlanStep,
  type PlanView,
} from "@/lib/plan";
import type { RanksView } from "@/lib/ranks";

function RankHeader({
  section,
  plan,
  context,
}: {
  section: PlanSection;
  plan: PlanView;
  context: StepContext;
}) {
  const rank = context.ladder.find((r) => r.key === section.rank);
  const name = rank?.name ?? section.rank ?? "";
  return (
    <div className="flex flex-wrap items-center justify-between gap-3">
      <div className="flex items-center gap-3">
        <RankMedal rank={section.rank ?? null} size="sm" />
        <div>
          <h3 className="text-[15px] font-semibold">{name}</h3>
          {rank && (
            <p className="text-sm text-ink/70">
              {text.rankGoal(rank, context.currency)}
            </p>
          )}
        </div>
      </div>
      {offersPayoffOrder(section) && (
        <PayoffOrderToggle
          value={plan.payoffOrder ?? "highest_apr"}
          rankName={name}
        />
      )}
    </div>
  );
}

function GoalsHeader() {
  return (
    <div className="flex items-center gap-3">
      <span
        aria-hidden
        className="size-6 shrink-0 rounded-full border-2 border-dashed border-ink/40"
      />
      <h3 className="text-[15px] font-semibold">{text.goals.heading}</h3>
    </div>
  );
}

/**
 * Everything still to do, in order: rank sections (a rank with nothing to take is hidden) and the
 * personal goals between them.
 */
export function PlanRoute({
  plan,
  ranks,
  context,
}: {
  plan: PlanView;
  ranks: RanksView | undefined;
  context: StepContext;
}) {
  const sections = (plan.route ?? []).filter((s) => (s.steps ?? []).length > 0);
  const nameOf = (key: string | undefined) =>
    context.ladder.find((r) => r.key === key)?.name ?? key ?? "";
  // "Keeps Gold" names the rank at risk, which may sit above the rank whose steps fix it.
  const recoveryRank = (step: PlanStep) =>
    nameOf(
      step.recovery === "keeps" && ranks?.atRisk?.rank
        ? ranks.atRisk.rank
        : step.rank,
    );
  if (sections.length === 0)
    return <p className="text-[15px] text-ink/70">{text.allDone}</p>;
  return (
    <div className="flex flex-col gap-6">
      {sections.map((section) => (
        <section
          key={`${section.kind}:${section.rank ?? section.afterRank ?? ""}`}
          className="flex flex-col gap-3"
        >
          {section.kind === "goals" ? (
            <GoalsHeader />
          ) : (
            <RankHeader section={section} plan={plan} context={context} />
          )}
          <ul className="flex flex-col gap-3">
            {(section.steps ?? []).map((step) =>
              step.kind === "goal" ? (
                <GoalCard key={step.id} step={step} context={context} />
              ) : (
                <StepCard
                  key={step.id}
                  step={step}
                  context={context}
                  recoveryRank={recoveryRank(step)}
                />
              ),
            )}
          </ul>
        </section>
      ))}
    </div>
  );
}
