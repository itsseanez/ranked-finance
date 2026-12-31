import { useState, type FormEvent } from "react";
import { Field, FormError } from "@/components/Field";
import { Modal } from "@/components/Modal";
import { inputClass, primaryButton } from "@/components/styles";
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
import type { RankView } from "@/lib/ranks";

type Errors = Record<string, string>;

/** The goal being edited, and the gap it sits in. */
export type EditedGoal = { step: PlanStep; afterRank: string | null };

/** Past any gap's length: the server clamps it, so the goal goes to the end. */
const END = 2147483647;

/**
 * Adds or edits a personal goal: its name and amount, an optional date and account, and the gap
 * it sits in. Field errors from the server show on their fields.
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
  const reached = new Set(plan.reached ?? []);
  const unreached = ladder.filter((r) => r.key && !reached.has(r.key));
  // "" is before everything. A goal in the leading gap shows there too, after the reached ranks.
  const startWhere = goal
    ? unreached.some((r) => r.key === goal.afterRank)
      ? (goal.afterRank ?? "")
      : ""
    : (unreached[0]?.key ?? "");

  const [name, setName] = useState(step?.name ?? "");
  const [amount, setAmount] = useState(step?.target ?? "");
  const [date, setDate] = useState(step?.targetDate ?? "");
  const [accountId, setAccountId] = useState(step?.accountId ?? "");
  const [where, setWhere] = useState(startWhere);
  const [errors, setErrors] = useState<Errors>({});
  const [requestError, setRequestError] = useState<string | null>(null);

  const accounts = useGoalAccounts();
  const create = useCreateGoal();
  const update = useUpdateGoal();
  const move = useMoveGoal();
  const busy = create.isPending || update.isPending || move.isPending;
  // The goal's account may have closed or become the emergency fund: it still shows as its
  // current choice, though it can't be picked again once changed.
  const lostAccount =
    step?.accountId &&
    accounts.data &&
    !accounts.data.some((a) => a.id === step.accountId)
      ? step.accountId
      : null;

  const showError = (error: unknown) => {
    const byField = fieldErrors(error);
    if (byField.afterRank) byField.where = byField.afterRank;
    setErrors(byField);
    setRequestError(Object.keys(byField).length > 0 ? null : messageFor(error));
  };

  const save = async (targetAmount: string) => {
    if (!step?.id) {
      await create.mutateAsync({
        name: name.trim(),
        targetAmount,
        targetDate: date || undefined,
        accountId: accountId || undefined,
        afterRank: where || undefined,
      });
      return;
    }
    await update.mutateAsync({
      id: step.id,
      name: name.trim(),
      targetAmount,
      targetDate: date || undefined,
      clearTargetDate: !date && step.targetDate ? true : undefined,
      // Only a changed account is sent: the one it has may have closed since, and the server
      // checks any account it's sent.
      accountId:
        accountId && accountId !== step.accountId ? accountId : undefined,
      clearAccount: !accountId && step.accountId ? true : undefined,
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

  const onSubmit = async (event: FormEvent) => {
    event.preventDefault();
    const found: Errors = {};
    const targetAmount = parseMoneyInput(amount);
    if (!name.trim()) found.name = text.goals.dialog.nameRequired;
    if (targetAmount === null)
      found.targetAmount = text.goals.dialog.amountRequired;
    setErrors(found);
    setRequestError(null);
    if (Object.keys(found).length > 0 || targetAmount === null) return;
    try {
      await save(targetAmount);
      onClose();
    } catch (error) {
      showError(error);
    }
  };

  const t = text.goals.dialog;
  return (
    <Modal
      title={step ? t.editTitle : t.addTitle}
      onClose={onClose}
      hints={{ enter: t.enterHint }}
    >
      <form noValidate onSubmit={onSubmit} className="flex flex-col gap-4">
        <Field label={t.name} error={errors.name}>
          {(props) => (
            <input
              {...props}
              className={inputClass}
              value={name}
              onChange={(e) => setName(e.target.value)}
              placeholder={t.namePlaceholder}
              autoComplete="off"
            />
          )}
        </Field>
        <Field label={t.amount} error={errors.targetAmount}>
          {(props) => (
            <input
              {...props}
              className={inputClass}
              value={amount}
              onChange={(e) => setAmount(e.target.value)}
              placeholder={t.amountPlaceholder}
              inputMode="decimal"
              autoComplete="off"
            />
          )}
        </Field>
        <Field label={t.date} error={errors.targetDate}>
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
        <Field label={t.account} hint={t.accountHint} error={errors.accountId}>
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
                    a.currency ?? plan.currency ?? "USD",
                  )}
                </option>
              ))}
            </select>
          )}
        </Field>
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
        <FormError message={requestError} />
        <div className="mt-2 flex justify-end gap-3">
          <button type="submit" className={primaryButton} disabled={busy}>
            {step ? t.save : t.add}
          </button>
        </div>
      </form>
    </Modal>
  );
}
