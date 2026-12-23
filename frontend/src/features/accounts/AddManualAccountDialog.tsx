import { useState, type FormEvent } from "react";
import {
  useCreateManualAccount,
  useFindMatches,
  useSetBalance,
  type AccountMatch,
  type CreateManualAccount,
} from "@/features/accounts/api";
import { CheckboxField, Field, FormError } from "@/components/Field";
import {
  inputClass,
  primaryButton,
  secondaryButton,
} from "@/components/styles";
import { cleanApr, REMINDERS } from "@/features/accounts/form";
import { DEBT_TYPES, KINDS } from "@/lib/account-kinds";
import { Modal } from "@/components/Modal";
import { text } from "@/features/accounts/text";
import { fieldErrors, messageFor } from "@/lib/errors";
import { parseMoneyInput } from "@/lib/money";

type Errors = Record<string, string>;

/**
 * Adds a hand-entered account. Before creating it, asks the server for look-alikes; if there is
 * one, asks "Is this the same as {name}?" so nothing is counted twice.
 */
export function AddManualAccountDialog({
  onClose,
  onBack,
  initialKind = "cash",
  initialDebtType = "",
  initialPrivate = false,
}: {
  onClose: () => void;
  /** Set when a type list came first: the form's header shows a back arrow to it. */
  onBack?: () => void;
  /** The kind the form opens on, e.g. "debt" when it was opened from the Liabilities sections on Accounts. */
  initialKind?: string;
  /** The debt type the form opens on, e.g. "card" from the credit cards section's Add button. */
  initialDebtType?: string;
  /** The "Keep this account private" choice already made in the add pop-up. */
  initialPrivate?: boolean;
}) {
  const [name, setName] = useState("");
  const [institution, setInstitution] = useState("");
  const [kind, setKind] = useState(initialKind);
  const [balance, setBalance] = useState("");
  const [mask, setMask] = useState("");
  const [debtType, setDebtType] = useState(initialDebtType);
  const [apr, setApr] = useState("");
  const [minimumPayment, setMinimumPayment] = useState("");
  const [reminder, setReminder] = useState("monthly");
  const [keepPrivate, setKeepPrivate] = useState(initialPrivate);
  const [errors, setErrors] = useState<Errors>({});
  const [requestError, setRequestError] = useState<string | null>(null);
  // The account to create and the existing one it might duplicate, while the question is up.
  const [pending, setPending] = useState<{
    request: CreateManualAccount;
    match: AccountMatch;
  } | null>(null);

  const findMatches = useFindMatches();
  const create = useCreateManualAccount();
  const setExistingBalance = useSetBalance();
  const busy =
    findMatches.isPending || create.isPending || setExistingBalance.isPending;
  const isDebt = kind === "debt";

  /**
   * Field errors send the user back to the form to fix them; anything else is shown where the
   * user is (the form, or next to the duplicate question).
   */
  const showError = (error: unknown) => {
    const byField = fieldErrors(error);
    const hasFieldErrors = Object.keys(byField).length > 0;
    if (hasFieldErrors) setPending(null);
    setErrors(byField);
    setRequestError(hasFieldErrors ? null : messageFor(error));
  };

  /** The request from the form, or null after showing what needs fixing. */
  const readForm = (): CreateManualAccount | null => {
    const found: Errors = {};
    const amount = parseMoneyInput(balance);
    const payment = minimumPayment.trim()
      ? parseMoneyInput(minimumPayment)
      : "";
    if (!name.trim()) found.name = text.form.nameRequired;
    if (amount === null) found.balance = text.form.invalidAmount;
    if (isDebt && !debtType) found.debtType = text.form.debtTypeRequired;
    if (isDebt && !cleanApr(apr)) found.apr = text.form.aprRequired;
    if (isDebt && payment === null)
      found.minimumPayment = text.form.invalidAmount;
    setErrors(found);
    setRequestError(null);
    if (Object.keys(found).length > 0 || amount === null) return null;
    return {
      name: name.trim(),
      institutionName: institution.trim() || undefined,
      mask: mask.trim() || undefined,
      kind,
      balance: amount,
      debtType: isDebt ? debtType : undefined,
      apr: isDebt ? cleanApr(apr) : undefined,
      minimumPayment: isDebt && payment ? payment : undefined,
      updateReminder: reminder,
      visibility: keepPrivate ? "private" : "shared",
    };
  };

  const createAccount = async (request: CreateManualAccount) => {
    try {
      await create.mutateAsync(request);
      onClose();
    } catch (error) {
      showError(error);
    }
  };

  const onSubmit = async (event: FormEvent) => {
    event.preventDefault();
    const request = readForm();
    if (!request) return;
    try {
      const matches = await findMatches.mutateAsync(request);
      if (matches.length > 0) {
        setRequestError(null);
        setPending({ request, match: matches[0] });
        return;
      }
    } catch (error) {
      showError(error);
      return;
    }
    await createAccount(request);
  };

  const onSame = async () => {
    if (!pending?.match.id) return;
    try {
      await setExistingBalance.mutateAsync({
        id: pending.match.id,
        balance: pending.request.balance,
      });
      onClose();
    } catch (error) {
      showError(error);
    }
  };

  if (pending) {
    return (
      // Its own key: switching views mounts a fresh Modal, which moves focus into the new content.
      <Modal
        key="question"
        title={text.add.duplicateQuestion(pending.match.name ?? "")}
        onClose={onClose}
      >
        <p className="text-sm text-ink/70">{text.add.duplicateHint}</p>
        <FormError message={requestError} />
        <div className="mt-6 flex justify-end gap-3">
          <button
            type="button"
            className={secondaryButton}
            disabled={busy}
            onClick={() => void createAccount(pending.request)}
          >
            {text.add.no}
          </button>
          <button
            type="button"
            className={primaryButton}
            disabled={busy}
            onClick={() => void onSame()}
          >
            {text.add.yes}
          </button>
        </div>
      </Modal>
    );
  }

  return (
    <Modal
      key="form"
      title={text.add.title}
      onClose={onClose}
      hints={{ enter: text.add.enterHint }}
      back={onBack && { label: text.form.back, onClick: onBack }}
    >
      <form noValidate onSubmit={onSubmit} className="flex flex-col gap-4">
        <Field label={text.form.name} error={errors.name}>
          {(props) => (
            <input
              {...props}
              className={inputClass}
              value={name}
              onChange={(e) => setName(e.target.value)}
              autoComplete="off"
            />
          )}
        </Field>
        <Field
          label={text.form.institution}
          hint={text.form.institutionHint}
          error={errors.institutionName}
        >
          {(props) => (
            <input
              {...props}
              className={inputClass}
              value={institution}
              onChange={(e) => setInstitution(e.target.value)}
              autoComplete="off"
            />
          )}
        </Field>
        <Field
          label={text.form.last4}
          hint={text.form.last4Hint}
          error={errors.mask}
        >
          {(props) => (
            <input
              {...props}
              className={inputClass}
              value={mask}
              onChange={(e) => setMask(e.target.value)}
              inputMode="numeric"
              maxLength={4}
              autoComplete="off"
            />
          )}
        </Field>
        <Field label={text.form.kind} error={errors.kind}>
          {(props) => (
            <select
              {...props}
              className={inputClass}
              value={kind}
              onChange={(e) => setKind(e.target.value)}
            >
              {KINDS.map((k) => (
                <option key={k} value={k}>
                  {text.kinds[k]}
                </option>
              ))}
            </select>
          )}
        </Field>
        <Field
          label={text.form.balance}
          hint={isDebt ? text.form.balanceHint : undefined}
          error={errors.balance}
        >
          {(props) => (
            <input
              {...props}
              className={inputClass}
              value={balance}
              onChange={(e) => setBalance(e.target.value)}
              inputMode="decimal"
              autoComplete="off"
            />
          )}
        </Field>
        {isDebt && (
          <>
            <Field label={text.form.debtType} error={errors.debtType}>
              {(props) => (
                <select
                  {...props}
                  className={inputClass}
                  value={debtType}
                  onChange={(e) => setDebtType(e.target.value)}
                >
                  <option value="">{text.form.debtTypeChoose}</option>
                  {DEBT_TYPES.map((d) => (
                    <option key={d} value={d}>
                      {text.debtTypes[d]}
                    </option>
                  ))}
                </select>
              )}
            </Field>
            <Field label={text.form.apr} error={errors.apr}>
              {(props) => (
                <input
                  {...props}
                  className={inputClass}
                  value={apr}
                  onChange={(e) => setApr(e.target.value)}
                  inputMode="decimal"
                  autoComplete="off"
                />
              )}
            </Field>
            <Field
              label={text.form.minimumPayment}
              error={errors.minimumPayment}
            >
              {(props) => (
                <input
                  {...props}
                  className={inputClass}
                  value={minimumPayment}
                  onChange={(e) => setMinimumPayment(e.target.value)}
                  inputMode="decimal"
                  autoComplete="off"
                />
              )}
            </Field>
          </>
        )}
        <Field label={text.form.reminder} error={errors.updateReminder}>
          {(props) => (
            <select
              {...props}
              className={inputClass}
              value={reminder}
              onChange={(e) => setReminder(e.target.value)}
            >
              {REMINDERS.map((r) => (
                <option key={r} value={r}>
                  {text.reminders[r]}
                </option>
              ))}
            </select>
          )}
        </Field>
        <CheckboxField
          label={text.keepPrivate.label}
          hints={[text.keepPrivate.hint]}
          checked={keepPrivate}
          onChange={setKeepPrivate}
        />
        <FormError message={requestError} />
        <div className="mt-2 flex justify-end gap-3">
          <button type="submit" className={primaryButton} disabled={busy}>
            {busy ? text.add.checking : text.add.submit}
          </button>
        </div>
      </form>
    </Modal>
  );
}
