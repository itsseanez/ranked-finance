import { ChevronDown } from "lucide-react";
import {
  useEffect,
  useId,
  useRef,
  useState,
  type ComponentProps,
  type FormEvent,
} from "react";
import { Field, FormError } from "@/components/Field";
import { Modal } from "@/components/Modal";
import { ghostButton, inputClass, primaryButton } from "@/components/styles";
import {
  currencySign,
  editableAmount,
  estimatedShift,
  hasRange,
  incomeText,
  payType,
  payTypes,
  schedules,
  steadyMonthly,
  toCents,
} from "@/features/plan/income-text";
import { fieldErrors, messageFor } from "@/lib/errors";
import { useHouseholdPeople } from "@/lib/household-size";
import { formatDate, formatMoney, parseMoneyInput } from "@/lib/money";
import {
  useCreateIncomeSource,
  useIncomeAccounts,
  useUpdateIncomeSource,
  type IncomeProposal,
  type IncomeSource,
} from "@/lib/plan";

const t = incomeText.dialog;
/** The server's limit. */
const NAME_LIMIT = 80;

type Errors = Record<string, string>;
/** The fields that show their own error; any other field's error shows above the button. */
const shownFields = new Set([
  "name",
  "type",
  "schedule",
  "plannedAmount",
  "rangeLow",
  "rangeHigh",
  "extraShiftAmount",
  "accountId",
  "earnerUserId",
]);

type Chip = { key: string; label: string };

/** Pick-one chips on native radio buttons, each with a dot that fills, so the choice isn't only a color. */
function Chips({
  name,
  chips,
  value,
  onChange,
  describedBy,
  invalid,
}: {
  name: string;
  chips: Chip[];
  value: string;
  onChange: (key: string) => void;
  describedBy?: string;
  invalid?: boolean;
}) {
  const focusIndex = Math.max(
    0,
    chips.findIndex((chip) => chip.key === value),
  );
  return (
    <div className="flex flex-wrap gap-2">
      {chips.map((chip, index) => (
        <label
          key={chip.key}
          className="inline-flex h-9 cursor-pointer items-center gap-2 rounded-full border border-line bg-card pr-3.5 pl-2.5 text-sm font-medium transition-colors duration-150 hover:border-ink/30 has-checked:border-accent has-checked:bg-accent-tint has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-accent motion-reduce:transition-none"
        >
          <input
            type="radio"
            name={name}
            value={chip.key}
            checked={value === chip.key}
            onChange={() => onChange(chip.key)}
            aria-describedby={describedBy}
            data-invalid={invalid && index === focusIndex ? "true" : undefined}
            className="peer sr-only"
          />
          <span
            aria-hidden
            className="size-3.5 rounded-full border border-ink/50 bg-card peer-checked:border-4 peer-checked:border-accent"
          />
          {chip.label}
        </label>
      ))}
    </div>
  );
}

const legendClass = "mb-2 text-sm font-medium";

/** How it pays, under Fixed and Variable, which decide how the amount is planned. */
function TypeField({
  value,
  onChange,
  error,
}: {
  value: string;
  onChange: (key: string) => void;
  error?: string;
}) {
  const id = useId();
  const groups = [
    { label: incomeText.fixed, chips: payTypes.filter((p) => !p.variable) },
    { label: incomeText.variable, chips: payTypes.filter((p) => p.variable) },
  ];
  return (
    <fieldset
      className="m-0 min-w-0 border-0 p-0"
      aria-describedby={error && `${id}-error`}
    >
      <legend className={legendClass}>{t.type}</legend>
      <div className="flex flex-col gap-3">
        {groups.map(({ label, chips }) => (
          <div key={label} className="flex items-start gap-3">
            <span
              id={`${id}-${label}`}
              className="w-14 shrink-0 pt-2.5 text-xs text-ink/70"
            >
              {label}
            </span>
            <Chips
              name={id}
              chips={chips}
              value={value}
              onChange={onChange}
              describedBy={`${id}-${label}`}
              invalid={Boolean(error)}
            />
          </div>
        ))}
      </div>
      {error && (
        <p id={`${id}-error`} className="mt-1.5 text-sm text-debt">
          {error}
        </p>
      )}
    </fieldset>
  );
}

function ScheduleField({
  value,
  onChange,
  error,
}: {
  value: string;
  onChange: (key: string) => void;
  error?: string;
}) {
  const id = useId();
  return (
    <fieldset
      className="m-0 min-w-0 border-0 p-0"
      aria-describedby={error && `${id}-error`}
    >
      <legend className={legendClass}>{t.schedule}</legend>
      <Chips
        name={id}
        chips={schedules}
        value={value}
        onChange={onChange}
        invalid={Boolean(error)}
      />
      {error && (
        <p id={`${id}-error`} className="mt-1.5 text-sm text-debt">
          {error}
        </p>
      )}
    </fieldset>
  );
}

/** A money input with the currency's sign inside its front edge. */
function MoneyInput({
  currency,
  ...props
}: { currency: string } & ComponentProps<"input">) {
  const sign = currencySign(currency);
  return (
    <div className="relative">
      <span
        aria-hidden
        className="pointer-events-none absolute inset-y-0 left-3 flex items-center text-[15px] text-ink/70"
      >
        {sign}
      </span>
      <input
        {...props}
        inputMode="decimal"
        autoComplete="off"
        className={`${inputClass} tabular-nums`}
        style={{ paddingLeft: `calc(1.125rem + ${sign.length}ch)` }}
      />
    </div>
  );
}

/** What the plan would count on each month, following the amount and schedule as they change. */
function SteadyPreview({
  amount,
  type,
  schedule,
  currency,
}: {
  /** Null until the amount typed is a real one. */
  amount: string | null;
  type: string;
  schedule: string;
  currency: string;
}) {
  return (
    <div className="rounded-xl border border-line bg-accent-tint p-4">
      <div className="flex flex-wrap items-center justify-between gap-x-3 gap-y-1">
        <p className="text-xs font-semibold text-ink/70">{t.steady}</p>
        {amount && (
          <span className="text-xs font-medium text-ink/80 tabular-nums">
            {t.steadyMath(schedule, formatMoney(amount, currency))}
          </span>
        )}
      </div>
      <p aria-live="polite" className="mt-1">
        {amount ? (
          <>
            <span className="text-2xl font-bold tracking-tight tabular-nums">
              {formatMoney(steadyMonthly(amount, schedule), currency)}
            </span>
            <span className="text-sm text-ink/70">
              {incomeText.perMonthShort}
            </span>
          </>
        ) : (
          <span className="flex min-h-8 items-center text-sm text-ink/70">
            {t.steadyEmpty}
          </span>
        )}
      </p>
      <p className="mt-1.5 text-xs leading-relaxed text-ink/70">
        {t.extraNote(type, schedule)}
      </p>
    </div>
  );
}

/** A typed amount, or null when it isn't one the server takes. */
function amountOf(value: string, zeroAllowed = false): string | null {
  const amount = parseMoneyInput(value);
  if (amount === null) return null;
  const cents = toCents(amount);
  return cents > 0 || (zeroAllowed && cents === 0) ? amount : null;
}

/**
 * Adds an income source, edits one, or confirms one the deposits suggest. It shows what the plan
 * will count on each month while you type. Field errors from the server show on their fields.
 */
export function IncomeSourceDialog({
  source,
  proposal,
  currency,
  onClose,
}: {
  /** The source to edit. */
  source?: IncomeSource;
  /** The suggestion to confirm; it fills the form in. */
  proposal?: IncomeProposal;
  currency: string;
  onClose: () => void;
}) {
  const from = {
    name: source?.name ?? proposal?.suggestedName ?? "",
    type: source?.type ?? proposal?.type ?? "salary",
    schedule: source?.schedule ?? proposal?.schedule ?? "biweekly",
    amount: source?.plannedAmount ?? proposal?.suggestedPlannedAmount,
    accountId: source?.accountId ?? proposal?.accountId ?? "",
    accountName: source?.accountName ?? proposal?.accountName,
  };
  // Fixed pay with small tax or rounding jitter isn't variable: don't pre-fill a range for it.
  const range =
    source ??
    (proposal &&
    payType(proposal.type).variable &&
    hasRange(proposal.rangeLow, proposal.rangeHigh)
      ? proposal
      : undefined);

  const [name, setName] = useState(from.name);
  const [type, setType] = useState(from.type);
  const [schedule, setSchedule] = useState(from.schedule);
  const [amount, setAmount] = useState(editableAmount(from.amount));
  const [low, setLow] = useState(editableAmount(range?.rangeLow));
  const [high, setHigh] = useState(editableAmount(range?.rangeHigh));
  const [shift, setShift] = useState(editableAmount(source?.extraShiftAmount));
  const [accountId, setAccountId] = useState(from.accountId);
  const [earnerId, setEarnerId] = useState(source?.earnerUserId ?? "");
  const { variable, extraWork, showExtraField, allowsExtraWork } =
    payType(type);
  // The fields a type doesn't need wait behind a button, unless they hold something.
  const [more, setMore] = useState(
    (!variable && Boolean(low || high)) ||
      (allowsExtraWork && !showExtraField && Boolean(shift)),
  );
  const [errors, setErrors] = useState<Errors>({});
  const [requestError, setRequestError] = useState<string | null>(null);
  const form = useRef<HTMLFormElement>(null);
  const moreId = useId();

  const accounts = useIncomeAccounts();
  const { people } = useHouseholdPeople();
  const create = useCreateIncomeSource();
  const update = useUpdateIncomeSource();
  const busy = create.isPending || update.isPending;

  // A refused save moves focus to the first field to fix.
  useEffect(() => {
    if (Object.keys(errors).length > 0)
      form.current
        ?.querySelector<HTMLElement>(
          '[aria-invalid="true"], [data-invalid="true"]',
        )
        ?.focus();
  }, [errors]);

  const planned = amountOf(amount);
  const showRange = variable || more;
  const showShift = allowsExtraWork && (showExtraField || more);
  const canExpandMore = !variable || (allowsExtraWork && !showExtraField);
  const moreFilled =
    (!variable && Boolean(low || high)) ||
    (allowsExtraWork && !showExtraField && Boolean(shift));
  const estimate =
    extraWork && planned
      ? formatMoney(estimatedShift(planned, schedule), currency)
      : null;
  // The account it has may have closed, or the list may still be loading: it stays the choice.
  const listed = (accounts.data ?? []).some((a) => a.id === from.accountId);
  const missingAccount = from.accountId && !listed ? from.accountId : null;
  const earnerLeft =
    source?.earnerUserId && !people.some((p) => p.id === source.earnerUserId)
      ? source.earnerUserId
      : null;

  const changeType = (key: string) => {
    const next = payType(key);
    // Keep any filled field visible when switching to a type that tucks it behind the toggle.
    if (
      (!next.variable && Boolean(low || high)) ||
      (next.allowsExtraWork && !next.showExtraField && Boolean(shift))
    )
      setMore(true);
    else if (!next.allowsExtraWork && next.variable) setMore(false);
    setType(key);
  };

  const validate = () => {
    const found: Errors = {};
    if (!name.trim()) found.name = t.nameRequired;
    if (!planned) found.plannedAmount = t.amountRequired;
    const rangeLow = amountOf(low, true);
    const rangeHigh = amountOf(high, true);
    if (low.trim() || high.trim()) {
      if (!low.trim()) found.rangeLow = t.rangeBoth;
      else if (!rangeLow) found.rangeLow = t.rangeAmount;
      if (!high.trim()) found.rangeHigh = t.rangeBoth;
      else if (!rangeHigh) found.rangeHigh = t.rangeAmount;
      if (rangeLow && rangeHigh && toCents(rangeLow) > toCents(rangeHigh))
        found.rangeLow = t.rangeOrder;
    }
    const extraShift = allowsExtraWork ? amountOf(shift) : null;
    if (allowsExtraWork && shift.trim() && !extraShift)
      found.extraShiftAmount = t.amountRequired;
    return { found, rangeLow, rangeHigh, extraShift };
  };

  const onSubmit = async (event: FormEvent) => {
    event.preventDefault();
    if (busy) return;
    const { found, rangeLow, rangeHigh, extraShift } = validate();
    setErrors(found);
    setRequestError(null);
    if (Object.keys(found).length > 0 || !planned) return;
    const body = {
      name: name.trim(),
      type,
      schedule,
      plannedAmount: planned,
      rangeLow: rangeLow ?? undefined,
      rangeHigh: rangeHigh ?? undefined,
      extraShiftAmount: extraShift ?? undefined,
    };
    try {
      if (source?.id)
        await update.mutateAsync({
          id: source.id,
          ...body,
          clearRange:
            !rangeLow &&
            !rangeHigh &&
            (source.rangeLow != null || source.rangeHigh != null)
              ? true
              : undefined,
          clearExtraShiftAmount:
            !extraShift && source.extraShiftAmount != null ? true : undefined,
          // Only a changed account or person is sent: the one it has may have closed or left.
          accountId:
            accountId && accountId !== source.accountId ? accountId : undefined,
          clearAccount: !accountId && source.accountId ? true : undefined,
          earnerUserId:
            earnerId && earnerId !== source.earnerUserId ? earnerId : undefined,
          clearEarner: !earnerId && source.earnerUserId ? true : undefined,
        });
      else
        await create.mutateAsync({
          ...body,
          accountId: accountId || undefined,
          earnerUserId: earnerId || undefined,
          matchMerchantKey: proposal?.merchantKey,
        });
      onClose();
    } catch (error) {
      const byField = fieldErrors(error);
      const unshown = Object.keys(byField).find((f) => !shownFields.has(f));
      // An error on a field behind the button opens it.
      if (byField.rangeLow || byField.rangeHigh || byField.extraShiftAmount)
        setMore(true);
      setErrors(byField);
      setRequestError(
        unshown
          ? byField[unshown]
          : Object.keys(byField).length > 0
            ? null
            : messageFor(error),
      );
    }
  };

  return (
    <Modal
      wide
      title={source ? t.editTitle : proposal ? t.confirmTitle : t.addTitle}
      subtitle={
        proposal && (
          <p className="mt-1 text-sm text-ink/70">
            {incomeText.proposals.deposits(
              proposal.depositCount ?? 0,
              proposal.lastDepositDate
                ? formatDate(proposal.lastDepositDate)
                : null,
            )}
            {". "}
            {t.matched}
          </p>
        )
      }
      onClose={onClose}
      hints={{ enter: t.enterHint }}
    >
      <form
        ref={form}
        noValidate
        onSubmit={onSubmit}
        className="@container flex flex-col gap-5"
      >
        <Field label={t.name} error={errors.name}>
          {(props) => (
            <input
              {...props}
              className={inputClass}
              value={name}
              maxLength={NAME_LIMIT}
              onChange={(e) => setName(e.target.value)}
              placeholder={t.namePlaceholder}
              autoComplete="off"
            />
          )}
        </Field>
        <TypeField value={type} onChange={changeType} error={errors.type} />
        <ScheduleField
          value={schedule}
          onChange={setSchedule}
          error={errors.schedule}
        />
        <Field
          label={schedule === "irregular" ? t.amountIrregular : t.amount}
          hint={t.amountHint(variable)}
          error={errors.plannedAmount}
        >
          {(props) => (
            <MoneyInput
              {...props}
              currency={currency}
              value={amount}
              onChange={(e) => setAmount(e.target.value)}
              placeholder={t.amountPlaceholder}
            />
          )}
        </Field>
        <SteadyPreview
          amount={planned}
          type={type}
          schedule={schedule}
          currency={currency}
        />
        {canExpandMore && !moreFilled && (
          <button
            type="button"
            aria-expanded={more}
            aria-controls={more ? moreId : undefined}
            onClick={() => setMore((open) => !open)}
            className={`${ghostButton} -ml-2 self-start`}
          >
            <ChevronDown
              aria-hidden
              className={`size-4 transition-transform duration-200 motion-reduce:transition-none ${more ? "rotate-180" : ""}`}
            />
            {t.more(!variable)}
          </button>
        )}
        {(showRange || showShift) && (
          <div id={moreId} className="flex flex-col gap-5">
            {showRange && (
              <fieldset className="m-0 min-w-0 border-0 p-0">
                <legend className="sr-only">{t.range}</legend>
                <div className="grid gap-4 @min-[24rem]:grid-cols-2">
                  <Field label={t.rangeLow} error={errors.rangeLow}>
                    {(props) => (
                      <MoneyInput
                        {...props}
                        currency={currency}
                        value={low}
                        onChange={(e) => setLow(e.target.value)}
                      />
                    )}
                  </Field>
                  <Field label={t.rangeHigh} error={errors.rangeHigh}>
                    {(props) => (
                      <MoneyInput
                        {...props}
                        currency={currency}
                        value={high}
                        onChange={(e) => setHigh(e.target.value)}
                      />
                    )}
                  </Field>
                </div>
                <p className="mt-1.5 text-xs text-ink/70">{t.rangeHint}</p>
              </fieldset>
            )}
            {showShift && (
              <Field
                label={t.shift(type)}
                hint={t.shiftHint(estimate, type)}
                error={errors.extraShiftAmount}
              >
                {(props) => (
                  <MoneyInput
                    {...props}
                    currency={currency}
                    value={shift}
                    onChange={(e) => setShift(e.target.value)}
                    placeholder={
                      estimate && planned
                        ? editableAmount(estimatedShift(planned, schedule))
                        : undefined
                    }
                  />
                )}
              </Field>
            )}
          </div>
        )}
        <div className="grid gap-5 border-t border-line pt-5 @min-[24rem]:auto-cols-fr @min-[24rem]:grid-flow-col">
          <Field label={t.account} error={errors.accountId}>
            {(props) => (
              <select
                {...props}
                className={inputClass}
                value={accountId}
                onChange={(e) => setAccountId(e.target.value)}
              >
                <option value="">{t.noAccount}</option>
                {missingAccount && (
                  <option value={missingAccount}>
                    {accounts.data
                      ? t.unavailableAccount(from.accountName)
                      : from.accountName}
                  </option>
                )}
                {(accounts.data ?? []).map((a) => (
                  <option key={a.id} value={a.id}>
                    {a.name}
                  </option>
                ))}
              </select>
            )}
          </Field>
          {(people.length > 1 || source?.earnerUserId) && (
            <Field label={t.earner} error={errors.earnerUserId}>
              {(props) => (
                <select
                  {...props}
                  className={inputClass}
                  value={earnerId}
                  onChange={(e) => setEarnerId(e.target.value)}
                >
                  <option value="">{t.noEarner}</option>
                  {earnerLeft && (
                    <option value={earnerLeft}>
                      {source?.earnerName ?? t.unknownEarner}
                    </option>
                  )}
                  {people.map((p) => (
                    <option key={p.id} value={p.id}>
                      {p.displayName}
                    </option>
                  ))}
                </select>
              )}
            </Field>
          )}
        </div>
        <FormError message={requestError} />
        <div className="flex justify-end">
          <button
            type="submit"
            className={`${primaryButton} w-full sm:w-auto`}
            disabled={busy}
          >
            {source ? t.save : proposal ? t.confirm : t.add}
          </button>
        </div>
      </form>
    </Modal>
  );
}
