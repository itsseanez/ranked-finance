import type { ComponentProps } from "react";
import { inputClass } from "@/components/styles";
import { currencySign } from "@/features/plan/income-text";

/** A money input with the currency's sign inside its front edge, and a unit ("/mo") inside its end. */
export function MoneyInput({
  currency,
  unit,
  ...props
}: { currency: string; unit?: string } & ComponentProps<"input">) {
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
        style={{
          paddingLeft: `calc(1.125rem + ${sign.length}ch)`,
          paddingRight: unit && `calc(1.125rem + ${unit.length}ch)`,
        }}
      />
      {unit && (
        <span
          aria-hidden
          className="pointer-events-none absolute inset-y-0 right-3 flex items-center text-[15px] text-ink/70"
        >
          {unit}
        </span>
      )}
    </div>
  );
}
