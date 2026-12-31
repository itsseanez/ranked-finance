import {
  ArrowUpDown,
  GripVertical,
  Layers,
  LockKeyhole,
  Plus,
  TriangleAlert,
  type LucideIcon,
} from "lucide-react";
import { useState } from "react";
import { Link } from "react-router";
import { PageSubtitle } from "@/components/PageSubtitle";
import { PageTitle } from "@/components/PageTitle";
import {
  card,
  primaryButton,
  secondaryButton,
  textLink,
} from "@/components/styles";
import { GoalDialog, type EditedGoal } from "@/features/plan/GoalDialog";
import { PlanRoute } from "@/features/plan/PlanRoute";
import { ReachedLine } from "@/features/plan/ReachedLine";
import { text, type StepContext } from "@/features/plan/text";
import { useCanEdit } from "@/lib/can-edit";
import { offersPayoffOrder, usePlan, type PlanView } from "@/lib/plan";
import { useRanks } from "@/lib/ranks";
import { useScrollToHash } from "@/lib/use-scroll-to-hash";

const cardHeading =
  "text-xs font-semibold tracking-wider text-ink/70 uppercase";

/** One calm explainer item inside the "How steps are made" strip. */
function HowItem({
  icon: Icon,
  title,
  body,
}: {
  icon: LucideIcon;
  title: string;
  body: string;
}) {
  return (
    <div className="flex items-start gap-3">
      <span
        aria-hidden
        className="grid size-9 shrink-0 place-items-center rounded-xl border border-line bg-accent-tint text-ink/80"
      >
        <Icon className="size-4" />
      </span>
      <div className="min-w-0">
        <h3 className="text-sm font-semibold">{title}</h3>
        <p className="mt-1 text-sm leading-relaxed text-ink/70">{body}</p>
      </div>
    </div>
  );
}

/** How rank steps come about, why they stay locked, and how goals and ordering work. */
function HowStepsAreMade({ plan }: { plan: PlanView }) {
  const ordering = (plan.route ?? []).some(offersPayoffOrder);
  const items: { icon: LucideIcon; title: string; body: string }[] = [
    { icon: Layers, title: text.how.builtTitle, body: text.how.builtBody },
    {
      icon: LockKeyhole,
      title: text.how.lockedTitle,
      body: text.how.lockedBody,
    },
    ...(ordering
      ? [
          {
            icon: ArrowUpDown,
            title: text.how.orderTitle,
            body: text.how.orderBody,
          },
        ]
      : []),
    {
      icon: GripVertical,
      title: text.how.goalsTitle,
      body: text.how.goalsBody,
    },
  ];
  return (
    <section aria-labelledby="how-steps" className={`${card} p-5 sm:p-6`}>
      <h2 id="how-steps" className={cardHeading}>
        {text.how.heading}
      </h2>
      <div
        className={`mt-4 grid gap-5 ${
          ordering
            ? "@min-[36rem]:grid-cols-2 @min-[68rem]:grid-cols-4"
            : "@min-[44rem]:grid-cols-3"
        }`}
      >
        {items.map((item) => (
          <HowItem key={item.title} {...item} />
        ))}
      </div>
    </section>
  );
}

/** Income minus expenses: the money that moves the route along each month. */
function FreeForYourPlan({ plan }: { plan: PlanView }) {
  const free = text.free.amounts(plan);
  return (
    <section aria-labelledby="free-for-plan" className={`${card} p-5 sm:p-6`}>
      <div className="flex items-center justify-between gap-3">
        <h2 id="free-for-plan" className={cardHeading}>
          {text.free.heading}
        </h2>
        <Link to="/reports?tab=cash_flow" className={textLink}>
          {text.free.cashFlowLink}
        </Link>
      </div>
      {free ? (
        <>
          <p className="mt-3 flex flex-wrap items-baseline gap-x-2 gap-y-0.5">
            <span
              className={`text-3xl font-bold tracking-tight tabular-nums ${
                free.negative
                  ? "text-debt"
                  : !free.positive
                    ? "text-warn"
                    : "text-ink"
              }`}
            >
              {free.amount}
            </span>
            <span className="text-sm text-ink/70">{free.perMonth}</span>
          </p>
          <div
            aria-hidden
            className="mt-4 flex h-2 w-full overflow-hidden rounded-full bg-accent-track"
          >
            {free.negative ? (
              <span className="h-full w-full bg-debt-fill" />
            ) : (
              <>
                <span
                  className="h-full bg-ink/25"
                  style={{ width: `${free.expenseShare}%` }}
                />
                {free.positive && (
                  <span className="h-full flex-1 bg-accent-line" />
                )}
              </>
            )}
          </div>
          <dl className="mt-4 divide-y divide-line border-t border-line text-sm">
            <div className="flex items-baseline justify-between gap-3 py-2.5">
              <dt className="text-ink/70">{text.free.incomeLabel}</dt>
              <dd className="font-medium tabular-nums">{free.income}</dd>
            </div>
            <div className="flex items-baseline justify-between gap-3 py-2.5">
              <dt className="text-ink/70">{text.free.expensesLabel}</dt>
              <dd className="font-medium tabular-nums">{free.expenses}</dd>
            </div>
          </dl>
          <p className="mt-2 text-xs text-ink/70">{free.monthsLabel}</p>
          {free.positive ? (
            <p className="mt-3 text-sm text-ink/70">{text.free.note}</p>
          ) : (
            <div className="rank-row-warn mt-4 flex items-start gap-2 rounded-xl border border-warn/30 p-3 text-sm text-warn">
              <TriangleAlert className="mt-0.5 size-4 shrink-0" aria-hidden />
              <p>{text.free.frozenNote}</p>
            </div>
          )}
        </>
      ) : (
        <>
          <p className="mt-4 text-[15px] font-medium">{text.free.none}</p>
          <p className="mt-1.5 text-sm text-ink/70">{text.free.noneNote}</p>
        </>
      )}
    </section>
  );
}

/** Layout-matched placeholder while the plan and rank ladder load together. */
function PlanSkeleton() {
  const pulse =
    "animate-pulse rounded-lg bg-ink/[0.06] motion-reduce:animate-none";
  return (
    <div
      aria-busy="true"
      className="grid items-start gap-6 @min-[52rem]:grid-cols-[minmax(0,1fr)_minmax(18.5rem,21rem)]"
    >
      <span className="sr-only">{text.loading}</span>
      <div
        className={`${card} flex flex-col gap-4 p-5 sm:p-6 @min-[52rem]:col-start-2 @min-[52rem]:row-start-1`}
      >
        <div className={`${pulse} h-3 w-32`} />
        <div className={`${pulse} h-9 w-40`} />
        <div className={`${pulse} h-2 w-full rounded-full`} />
        <div className="space-y-2 border-t border-line pt-3">
          <div className={`${pulse} h-4 w-full`} />
          <div className={`${pulse} h-4 w-full`} />
        </div>
      </div>
      <div className="flex flex-col gap-4 @min-[52rem]:col-start-1 @min-[52rem]:row-start-1">
        <div className={`${pulse} h-3 w-44`} />
        <div className={`${card} h-16 p-4`}>
          <div className={`${pulse} h-5 w-56`} />
        </div>
        <div className={`${card} divide-y divide-line overflow-hidden`}>
          <div className="bg-ink/[0.02] p-5">
            <div className={`${pulse} h-5 w-40`} />
            <div className={`${pulse} mt-2 h-4 w-64`} />
          </div>
          <div className="p-5">
            <div className={`${pulse} h-5 w-52`} />
            <div className={`${pulse} mt-3 h-2 w-full rounded-full`} />
          </div>
          <div className="p-5">
            <div className={`${pulse} h-5 w-44`} />
            <div className={`${pulse} mt-3 h-4 w-48`} />
          </div>
        </div>
      </div>
    </div>
  );
}

export function PlanPage() {
  const plan = usePlan();
  const ranks = useRanks();
  // Wait for ranks too (unless it failed) so raw rank keys never flash before names load.
  const loading = plan.isPending || (ranks.isPending && !ranks.isError);
  // Home's "Step 1 of your plan" links here with #step-1: jump to it once the route is drawn.
  useScrollToHash(plan.data != null && !loading);
  // Adding (no goal) or editing one; null when the dialog is closed.
  const [dialog, setDialog] = useState<{ goal?: EditedGoal } | null>(null);
  // A guest reads the plan; adding, editing, and moving goals are for admins and members.
  const canEdit = useCanEdit();
  const view = plan.data;
  const context: StepContext = {
    currency: view?.currency ?? "USD",
    ladder: ranks.data?.ladder ?? [],
  };
  const nameOf = (key: string) =>
    context.ladder.find((r) => r.key === key)?.name ?? key;
  const reachedKeys = view?.reached ?? [];
  const stepCount = (view?.route ?? []).reduce(
    (sum, section) =>
      sum + (section.steps ?? []).filter((s) => s.status !== "done").length,
    0,
  );
  const openAddGoal = () => setDialog({});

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
            onClick={openAddGoal}
          >
            <Plus className="size-4" aria-hidden />
            {text.addGoal}
          </button>
        )}
      </div>
      {loading ? (
        <PlanSkeleton />
      ) : !view ? (
        <div
          role="alert"
          className="rank-row-warn flex flex-wrap items-center justify-between gap-4 rounded-2xl border border-warn/30 p-5"
        >
          <div className="flex items-center gap-2.5 text-sm font-medium text-warn">
            <TriangleAlert className="size-4 shrink-0" aria-hidden />
            {text.loadFailed}
          </div>
          <button
            type="button"
            className={secondaryButton}
            onClick={() => {
              void plan.refetch();
              void ranks.refetch();
            }}
          >
            {text.retry}
          </button>
        </div>
      ) : (
        <>
          <div className="grid items-start gap-6 @min-[52rem]:grid-cols-[minmax(0,1fr)_minmax(18.5rem,21rem)]">
            <div className="@min-[52rem]:sticky @min-[52rem]:top-6 @min-[52rem]:col-start-2 @min-[52rem]:row-start-1">
              <FreeForYourPlan plan={view} />
            </div>
            <section
              aria-labelledby="route"
              className="@container flex min-w-0 flex-col gap-4 @min-[52rem]:col-start-1 @min-[52rem]:row-start-1"
            >
              <div className="flex flex-wrap items-baseline justify-between gap-2">
                <h2 id="route" className={cardHeading}>
                  {text.routeHeading}
                </h2>
                {stepCount > 0 && (
                  <p className="text-xs font-medium text-ink/70 tabular-nums">
                    {text.routeCount(stepCount)}
                  </p>
                )}
              </div>
              <ReachedLine
                reachedKeys={reachedKeys}
                names={reachedKeys.map(nameOf)}
                steps={view.reachedSteps ?? []}
                context={context}
              />
              <PlanRoute
                plan={view}
                context={context}
                growth={ranks.data?.growth}
                onAddGoal={openAddGoal}
                onEditGoal={(step, afterRank) =>
                  setDialog({ goal: { step, afterRank } })
                }
              />
            </section>
          </div>
          <HowStepsAreMade plan={view} />
        </>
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
