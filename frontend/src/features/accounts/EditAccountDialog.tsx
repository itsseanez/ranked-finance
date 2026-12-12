import { useState, type FormEvent } from "react";
import {
  fieldErrors,
  useAccounts,
  useUpdateAccount,
  type Account,
  type UpdateAccount,
} from "@/features/accounts/api";
import { CheckboxField, Field, FormError } from "@/components/Field";
import { KindSelect } from "@/components/KindSelect";
import {
  inputClass,
  primaryButton,
  secondaryButton,
} from "@/components/styles";
import { cleanApr, REMINDERS } from "@/features/accounts/form";
import { Modal } from "@/components/Modal";
import { text } from "@/features/accounts/text";
import { DEBT_TYPES } from "@/lib/account-kinds";
import { messageFor } from "@/lib/errors";
import { parseMoneyInput } from "@/lib/money";

/** "apr" is the "Enter APR" badge: the interest rate on its own. */
type Mode = "rename" | "details" | "apr";

/** "8950.00" → "8950", "8950.50" → "8950.50": a starting value for an amount input. */
const plainAmount = (value: string | undefined) =>
  value ? value.replace(/\.00$/, "") : "";

/**
 * A contribution as the server should get it: "" for blank or zero (the server stores that as
 * none; a stored 0 would replace the detected transfers), the parsed amount otherwise, null when
 * it isn't an amount.
 */
const contributionOf = (value: string) => {
  const amount = value.trim() ? parseMoneyInput(value) : "";
  return amount !== null && Number(amount) === 0 ? "" : amount;
};

/**
 * Rename (the name only), Edit details, or the interest rate alone. A hand-entered account's
 * details are its institution, last 4, reminder, and a debt's rate and payment; a linked account's
 * are its type and a debt's rate (everything else comes from the bank).
 */
export function EditAccountDialog({
  account,
  mode,
  onClose,
}: {
  account: Account;
  mode: Mode;
  onClose: () => void;
}) {
  const linked = account.source !== "manual";
  const [kind, setKind] = useState(account.kind ?? "cash");
  // A linked account's type can change here, and a debt asks for its rate.
  const isDebt = (linked ? kind : account.kind) === "debt";
  const effectiveKind = linked ? kind : account.kind;
  const isCash = effectiveKind === "cash";
  const isProperty = effectiveKind === "property";
  const isInvesting = ["investment", "retirement", "hsa"].includes(
    effectiveKind ?? "",
  );
  const [debtType, setDebtType] = useState(account.debtType ?? "other");
  const [paysInFull, setPaysInFull] = useState(account.paysInFull ?? false);
  const [emergencyFund, setEmergencyFund] = useState(
    account.emergencyFund ?? false,
  );
  const [primaryResidence, setPrimaryResidence] = useState(
    account.primaryResidence ?? false,
  );
  const [linkedLoanId, setLinkedLoanId] = useState(account.linkedLoanId ?? "");
  const [contribution, setContribution] = useState(
    plainAmount(account.monthlyContribution),
  );
  const isRetirement = effectiveKind === "retirement";
  const [roth, setRoth] = useState(account.taxTreatment === "roth");
  const isCard = isDebt && debtType === "card";
  const [name, setName] = useState(account.name ?? "");
  const [institution, setInstitution] = useState(account.institutionName ?? "");
  const [mask, setMask] = useState(account.mask ?? "");
  const [apr, setApr] = useState(account.apr ?? "");
  const [minimumPayment, setMinimumPayment] = useState(
    plainAmount(account.minimumPayment),
  );
  const [reminder, setReminder] = useState(account.updateReminder ?? "monthly");
  const [errors, setErrors] = useState<Record<string, string>>({});
  const [requestError, setRequestError] = useState<string | null>(null);
  const update = useUpdateAccount();
  const showLoanChoice = isProperty && account.closedOn == null;
  const { data: allAccounts } = useAccounts();
  // Open non-card debts no open property links, plus this property's own loan.
  const loanOptions = (Array.isArray(allAccounts) ? allAccounts : []).filter(
    (a) =>
      a.id === account.linkedLoanId ||
      (a.kind === "debt" &&
        a.debtType !== "card" &&
        a.closedOn == null &&
        !allAccounts?.some(
          (other) =>
            other.id !== account.id &&
            other.closedOn == null &&
            other.linkedLoanId === a.id,
        )),
  );

  /**
   * Adds the rank switches that changed to the request. Returns false after showing an error.
   * Only what changed is sent (null on the server means unchanged); a blank contribution is sent
   * as "", which the server stores as no contribution.
   */
  const addSwitches = (changes: UpdateAccount): boolean => {
    if (isDebt && debtType !== account.debtType) changes.debtType = debtType;
    if (isCard && paysInFull !== (account.paysInFull ?? false)) {
      changes.paysInFull = paysInFull;
    }
    if (isCash && emergencyFund !== (account.emergencyFund ?? false)) {
      changes.emergencyFund = emergencyFund;
    }
    if (
      isProperty &&
      primaryResidence !== (account.primaryResidence ?? false)
    ) {
      changes.primaryResidence = primaryResidence;
    }
    if (
      showLoanChoice &&
      linkedLoanId &&
      linkedLoanId !== account.linkedLoanId
    ) {
      changes.linkedLoanId = linkedLoanId;
    }
    if (isRetirement && roth !== (account.taxTreatment === "roth")) {
      changes.taxTreatment = roth ? "roth" : "pre_tax";
    }
    if (isInvesting) {
      const amount = contributionOf(contribution);
      if (amount === null) {
        setErrors({ monthlyContribution: text.form.invalidAmount });
        return false;
      }
      // A stored none and a typed 0 or blank are the same state, so nothing is sent.
      if (
        amount !== (contributionOf(account.monthlyContribution ?? "") ?? "")
      ) {
        changes.monthlyContribution = amount;
      }
    }
    return true;
  };

  const readForm = (): UpdateAccount | null => {
    if (mode === "rename") {
      if (!name.trim()) {
        setErrors({ name: text.form.nameRequired });
        return null;
      }
      return { name: name.trim() };
    }
    if (mode === "apr") return readRateAndKind();
    if (linked) {
      const changes = readRateAndKind();
      return changes && addSwitches(changes) ? changes : null;
    }
    const changes: UpdateAccount = {
      // A blank institution clears it; the account then gets a card of its own.
      institutionName: institution.trim(),
      updateReminder: reminder,
      mask: mask.trim(),
    };
    if (isDebt) {
      if (!cleanApr(apr)) {
        setErrors({ apr: text.form.aprRequired });
        return null;
      }
      const payment = minimumPayment.trim()
        ? parseMoneyInput(minimumPayment)
        : "";
      if (payment === null) {
        setErrors({ minimumPayment: text.form.invalidAmount });
        return null;
      }
      changes.apr = cleanApr(apr);
      changes.minimumPayment = payment; // "" clears it
    }
    return addSwitches(changes) ? changes : null;
  };

  /** The "apr" mode, and a linked account's details: the kind if it changed, and the rate. */
  const readRateAndKind = (): UpdateAccount | null => {
    const changes: UpdateAccount = {};
    // Saving an unconfirmed kind confirms it, even unchanged.
    if (
      linked &&
      mode === "details" &&
      (kind !== account.kind || account.kindConfirmed === false)
    ) {
      changes.kind = kind;
    }
    if (isDebt) {
      // A hand-entered debt always needs a rate; a linked one may wait for it (the badge asks).
      if (!cleanApr(apr) && (!linked || mode === "apr")) {
        setErrors({ apr: text.form.aprRequired });
        return null;
      }
      if (cleanApr(apr)) changes.apr = cleanApr(apr);
    }
    return changes;
  };

  const onSubmit = (event: FormEvent) => {
    event.preventDefault();
    setErrors({});
    setRequestError(null);
    const changes = readForm();
    if (!changes || !account.id) return;
    // Nothing changed (a linked account's details, say): close without a request.
    if (Object.keys(changes).length === 0) {
      onClose();
      return;
    }
    update.mutate(
      { id: account.id, changes },
      {
        onSuccess: onClose,
        onError: (error) => {
          const byField = fieldErrors(error);
          setErrors(byField);
          setRequestError(
            Object.keys(byField).length > 0 ? null : messageFor(error),
          );
        },
      },
    );
  };

  const aprField = (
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
  );

  const switchFields = (
    <>
      {isDebt && (
        <Field label={text.form.debtType} error={errors.debtType}>
          {(props) => (
            <select
              {...props}
              className={inputClass}
              value={debtType}
              onChange={(e) => setDebtType(e.target.value)}
            >
              {DEBT_TYPES.map((d) => (
                <option key={d} value={d}>
                  {text.debtTypes[d]}
                </option>
              ))}
            </select>
          )}
        </Field>
      )}
      {isCard && (
        <CheckboxField
          label={text.form.paysInFull}
          hints={[
            text.form.paysInFullHint,
            ...(linked ? [text.form.paysInFullLinkedHint] : []),
          ]}
          error={errors.paysInFull}
          checked={paysInFull}
          onChange={setPaysInFull}
        />
      )}
      {isCash && (
        <CheckboxField
          label={text.form.emergencyFund}
          hints={[text.form.emergencyFundHint]}
          error={errors.emergencyFund}
          checked={emergencyFund}
          onChange={setEmergencyFund}
        />
      )}
      {isProperty && (
        <CheckboxField
          label={text.form.primaryResidence}
          hints={[text.form.primaryResidenceHint]}
          error={errors.primaryResidence}
          checked={primaryResidence}
          onChange={setPrimaryResidence}
        />
      )}
      {showLoanChoice && (
        <Field label={text.form.linkedLoan} error={errors.linkedLoanId}>
          {(props) => (
            <select
              {...props}
              className={inputClass}
              value={linkedLoanId}
              onChange={(e) => setLinkedLoanId(e.target.value)}
            >
              {!account.linkedLoanId && (
                <option value="">{text.form.chooseLoan}</option>
              )}
              {loanOptions.map((loan) => (
                <option key={loan.id} value={loan.id}>
                  {loan.name}
                </option>
              ))}
            </select>
          )}
        </Field>
      )}
      {isRetirement && (
        <CheckboxField
          label={text.form.roth}
          hints={[text.form.rothHint]}
          error={errors.taxTreatment}
          checked={roth}
          onChange={setRoth}
        />
      )}
      {isInvesting && (
        <Field
          label={text.form.monthlyContribution}
          hint={text.form.monthlyContributionHint}
          error={errors.monthlyContribution}
        >
          {(props) => (
            <input
              {...props}
              className={inputClass}
              value={contribution}
              onChange={(e) => setContribution(e.target.value)}
              inputMode="decimal"
              autoComplete="off"
            />
          )}
        </Field>
      )}
    </>
  );

  return (
    <Modal
      title={
        mode === "rename"
          ? text.rename.title
          : mode === "apr"
            ? text.edit.aprTitle(account.name ?? "")
            : text.edit.title
      }
      onClose={onClose}
    >
      <form noValidate onSubmit={onSubmit} className="flex flex-col gap-4">
        {mode === "rename" ? (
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
        ) : mode === "apr" ? (
          aprField
        ) : linked ? (
          <>
            <Field label={text.form.kind} error={errors.kind}>
              {(props) => (
                <KindSelect
                  {...props}
                  className={inputClass}
                  value={kind}
                  onChange={setKind}
                />
              )}
            </Field>
            {isDebt && aprField}
            {switchFields}
          </>
        ) : (
          <>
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
            {isDebt && (
              <>
                {aprField}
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
            {switchFields}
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
          </>
        )}
        <FormError message={requestError} />
        <div className="mt-2 flex justify-end gap-3">
          <button type="button" className={secondaryButton} onClick={onClose}>
            {text.form.cancel}
          </button>
          <button
            type="submit"
            className={primaryButton}
            disabled={update.isPending}
          >
            {update.isPending ? text.form.saving : text.form.save}
          </button>
        </div>
      </form>
    </Modal>
  );
}
