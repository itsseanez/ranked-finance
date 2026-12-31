import { useEffect, useRef, useState, type FormEvent } from "react";
import { Field, FormError } from "@/components/Field";
import { Modal } from "@/components/Modal";
import { inputClass, primaryButton } from "@/components/styles";
import { editableAmount, toCents } from "@/features/plan/income-text";
import {
  blankFill,
  editableCostChange,
  eventPreview,
  isoDay,
  lifeEventPreset,
  lifeEventText,
  presetFill,
  refill,
  signedCostChange,
  staysRetired,
  type EventFill,
  type LifeEventKey,
} from "@/features/plan/life-events";
import {
  CostChangeField,
  EventImpact,
  PresetPicker,
} from "@/features/plan/LifeEventFields";
import { MoneyInput } from "@/features/plan/MoneyInput";
import { text } from "@/features/plan/text";
import { fieldErrors, messageFor } from "@/lib/errors";
import { parseMoneyInput } from "@/lib/money";
import {
  gapKey,
  goalMove,
  useCreateGoal,
  useGoalAccounts,
  useMoveGoal,
  useUpdateGoal,
  type PlanStep,
  type PlanView,
} from "@/lib/plan";
import { useProjectionClock, type RankView } from "@/lib/ranks";

type Errors = Record<string, string>;
const t = text.goals.dialog;
const life = lifeEventText;

/** The goal being edited, and the gap it sits in. */
export type EditedGoal = { step: PlanStep; afterRank: string | null };

/** Past any gap's length: the server clamps it, so the goal goes to the end. */
const END = 2147483647;

/** The saved goal as the form shows it; blank for a new one. */
const savedFill = (step: PlanStep | undefined): EventFill =>
  step
    ? {
        name: step.name ?? "",
        amount: editableAmount(step.target),
        ...editableCostChange(step.monthlyCostChange),
      }
    : blankFill;

/** What saving does to the goal's life event, given what it had and what is picked now. */
function eventChange(
  saved: string | undefined,
  picked: LifeEventKey | null,
  hasCost: boolean,
): { eventPreset?: string; clearEventPreset?: true } {
  // A custom goal is a plain one until it changes monthly spending.
  if (picked === "custom" && !hasCost)
    return saved ? { clearEventPreset: true } : {};
  if (picked === null || picked === saved) return {};
  return { eventPreset: picked };
}

/**
 * Adds or edits a personal goal: its name and amount, an optional date and account, and the gap
 * it sits in. A life event can fill it in, and can change monthly spending from its date on, with
 * something to save for or without. Field errors from the server show on their fields.
 */
export function GoalDialog({
  plan,
  ladder,
  goal,
  onClose,
}: {
  plan: PlanView;
  ladder: RankView[];
  goal?: EditedGoal;
  onClose: () => void;
}) {
  const step = goal?.step;
  const currency = plan.currency ?? "USD";
  const reached = new Set(plan.reached ?? []);
  const unreached = ladder.filter((r) => r.key && !reached.has(r.key));
  // "" is before everything. A goal in the leading gap shows there too, after the reached ranks.
  const startWhere = goal
    ? unreached.some((r) => r.key === goal.afterRank)
      ? (goal.afterRank ?? "")
      : ""
    : (unreached[0]?.key ?? "");

  const savedPreset = lifeEventPreset(step?.eventPreset)?.key;
  const [preset, setPreset] = useState<LifeEventKey | null>(
    step ? (savedPreset ?? null) : "custom",
  );
  const [fill, setFill] = useState(() => savedFill(step));
  // What the last preset put in the form; a field that still holds it follows the next one.
  const [lastFill, setLastFill] = useState(() =>
    savedPreset ? presetFill(savedPreset) : blankFill,
  );
  const [picked, setPicked] = useState(false);
  const [date, setDate] = useState(step?.targetDate ?? "");
  const [accountId, setAccountId] = useState(step?.accountId ?? "");
  const [where, setWhere] = useState(startWhere);
  const [errors, setErrors] = useState<Errors>({});
  const [requestError, setRequestError] = useState<string | null>(null);
  const form = useRef<HTMLFormElement>(null);

  const accounts = useGoalAccounts();
  const create = useCreateGoal();
  const update = useUpdateGoal();
  const move = useMoveGoal();
  const { today, timeZone } = useProjectionClock();
  const busy = create.isPending || update.isPending || move.isPending;
  // The goal's account may have closed or become the emergency fund: it still shows as its
  // current choice, though it can't be picked again once changed.
  const lostAccount =
    step?.accountId &&
    accounts.data &&
    !accounts.data.some((a) => a.id === step.accountId)
      ? step.accountId
      : null;

  // A refused save moves focus to the first field to fix.
  useEffect(() => {
    if (Object.keys(errors).length > 0)
      form.current
        ?.querySelector<HTMLElement>(
          '[aria-invalid="true"], [data-invalid="true"]',
        )
        ?.focus();
  }, [errors]);

  const change = (part: Partial<EventFill>) =>
    setFill((now) => ({ ...now, ...part }));
  const pickPreset = (key: LifeEventKey) => {
    // Back to a custom goal: blank, or as it was saved.
    const next = key === "custom" ? savedFill(step) : presetFill(key);
    setFill(refill(fill, lastFill, next));
    setLastFill(next);
    setPreset(key);
    setPicked(true);
  };

  const target = parseMoneyInput(fill.amount);
  const cost = parseMoneyInput(fill.cost);
  // Null until the cost typed is a real one; "0.00" for none.
  const costChange =
    fill.cost.trim() === ""
      ? "0.00"
      : cost === null || toCents(cost) < 0
        ? null
        : signedCostChange(cost, fill.direction);
  const hasCost = costChange !== null && toCents(costChange) !== 0;
  // With nothing to save, there is nothing for an account to hold.
  const nothingToSave = target !== null && toCents(target) === 0;
  // A retired change stays in the averages unless its new date moves it past retirement.
  const alreadyReal = staysRetired(step, date, isoDay(today, timeZone));
  const preview = alreadyReal ? null : eventPreview(plan, costChange);

  const showError = (error: unknown) => {
    const byField = fieldErrors(error);
    if (byField.afterRank) byField.where = byField.afterRank;
    delete byField.afterRank;
    const shown = new Set([
      "name",
      "targetAmount",
      "monthlyCostChange",
      "targetDate",
      "where",
      ...(nothingToSave ? [] : ["accountId"]),
    ]);
    const unshown = Object.keys(byField).find((field) => !shown.has(field));
    setErrors(byField);
    setRequestError(
      unshown
        ? byField[unshown]
        : Object.keys(byField).length > 0
          ? null
          : messageFor(error),
    );
  };

  const save = async (targetAmount: string, monthlyCostChange: string) => {
    const event = eventChange(step?.eventPreset, preset, hasCost);
    const keptIn = nothingToSave ? "" : accountId;
    if (!step?.id) {
      await create.mutateAsync({
        name: fill.name.trim(),
        targetAmount,
        targetDate: date || undefined,
        accountId: keptIn || undefined,
        afterRank: where || undefined,
        ...event,
        monthlyCostChange: hasCost ? monthlyCostChange : undefined,
      });
      return;
    }
    await update.mutateAsync({
      id: step.id,
      name: fill.name.trim(),
      targetAmount,
      targetDate: date || undefined,
      clearTargetDate: !date && step.targetDate ? true : undefined,
      // Only a changed account is sent: the one it has may have closed since, and the server
      // checks any account it's sent.
      accountId: keptIn && keptIn !== step.accountId ? keptIn : undefined,
      clearAccount: !keptIn && step.accountId ? true : undefined,
      ...event,
      monthlyCostChange:
        toCents(monthlyCostChange) !==
        toCents(step.monthlyCostChange ?? undefined)
          ? monthlyCostChange
          : undefined,
    });
    // PATCH can't move a goal to before every rank (null means unchanged), so a new gap is a move.
    // "Before everything" is the end of the first gap, which may merge reached ranks' gaps.
    if (where !== startWhere)
      await move.mutateAsync(
        where
          ? {
              id: step.id,
              afterRank: where,
              index: END,
              gap: gapKey(where),
              at: END,
            }
          : goalMove(plan, step.id, gapKey(null), END),
      );
  };

  const validate = () => {
    const found: Errors = {};
    if (!fill.name.trim()) found.name = t.nameRequired;
    if (target === null || toCents(target) < 0)
      found.targetAmount = hasCost ? life.amountRequired : t.amountRequired;
    else if (nothingToSave && !hasCost && costChange !== null)
      found.targetAmount = life.amountOrCost;
    if (costChange === null)
      found.monthlyCostChange =
        cost === null ? life.cost.invalid : life.cost.negative;
    if (hasCost && !date) found.targetDate = life.eventDateRequired;
    return found;
  };

  const onSubmit = async (event: FormEvent) => {
    event.preventDefault();
    if (busy) return;
    const found = validate();
    setErrors(found);
    setRequestError(null);
    if (Object.keys(found).length > 0 || target === null || costChange === null)
      return;
    try {
      await save(target, costChange);
      onClose();
    } catch (error) {
      showError(error);
    }
  };

  return (
    <Modal
      wide
      title={step ? t.editTitle : t.addTitle}
      onClose={onClose}
      hints={{ enter: t.enterHint }}
    >
      <form
        ref={form}
        noValidate
        onSubmit={onSubmit}
        className="@container flex flex-col gap-5"
      >
        <PresetPicker
          value={preset}
          explain={picked}
          editing={Boolean(step)}
          currency={currency}
          onChange={pickPreset}
        />
        <Field label={t.name} error={errors.name}>
          {(props) => (
            <input
              {...props}
              // A saved goal opens on its name; a new one on the presets.
              data-autofocus={step ? true : undefined}
              className={inputClass}
              value={fill.name}
              onChange={(e) => change({ name: e.target.value })}
              placeholder={t.namePlaceholder}
              autoComplete="off"
            />
          )}
        </Field>
        <div className="grid gap-5 @min-[26rem]:grid-cols-2 @min-[26rem]:gap-4">
          <Field
            label={t.amount}
            hint={hasCost ? life.amountHint : undefined}
            error={errors.targetAmount}
          >
            {(props) => (
              <MoneyInput
                {...props}
                currency={currency}
                value={fill.amount}
                onChange={(e) => change({ amount: e.target.value })}
                placeholder={t.amountPlaceholder}
              />
            )}
          </Field>
          <Field
            label={hasCost ? life.eventDate : t.date}
            error={errors.targetDate}
          >
            {(props) => (
              <input
                {...props}
                type="date"
                className={inputClass}
                value={date}
                onChange={(e) => setDate(e.target.value)}
              />
            )}
          </Field>
        </div>
        <CostChangeField
          amount={fill.cost}
          direction={fill.direction}
          currency={currency}
          error={errors.monthlyCostChange}
          onAmount={(amount) => change({ cost: amount })}
          onDirection={(direction) => change({ direction })}
        />
        {preview && <EventImpact preview={preview} currency={currency} />}
        <div className="grid gap-5 border-t border-line pt-5 @min-[26rem]:auto-cols-fr @min-[26rem]:grid-flow-col @min-[26rem]:gap-4">
          {!nothingToSave && (
            <Field
              label={t.account}
              hint={t.accountHint}
              error={errors.accountId}
            >
              {(props) => (
                <select
                  {...props}
                  className={inputClass}
                  value={accountId}
                  onChange={(e) => setAccountId(e.target.value)}
                >
                  <option value="">{t.noAccount}</option>
                  {lostAccount && (
                    <option value={lostAccount}>
                      {t.unavailableAccount(step?.accountName ?? "")}
                    </option>
                  )}
                  {(accounts.data ?? []).map((a) => (
                    <option key={a.id} value={a.id}>
                      {t.accountOption(
                        a.name ?? "",
                        a.balance,
                        a.currency ?? currency,
                      )}
                    </option>
                  ))}
                </select>
              )}
            </Field>
          )}
          <Field label={t.where} hint={t.whereHint} error={errors.where}>
            {(props) => (
              <select
                {...props}
                className={inputClass}
                value={where}
                onChange={(e) => setWhere(e.target.value)}
              >
                <option value="">{t.before}</option>
                {unreached.map((r) => (
                  <option key={r.key} value={r.key}>
                    {t.after(r.name ?? r.key ?? "")}
                  </option>
                ))}
              </select>
            )}
          </Field>
        </div>
        <FormError message={requestError} />
        <div className="flex justify-end">
          <button
            type="submit"
            className={`${primaryButton} w-full sm:w-auto`}
            disabled={busy}
          >
            {step ? t.save : t.add}
          </button>
        </div>
      </form>
    </Modal>
  );
}
