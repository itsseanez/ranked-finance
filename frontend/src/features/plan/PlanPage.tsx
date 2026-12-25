import { useState } from "react";
import { useScrollToHash } from "@/lib/use-scroll-to-hash";
import { primaryButton, card } from "@/components/styles";
import { GoalDialog, type EditedGoal } from "@/features/plan/GoalDialog";
import { PlanRoute } from "@/features/plan/PlanRoute";
import { ReachedLine } from "@/features/plan/ReachedLine";
import { text, type StepContext } from "@/features/plan/text";
import { offersPayoffOrder, usePlan, type PlanView } from "@/lib/plan";
import { useCanEdit } from "@/lib/can-edit";
import { useRanks } from "@/lib/ranks";
import { PageSubtitle } from "@/components/PageSubtitle";
import { PageTitle } from "@/components/PageTitle";

const cardHeading =
  "text-xs font-semibold tracking-wider text-ink/70 uppercase";

/** How rank steps come about, and why they can't be moved. */
function HowStepsAreMade({ plan }: { plan: PlanView }) {
  const ordering = (plan.route ?? []).some(offersPayoffOrder);
  return (
    <section aria-labelledby="how-steps" className={`${card} p-6`}>
      <h2 id="how-steps" className={cardHeading}>
        {text.how.heading}
      </h2>
      <p className="mt-4 text-[15px]">
        {text.how.lead}
        {ordering && ` ${text.how.order}`}
      </p>
      <p className="mt-3 text-sm text-ink/70">{text.how.locked}</p>
    </section>
  );
}

/** Income minus expenses: the money that moves the route along each month. */
function FreeForYourPlan({ plan }: { plan: PlanView }) {
  const free = text.free.amounts(plan);
  return (
    <section aria-labelledby="free-for-plan" className={`${card} p-6`}>
      <h2 id="free-for-plan" className={cardHeading}>
        {text.free.heading}
      </h2>
      {free ? (
        <>
          <p className="mt-4 text-2xl font-semibold">{free.amount}</p>
          <p className="mt-1 text-sm text-ink/70">{free.source}</p>
          <p className="mt-3 text-sm text-ink/70">{text.free.note}</p>
        </>
      ) : (
        <p className="mt-4 text-[15px]">{text.free.none}</p>
      )}
    </section>
  );
}

export function PlanPage() {
  const plan = usePlan();
  // Home's "Step 1 of your plan" links here with #step-1: jump to it once the route is drawn.
  useScrollToHash(plan.data != null);
  // Adding (no goal) or editing one; null when the dialog is closed.
  const [dialog, setDialog] = useState<{ goal?: EditedGoal } | null>(null);
  const ranks = useRanks();
  // A guest reads the plan; adding, editing, and moving goals are for admins and members.
  const canEdit = useCanEdit();
  const view = plan.data;
  const context: StepContext = {
    currency: view?.currency ?? "USD",
    ladder: ranks.data?.ladder ?? [],
  };
  const nameOf = (key: string) =>
    context.ladder.find((r) => r.key === key)?.name ?? key;
  return (
    <div className="flex flex-col gap-6">
      <div className="flex flex-wrap items-start justify-between gap-4">
        <div>
          <PageTitle>{text.title}</PageTitle>
          <PageSubtitle>{text.subtitle}</PageSubtitle>
        </div>
        {canEdit && (
          <button
            type="button"
            className={primaryButton}
            disabled={!view || !ranks.data}
            onClick={() => setDialog({})}
          >
            {text.addGoal}
          </button>
        )}
      </div>
      {plan.isPending ? (
        <p className="text-sm text-ink/70">{text.loading}</p>
      ) : !view ? (
        <p role="alert" className="text-sm text-warn">
          {text.loadFailed}
        </p>
      ) : (
        <div className="grid items-start gap-6 @min-[52rem]:grid-cols-[3fr_2fr]">
          <section aria-labelledby="route" className="flex flex-col gap-4">
            <h2 id="route" className={cardHeading}>
              {text.routeHeading}
            </h2>
            <ReachedLine
              names={(view.reached ?? []).map(nameOf)}
              steps={view.reachedSteps ?? []}
              context={context}
            />
            <PlanRoute
              plan={view}
              context={context}
              onEditGoal={(step, afterRank) =>
                setDialog({ goal: { step, afterRank } })
              }
            />
          </section>
          <div className="flex flex-col gap-6">
            <HowStepsAreMade plan={view} />
            <FreeForYourPlan plan={view} />
          </div>
        </div>
      )}
      {dialog && view && (
        <GoalDialog
          plan={view}
          ladder={context.ladder}
          goal={dialog.goal}
          onClose={() => setDialog(null)}
        />
      )}
    </div>
  );
}
