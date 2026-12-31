import { ArrowRight, Check, TriangleAlert } from "lucide-react";
import { useId } from "react";
import { Field } from "@/components/Field";
import { Figures } from "@/components/Figures";
import { SegmentedControl } from "@/components/SegmentedControl";
import {
  lifeEventPreset,
  lifeEventPresets,
  lifeEventText,
  type CostDirection,
  type EventPreview,
  type LifeEventKey,
} from "@/features/plan/life-events";
import { MoneyInput } from "@/features/plan/MoneyInput";
import { formatMoney } from "@/lib/money";

/**
 * What the goal is for, as pick-one tiles on native radio buttons. The picked one gets a check as
 * well as its color, and a line under the tiles says what its amounts stand for.
 */
export function PresetPicker({
  value,
  explain,
  editing,
  currency,
  onChange,
}: {
  /** Null for a saved goal that never had one. */
  value: LifeEventKey | null;
  /** Says what the picked event assumed: only once it has filled the form in. */
  explain: boolean;
  editing: boolean;
  currency: string;
  onChange: (key: LifeEventKey) => void;
}) {
  const id = useId();
  const t = lifeEventText.presets;
  const picked = explain ? lifeEventPreset(value) : undefined;
  const money = (amount: string) => formatMoney(amount, currency);
  return (
    <fieldset
      className="m-0 min-w-0 border-0 p-0"
      aria-describedby={`${id}-note`}
    >
      <legend className="mb-2 text-sm font-medium">{t.legend}</legend>
      <div className="grid grid-cols-3 gap-2 @min-[30rem]:grid-cols-6">
        {lifeEventPresets.map(({ key, label, shortLabel, icon: Icon }) => (
          <label
            key={key}
            className="relative flex min-w-0 cursor-pointer flex-col items-center gap-1.5 rounded-xl border border-line bg-card px-1 py-3 text-ink/80 transition-colors duration-150 hover:border-ink/30 has-checked:border-accent has-checked:bg-accent-tint has-checked:text-ink has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-accent motion-reduce:transition-none"
          >
            <input
              type="radio"
              name={id}
              value={key}
              checked={value === key}
              onChange={() => onChange(key)}
              aria-label={shortLabel && label}
              className="peer sr-only"
            />
            <span
              aria-hidden
              className="absolute top-1.5 right-1.5 hidden size-4 place-items-center rounded-full bg-accent-fill text-on-accent peer-checked:grid"
            >
              <Check className="size-3" strokeWidth={3} />
            </span>
            <Icon className="size-5" aria-hidden />
            <span className="text-[13px] leading-tight font-medium">
              {shortLabel ?? label}
            </span>
          </label>
        ))}
      </div>
      <p
        id={`${id}-note`}
        aria-live="polite"
        className="mt-2 text-xs leading-relaxed text-ink/70 tabular-nums"
      >
        {picked?.assumes ? (
          <>
            <Figures
              text={picked.assumes(
                money(picked.oneTime),
                money(picked.monthly),
              )}
            />{" "}
            {t.editable}
          </>
        ) : editing ? (
          t.editing
        ) : (
          t.blank
        )}
      </p>
    </fieldset>
  );
}

/** What the event does to a month's spending: which way, then how much. */
export function CostChangeField({
  amount,
  direction,
  currency,
  error,
  onAmount,
  onDirection,
}: {
  amount: string;
  direction: CostDirection;
  currency: string;
  error?: string;
  onAmount: (amount: string) => void;
  onDirection: (direction: CostDirection) => void;
}) {
  const t = lifeEventText.cost;
  return (
    <Field label={t.label} hint={t.hint} error={error}>
      {(props) => (
        <div className="grid items-center gap-2 @min-[26rem]:grid-cols-2 @min-[26rem]:gap-4">
          <SegmentedControl
            className="w-full"
            legend={t.direction}
            value={direction}
            onChange={onDirection}
            options={[
              { value: "adds", label: t.adds, ariaLabel: t.addsLabel },
              { value: "reduces", label: t.reduces, ariaLabel: t.reducesLabel },
            ]}
          />
          <MoneyInput
            {...props}
            currency={currency}
            unit={t.perMonth}
            value={amount}
            onChange={(e) => onAmount(e.target.value)}
            placeholder={t.placeholder}
          />
        </div>
      )}
    </Field>
  );
}

/** A month's figure before the event and after it. */
function BeforeAfter({
  label,
  before,
  after,
  warn = false,
}: {
  label: string;
  before: string;
  after: string;
  warn?: boolean;
}) {
  const t = lifeEventText.preview;
  return (
    <div className="min-w-0">
      <dt className="text-xs text-ink/70">{label}</dt>
      <dd className="mt-0.5 flex flex-wrap items-baseline gap-x-1.5 tabular-nums">
        <span className="sr-only">{t.from} </span>
        <span className="text-sm text-ink/70">{before}</span>
        <ArrowRight
          className="size-3.5 shrink-0 self-center text-ink/60"
          aria-hidden
        />
        <span className="sr-only"> {t.to} </span>
        <span
          className={`text-base font-semibold ${warn ? "text-warn" : "text-ink"}`}
        >
          {after}
          <span className="text-xs font-medium">
            {lifeEventText.cost.perMonth}
          </span>
        </span>
      </dd>
    </div>
  );
}

/** "After this event": monthly spending and what is free for the plan, before and after. */
export function EventImpact({
  preview,
  currency,
}: {
  preview: EventPreview;
  currency: string;
}) {
  const t = lifeEventText.preview;
  const money = (amount: string) => formatMoney(amount, currency);
  return (
    <section
      aria-label={t.heading}
      className={`rounded-xl border p-4 ${preview.tight ? "rank-row-warn border-warn/30" : "border-line bg-accent-tint"}`}
    >
      <h3 className="text-xs font-semibold text-ink/70">{t.heading}</h3>
      <div aria-live="polite">
        <dl className="mt-2.5 grid gap-3 @min-[26rem]:grid-cols-2 @min-[26rem]:gap-4">
          <BeforeAfter
            label={t.spending}
            before={money(preview.spendingBefore)}
            after={money(preview.spendingAfter)}
          />
          <BeforeAfter
            label={t.free}
            before={money(preview.freeBefore)}
            after={money(preview.freeAfter)}
            warn={preview.tight}
          />
        </dl>
        {preview.tight ? (
          <p className="mt-3 flex items-start gap-2 text-xs leading-relaxed text-ink/80">
            <TriangleAlert
              className="mt-0.5 size-3.5 shrink-0 text-warn"
              aria-hidden
            />
            {t.tight}
          </p>
        ) : (
          <p className="mt-3 text-xs leading-relaxed text-ink/70">{t.note}</p>
        )}
      </div>
    </section>
  );
}
