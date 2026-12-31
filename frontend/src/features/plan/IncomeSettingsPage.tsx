import {
  ArrowRight,
  Banknote,
  Pause,
  Plus,
  TriangleAlert,
  type LucideIcon,
} from "lucide-react";
import { useState } from "react";
import { Link } from "react-router";
import { Avatar } from "@/components/Avatar";
import { FormError } from "@/components/Field";
import { Menu } from "@/components/Menu";
import { Modal } from "@/components/Modal";
import { PageSubtitle } from "@/components/PageSubtitle";
import { PageTitle } from "@/components/PageTitle";
import {
  accentButton,
  badge,
  card,
  cardDashed,
  dangerButton,
  primaryButton,
  secondaryButton,
  smallButton,
} from "@/components/styles";
import {
  hasRange,
  incomeText as t,
  payMix,
  payType,
} from "@/features/plan/income-text";
import { IncomeSourceDialog } from "@/features/plan/IncomeSourceDialog";
import {
  cardHeading,
  iconTile,
  payTypeIcon,
  quietPill,
} from "@/features/plan/look";
import { PayRange } from "@/features/plan/PayRange";
import { useCanEdit } from "@/lib/can-edit";
import { messageFor } from "@/lib/errors";
import { useHouseholdPeople, type HouseholdPerson } from "@/lib/household-size";
import { formatDate, formatMoney } from "@/lib/money";
import { personPhotoUrl } from "@/lib/person-photo";
import {
  useDeleteIncomeSource,
  useDismissIncomeProposal,
  useIncomeSources,
  useUpdateIncomeSource,
  type IncomeProposal,
  type IncomeSource,
  type IncomeSources,
} from "@/lib/plan";

const focus =
  "focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent";
const planLink = `group inline-flex items-center gap-1 rounded text-sm font-medium text-accent underline decoration-accent-line underline-offset-4 hover:text-accent-dark ${focus}`;
const accountLink = `rounded font-medium text-ink/80 underline decoration-ink/30 underline-offset-4 hover:text-ink hover:decoration-ink/60 ${focus}`;

function TypeTile({ icon: Icon }: { icon: LucideIcon }) {
  return (
    <span aria-hidden className={iconTile}>
      <Icon className="size-4" />
    </span>
  );
}

/** "Fixed", then how it pays, then how often: the same three facts for a source and a suggestion. */
function PayPills({ type, schedule }: { type?: string; schedule?: string }) {
  return (
    <>
      <span className={quietPill}>{t.steadiness(type)}</span>
      <span className={quietPill}>{t.typeLabel(type)}</span>
      <span className={quietPill}>{t.scheduleLabel(schedule)}</span>
    </>
  );
}

/** What the plan counts on each month, and how much of it is fixed. */
function Summary({
  data,
  currency,
}: {
  data: IncomeSources;
  currency: string;
}) {
  const sources = data.sources ?? [];
  const active = sources.filter((s) => s.active).length;
  const mix = payMix(sources);
  const money = (v: string) => formatMoney(v, currency);
  const split = [
    { label: t.fixed, amount: mix.fixed, swatch: "bg-accent-line" },
    { label: t.variable, amount: mix.variable, swatch: "bg-ink/35" },
  ];
  return (
    <section aria-labelledby="steady-pay" className={`${card} p-5 sm:p-6`}>
      <div className="flex flex-wrap items-center justify-between gap-x-4 gap-y-2">
        <h2 id="steady-pay" className={cardHeading}>
          {t.summary.heading}
        </h2>
        <Link to="/plan" className={planLink}>
          {t.summary.planLink}
          <ArrowRight
            className="size-3.5 transition-transform group-hover:translate-x-0.5 motion-reduce:transition-none"
            aria-hidden
          />
        </Link>
      </div>
      {active > 0 ? (
        <>
          <p className="mt-3 flex flex-wrap items-baseline gap-x-2 gap-y-0.5">
            <span className="text-3xl font-bold tracking-tight tabular-nums">
              {money(data.steadyMonthly ?? "0")}
            </span>
            <span className="text-sm text-ink/70">{t.perMonth}</span>
          </p>
          <p className="mt-1 text-sm text-ink/70 tabular-nums">
            {t.summary.counts(active, sources.length - active)}
          </p>
          {mix.both ? (
            <>
              <div
                aria-hidden
                className="mt-5 flex h-2 w-full gap-0.5 overflow-hidden rounded-full"
              >
                <span
                  className="h-full bg-accent-line"
                  style={{ width: `${mix.fixedShare}%` }}
                />
                <span className="h-full flex-1 bg-ink/35" />
              </div>
              <dl className="mt-3 flex flex-wrap gap-x-6 gap-y-2 text-sm">
                {split.map(({ label, amount, swatch }) => (
                  <div key={label} className="flex items-center gap-2">
                    <span
                      aria-hidden
                      className={`size-2 rounded-full ${swatch}`}
                    />
                    <dt className="text-ink/70">{label}</dt>
                    <dd className="font-semibold tabular-nums">
                      {money(amount)}
                    </dd>
                  </div>
                ))}
              </dl>
            </>
          ) : (
            <p className="mt-4">
              <span className={quietPill}>
                {t.steadiness(sources.find((s) => s.active)?.type)}
              </span>
            </p>
          )}
        </>
      ) : (
        <>
          <p className="mt-3 text-xl font-semibold tracking-tight">
            {sources.length > 0 ? t.summary.noneActive : t.summary.none}
          </p>
          <p className="mt-1.5 max-w-prose text-sm text-ink/70">
            {t.summary.fallback}
          </p>
        </>
      )}
    </section>
  );
}

/** Deposits that look like pay: what was found, and the two answers. */
function ProposalCard({
  proposal,
  currency,
  onReview,
}: {
  proposal: IncomeProposal;
  currency: string;
  onReview: () => void;
}) {
  const dismiss = useDismissIncomeProposal();
  const name = proposal.suggestedName ?? "";
  const steady = proposal.suggestedPlannedAmount ?? "0";
  return (
    <li className={`${cardDashed} @container p-5`}>
      <div className="flex items-start gap-3">
        <TypeTile icon={payTypeIcon(proposal.type)} />
        <div className="min-w-0 flex-1">
          <div className="flex flex-wrap items-start justify-between gap-x-4 gap-y-2">
            <div className="min-w-0">
              <h3 className="text-[15px] leading-snug font-semibold wrap-anywhere">
                {name}
              </h3>
              <p className="mt-0.5 text-sm text-ink/70 tabular-nums">
                {t.proposals.deposits(
                  proposal.depositCount ?? 0,
                  proposal.lastDepositDate
                    ? formatDate(proposal.lastDepositDate)
                    : null,
                )}
              </p>
            </div>
            <div className="@min-[30rem]:text-right">
              <p className="text-base font-semibold tracking-tight tabular-nums">
                {t.perPeriod(formatMoney(steady, currency), proposal.schedule)}
              </p>
              <p className="mt-0.5 text-xs text-ink/70">
                {t.proposals.suggested}
              </p>
            </div>
          </div>
          <div className="mt-2.5 flex flex-wrap gap-1.5">
            <PayPills type={proposal.type} schedule={proposal.schedule} />
          </div>
        </div>
      </div>
      <div className="@min-[30rem]:pl-12">
        {payType(proposal.type).variable &&
          hasRange(proposal.rangeLow, proposal.rangeHigh) && (
            <div className="mt-4">
              <PayRange
                low={proposal.rangeLow ?? "0"}
                steady={steady}
                average={proposal.averageAmount ?? steady}
                high={proposal.rangeHigh ?? "0"}
                currency={currency}
              />
            </div>
          )}
        <div className="mt-4 flex flex-wrap items-center justify-between gap-x-4 gap-y-3 border-t border-line pt-4">
          {proposal.accountId && proposal.accountName ? (
            <p className="min-w-0 text-sm text-ink/70">
              {t.proposals.landsIn}{" "}
              <Link
                to={`/accounts/${proposal.accountId}`}
                className={accountLink}
              >
                {proposal.accountName}
              </Link>
            </p>
          ) : (
            <span />
          )}
          <div className="flex flex-wrap gap-2">
            <button
              type="button"
              aria-label={t.proposals.dismissLabel(name)}
              className={smallButton}
              disabled={dismiss.isPending}
              onClick={() =>
                proposal.matchKey && dismiss.mutate(proposal.matchKey)
              }
            >
              {t.proposals.dismiss}
            </button>
            <button
              type="button"
              aria-label={t.proposals.reviewLabel(name)}
              className={accentButton}
              disabled={dismiss.isPending}
              onClick={onReview}
            >
              {t.proposals.review}
            </button>
          </div>
        </div>
        {dismiss.isError && (
          <div className="mt-2">
            <FormError message={messageFor(dismiss.error)} />
          </div>
        )}
      </div>
    </li>
  );
}

type SourceAction = "edit" | "toggle" | "delete";

function SourceRow({
  source,
  earner,
  currency,
  canEdit,
  onEdit,
  onDelete,
}: {
  source: IncomeSource;
  /** The person whose pay it is, for their photo; missing when they left. */
  earner?: HouseholdPerson;
  currency: string;
  canEdit: boolean;
  onEdit: () => void;
  onDelete: () => void;
}) {
  const update = useUpdateIncomeSource();
  const money = (v: string | undefined) => formatMoney(v ?? "0", currency);
  const name = source.name ?? "";
  const paused = !source.active;
  const onSelect = (action: SourceAction) => {
    if (action === "edit") onEdit();
    else if (action === "delete") onDelete();
    else if (source.id && !update.isPending)
      update.mutate({ id: source.id, active: paused });
  };
  return (
    <li className="@container p-4 sm:p-5">
      <div className="flex items-start gap-3">
        <TypeTile icon={payTypeIcon(source.type)} />
        <div className="min-w-0 flex-1">
          <div className="flex flex-wrap items-start justify-between gap-x-4 gap-y-1.5">
            <div className="min-w-0">
              <h3
                className={`text-[15px] leading-snug font-semibold wrap-anywhere ${paused ? "text-ink/70" : ""}`}
              >
                {name}
              </h3>
              {source.earnerName && (
                <p className="mt-1 flex items-center gap-1.5 text-sm text-ink/70">
                  <Avatar
                    size="sm"
                    name={source.earnerName}
                    photoUrl={earner ? personPhotoUrl(earner) : null}
                  />
                  {source.earnerName}
                </p>
              )}
            </div>
            <div className="tabular-nums @min-[30rem]:text-right">
              <p
                className={
                  paused ? "font-medium text-ink/70" : "font-semibold text-ink"
                }
              >
                <span className="text-base tracking-tight">
                  {money(source.monthlyAmount)}
                </span>
                <span className="text-sm font-normal text-ink/70">
                  {t.perMonthShort}
                </span>
              </p>
              <p className="mt-0.5 text-xs text-ink/70">
                {paused
                  ? t.list.notCounted
                  : t.perPeriod(money(source.plannedAmount), source.schedule)}
              </p>
            </div>
          </div>
          <div className="mt-2.5 flex flex-wrap items-center gap-1.5">
            {paused && (
              <span className={`${badge} border-ink/30 text-ink/80`}>
                <Pause className="size-3" aria-hidden />
                {t.list.paused}
              </span>
            )}
            <PayPills type={source.type} schedule={source.schedule} />
            {source.shiftPay && (
              <span className={`${quietPill} tabular-nums`}>
                {t.list.shift(
                  money(source.shiftPay),
                  source.shiftPayEstimated ?? false,
                  source.type,
                )}
              </span>
            )}
          </div>
          {((source.accountId && source.accountName) ||
            hasRange(source.rangeLow, source.rangeHigh)) && (
            <p className="mt-2.5 flex flex-wrap gap-x-4 gap-y-1 text-sm text-ink/70 tabular-nums">
              {source.accountId && source.accountName && (
                <span className="min-w-0">
                  {t.proposals.landsIn}{" "}
                  <Link
                    to={`/accounts/${source.accountId}`}
                    className={accountLink}
                  >
                    {source.accountName}
                  </Link>
                </span>
              )}
              {hasRange(source.rangeLow, source.rangeHigh) && (
                <span>
                  {t.range.between(
                    money(source.rangeLow),
                    money(source.rangeHigh),
                  )}
                </span>
              )}
            </p>
          )}
          {update.isError && (
            <div className="mt-2">
              <FormError message={messageFor(update.error)} />
            </div>
          )}
        </div>
        {canEdit && (
          <div className="-mt-1 -mr-1 shrink-0">
            <Menu
              label={t.list.menu(name)}
              items={[
                { id: "edit", label: t.list.edit },
                {
                  id: "toggle",
                  label: paused ? t.list.resume : t.list.pause,
                  disabled: update.isPending,
                },
                { id: "delete", label: t.list.delete, danger: true },
              ]}
              onSelect={onSelect}
            />
          </div>
        )}
      </div>
    </li>
  );
}

function DeleteDialog({
  source,
  onClose,
}: {
  source: IncomeSource;
  onClose: () => void;
}) {
  const remove = useDeleteIncomeSource();
  return (
    <Modal
      title={t.remove.title(source.name ?? "")}
      onClose={onClose}
      hints={{ enter: t.remove.enterHint }}
    >
      <p className="text-sm text-ink/70">{t.remove.body}</p>
      <FormError message={remove.isError ? messageFor(remove.error) : null} />
      <div className="mt-6">
        <button
          type="button"
          className={`${dangerButton} w-full`}
          data-autofocus
          disabled={remove.isPending}
          onClick={() =>
            source.id && remove.mutate(source.id, { onSuccess: onClose })
          }
        >
          {t.remove.confirm}
        </button>
      </div>
    </Modal>
  );
}

/** Nothing set up and nothing found yet. */
function EmptyState({ onAdd }: { onAdd?: () => void }) {
  return (
    <section
      className={`${cardDashed} flex flex-col items-center px-6 py-12 text-center`}
    >
      <TypeTile icon={Banknote} />
      <h2 className="mt-4 text-lg font-semibold tracking-tight">
        {onAdd ? t.empty.title : t.empty.guestTitle}
      </h2>
      <p className="mt-1.5 max-w-md text-sm leading-relaxed text-ink/70">
        {onAdd ? t.empty.body : t.empty.guestBody}
      </p>
      {onAdd && (
        <button
          type="button"
          className={`${secondaryButton} mt-5 gap-2`}
          onClick={onAdd}
        >
          <Plus className="size-4" aria-hidden />
          {t.add}
        </button>
      )}
    </section>
  );
}

/** The page's own shape while it loads: the summary, then two rows. */
function Skeleton() {
  const pulse =
    "animate-pulse rounded-lg bg-ink/[0.06] motion-reduce:animate-none";
  return (
    <div aria-busy="true" className="flex flex-col gap-6">
      <span className="sr-only">{t.loading}</span>
      <div className={`${card} p-5 sm:p-6`}>
        <div className={`${pulse} h-3 w-24`} />
        <div className={`${pulse} mt-4 h-9 w-40`} />
        <div className={`${pulse} mt-2 h-4 w-32`} />
        <div className={`${pulse} mt-5 h-2 w-full`} />
        <div className={`${pulse} mt-3 h-4 w-56`} />
      </div>
      <div className={`${card} divide-y divide-line`}>
        {[0, 1].map((row) => (
          <div key={row} className="flex items-start gap-3 p-4 sm:p-5">
            <div className={`${pulse} size-9 shrink-0 rounded-xl`} />
            <div className="min-w-0 flex-1">
              <div className="flex justify-between gap-4">
                <div className={`${pulse} h-5 w-36`} />
                <div className={`${pulse} h-5 w-20`} />
              </div>
              <div className={`${pulse} mt-3 h-5 w-48 max-w-full`} />
            </div>
          </div>
        ))}
      </div>
    </div>
  );
}

type Dialog =
  | { kind: "add" }
  | { kind: "confirm"; proposal: IncomeProposal }
  | { kind: "edit" | "delete"; source: IncomeSource };

/**
 * Settings, Income: the steady pay the plan counts on, the sources behind it, and the ones the
 * household's deposits suggest. A guest reads the sources and changes nothing.
 */
export function IncomeSettingsPage() {
  const canEdit = useCanEdit();
  const query = useIncomeSources();
  const { people } = useHouseholdPeople();
  const [dialog, setDialog] = useState<Dialog | null>(null);
  const data = query.data;
  const currency = data?.currency ?? "USD";
  const sources = data?.sources ?? [];
  const proposals = canEdit ? (data?.proposals ?? []) : [];
  const add = () => setDialog({ kind: "add" });
  const close = () => setDialog(null);

  return (
    <div className="@container flex flex-col gap-6">
      <header className="flex flex-wrap items-start justify-between gap-4">
        <div className="min-w-0 flex-1 basis-72">
          <PageTitle>{t.title}</PageTitle>
          <PageSubtitle>{t.subtitle}</PageSubtitle>
        </div>
        {canEdit && (
          <button
            type="button"
            className={`${primaryButton} shrink-0`}
            disabled={!data}
            onClick={add}
          >
            <Plus className="size-4" aria-hidden />
            {t.add}
          </button>
        )}
      </header>
      {query.isPending ? (
        <Skeleton />
      ) : !data ? (
        <div
          role="alert"
          className="rank-row-warn flex flex-wrap items-center justify-between gap-4 rounded-2xl border border-warn/30 p-5"
        >
          <div className="flex items-center gap-2.5 text-sm font-medium text-warn">
            <TriangleAlert className="size-4 shrink-0" aria-hidden />
            {t.loadFailed}
          </div>
          <button
            type="button"
            className={secondaryButton}
            onClick={() => void query.refetch()}
          >
            {t.retry}
          </button>
        </div>
      ) : sources.length === 0 && proposals.length === 0 ? (
        <EmptyState onAdd={canEdit ? add : undefined} />
      ) : (
        <>
          <Summary data={data} currency={currency} />
          {proposals.length > 0 && (
            <section aria-labelledby="detected-income">
              <h2 id="detected-income" className={cardHeading}>
                {t.proposals.heading}
              </h2>
              <p className="mt-1.5 text-sm text-ink/70">{t.proposals.lead}</p>
              <ul className="mt-3 flex flex-col gap-3">
                {proposals.map((proposal) => (
                  <ProposalCard
                    key={proposal.matchKey}
                    proposal={proposal}
                    currency={currency}
                    onReview={() => setDialog({ kind: "confirm", proposal })}
                  />
                ))}
              </ul>
            </section>
          )}
          {sources.length > 0 && (
            <section aria-labelledby="income-sources">
              <h2 id="income-sources" className={cardHeading}>
                {t.list.heading}
              </h2>
              <ul className={`${card} mt-3 divide-y divide-line`}>
                {sources.map((source) => (
                  <SourceRow
                    key={source.id}
                    source={source}
                    earner={people.find((p) => p.id === source.earnerUserId)}
                    currency={currency}
                    canEdit={canEdit}
                    onEdit={() => setDialog({ kind: "edit", source })}
                    onDelete={() => setDialog({ kind: "delete", source })}
                  />
                ))}
              </ul>
            </section>
          )}
        </>
      )}
      {dialog?.kind === "add" && (
        <IncomeSourceDialog currency={currency} onClose={close} />
      )}
      {dialog?.kind === "confirm" && (
        <IncomeSourceDialog
          proposal={dialog.proposal}
          currency={currency}
          onClose={close}
        />
      )}
      {dialog?.kind === "edit" && (
        <IncomeSourceDialog
          source={dialog.source}
          currency={currency}
          onClose={close}
        />
      )}
      {dialog?.kind === "delete" && (
        <DeleteDialog source={dialog.source} onClose={close} />
      )}
    </div>
  );
}
