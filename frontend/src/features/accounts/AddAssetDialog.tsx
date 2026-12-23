import { useRef, useState, type FormEvent } from "react";
import { CheckboxField, Field, FormError } from "@/components/Field";
import { Modal } from "@/components/Modal";
import { inputClass, primaryButton } from "@/components/styles";
import {
  useAssetOptions,
  useCreateAsset,
  useEstimateHome,
  useOpenLoans,
  type CreateAsset,
  type PropertyEstimate,
} from "@/features/accounts/api";
import { text } from "@/features/accounts/text";
import { ApiError } from "@/lib/api-client";
import { messageFor } from "@/lib/errors";
import { formatMoney, parseMoneyInput } from "@/lib/money";

type Tab = "home" | "other";
type Errors = Record<string, string>;

/** Server field errors (validation_failed), keyed by field name. */
function serverFieldErrors(error: unknown): Errors {
  if (!(error instanceof ApiError) || error.code !== "validation_failed")
    return {};
  const list =
    (error.body as { errors?: { field: string; message: string }[] } | null)
      ?.errors ?? [];
  return Object.fromEntries(list.map((e) => [e.field, e.message]));
}

const tabClass = (active: boolean) =>
  `h-9 rounded-full px-4 text-sm font-medium focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${
    active ? "bg-card text-accent shadow-sm" : "text-ink/80"
  }`;

/** Adds a home (with an estimate when this install can look one up) or a car or other asset. */
export function AddAssetDialog({
  initialTab = "home",
  namePlaceholder,
  onClose,
}: {
  initialTab?: Tab;
  namePlaceholder?: string;
  onClose: () => void;
}) {
  const [tab, setTab] = useState<Tab>(initialTab);
  const [address, setAddress] = useState("");
  const [estimate, setEstimate] = useState<PropertyEstimate | null>(null);
  const [estimateMessage, setEstimateMessage] = useState<string | null>(null);
  const [loanId, setLoanId] = useState("");
  const [name, setName] = useState("");
  const [value, setValue] = useState("");
  const [keepPrivate, setKeepPrivate] = useState(false);
  const [errors, setErrors] = useState<Errors>({});
  const [requestError, setRequestError] = useState<string | null>(null);
  // The address the current estimate (or failure) belongs to, so an unchanged address isn't looked up twice.
  const looked = useRef<string | null>(null);
  // The newest address typed; an answer for an older one is ignored.
  const current = useRef("");

  const options = useAssetOptions();
  const loans = useOpenLoans();
  const estimateHome = useEstimateHome();
  const create = useCreateAsset();
  const lookup = options.data?.addressLookup === true;
  const busy = estimateHome.isPending || create.isPending;

  const changeAddress = (next: string) => {
    setAddress(next);
    current.current = next.trim();
    // A different address makes the old estimate wrong.
    if (looked.current !== next.trim()) {
      setEstimate(null);
      setEstimateMessage(null);
      looked.current = null;
    }
  };

  /** Fetches the estimate for the address typed, once per address. Returns it, or null if none. */
  const findEstimate = async (): Promise<PropertyEstimate | null> => {
    const wanted = address.trim();
    if (!lookup || !wanted) return null;
    if (looked.current === wanted) return estimate;
    looked.current = wanted;
    try {
      const found = await estimateHome.mutateAsync(wanted);
      if (current.current !== wanted) return null;
      setEstimate(found);
      setEstimateMessage(null);
      return found;
    } catch (error) {
      if (current.current !== wanted) return null;
      setEstimate(null);
      setEstimateMessage(
        error instanceof ApiError && error.code === "not_found"
          ? text.asset.estimateNotFound
          : text.asset.estimateUnavailable,
      );
      return null;
    }
  };

  const onSubmit = async (event: FormEvent) => {
    event.preventDefault();
    setRequestError(null);
    const found: Errors = {};
    let request: CreateAsset | null = null;

    if (tab === "home") {
      if (!address.trim()) found.address = text.asset.addressRequired;
      const result = found.address ? null : await findEstimate();
      // A typed value overrides the estimate; without either there's nothing to count.
      const typed = value.trim() ? parseMoneyInput(value) : null;
      const amount = typed ?? result?.value ?? null;
      if (!found.address && amount === null && !result) {
        found.value = text.asset.valueRequired;
      }
      if (Object.keys(found).length === 0 && amount !== null) {
        request = {
          kind: "property",
          name: address.trim(),
          address: address.trim(),
          value: amount,
          linkedLoanId: loanId || undefined,
        };
      }
    } else {
      const amount = parseMoneyInput(value);
      if (!name.trim()) found.name = text.asset.nameRequired;
      if (amount === null) found.value = text.asset.valueRequired;
      if (Object.keys(found).length === 0 && amount !== null) {
        request = { kind: "other_asset", name: name.trim(), value: amount };
      }
    }

    setErrors(found);
    if (!request) return;
    try {
      await create.mutateAsync({
        ...request,
        visibility: keepPrivate ? "private" : "shared",
      });
      onClose();
    } catch (error) {
      const byField = serverFieldErrors(error);
      setErrors(byField);
      setRequestError(
        Object.keys(byField).length > 0 ? null : messageFor(error),
      );
    }
  };

  // The value field replaces the estimate panel when there's no lookup or no estimate.
  const showValueField = tab === "other" || !lookup || estimate === null;

  return (
    <Modal
      title={text.asset.title}
      onClose={onClose}
      hints={{ enter: text.asset.enterHint }}
    >
      <form noValidate onSubmit={onSubmit} className="flex flex-col gap-4">
        <fieldset className="flex w-fit gap-1 rounded-full bg-ink/5 p-1">
          <legend className="sr-only">{text.asset.tabs}</legend>
          {(["home", "other"] as const).map((id) => (
            <button
              key={id}
              type="button"
              aria-pressed={tab === id}
              className={tabClass(tab === id)}
              onClick={() => {
                setTab(id);
                setErrors({});
                setRequestError(null);
              }}
            >
              {text.asset[id]}
            </button>
          ))}
        </fieldset>

        {tab === "home" ? (
          <>
            <Field label={text.asset.address} error={errors.address}>
              {(props) => (
                <input
                  {...props}
                  className={inputClass}
                  value={address}
                  onChange={(e) => changeAddress(e.target.value)}
                  onBlur={() => void findEstimate()}
                  autoComplete="off"
                />
              )}
            </Field>
            {lookup && (estimate || estimateHome.isPending) && (
              <div
                className="rounded-xl border border-line px-4 py-3"
                aria-live="polite"
              >
                <p className="text-xs font-medium">
                  {text.asset.estimatedValue}
                </p>
                {estimate?.value ? (
                  <>
                    <p className="text-3xl font-semibold tabular-nums">
                      {formatMoney(estimate.value, "USD")}
                    </p>
                    {estimate.low && estimate.high && (
                      <p className="text-[13px] text-ink/70">
                        {text.asset.range(
                          formatMoney(estimate.low, "USD"),
                          formatMoney(estimate.high, "USD"),
                        )}{" "}
                        · {text.asset.estimateSource}
                      </p>
                    )}
                  </>
                ) : (
                  <p className="text-sm text-ink/70">{text.asset.estimating}</p>
                )}
              </div>
            )}
            {estimateMessage && (
              <output className="block text-sm text-warn">
                {estimateMessage}
              </output>
            )}
            {showValueField && (
              <Field label={text.asset.value} error={errors.value}>
                {(props) => (
                  <input
                    {...props}
                    className={inputClass}
                    value={value}
                    onChange={(e) => setValue(e.target.value)}
                    inputMode="decimal"
                    autoComplete="off"
                  />
                )}
              </Field>
            )}
            <Field label={text.asset.mortgage} error={errors.linkedLoanId}>
              {(props) => (
                <select
                  {...props}
                  className={inputClass}
                  value={loanId}
                  onChange={(e) => setLoanId(e.target.value)}
                >
                  <option value="">{text.asset.linkLoan}</option>
                  {(loans.data ?? []).map((loan) => (
                    <option key={loan.id} value={loan.id}>
                      {loan.name}
                    </option>
                  ))}
                </select>
              )}
            </Field>
          </>
        ) : (
          <>
            <Field
              label={text.asset.name}
              hint={text.asset.nameHint}
              error={errors.name}
            >
              {(props) => (
                <input
                  {...props}
                  className={inputClass}
                  value={name}
                  placeholder={namePlaceholder}
                  onChange={(e) => setName(e.target.value)}
                  autoComplete="off"
                />
              )}
            </Field>
            <Field label={text.asset.value} error={errors.value}>
              {(props) => (
                <input
                  {...props}
                  className={inputClass}
                  value={value}
                  onChange={(e) => setValue(e.target.value)}
                  inputMode="decimal"
                  autoComplete="off"
                />
              )}
            </Field>
          </>
        )}

        <p className="text-xs text-ink/70">
          {keepPrivate ? text.asset.footerPrivate : text.asset.footer}
        </p>
        <CheckboxField
          label={text.keepPrivate.label}
          hints={[text.keepPrivate.hint]}
          checked={keepPrivate}
          onChange={setKeepPrivate}
        />
        <FormError message={requestError} />
        <div className="flex justify-end gap-3">
          <button type="submit" className={primaryButton} disabled={busy}>
            {busy
              ? text.asset.saving
              : tab === "home"
                ? text.asset.addHome
                : text.asset.addOther}
          </button>
        </div>
      </form>
    </Modal>
  );
}
