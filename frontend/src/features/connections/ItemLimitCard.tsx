import { text } from "@/features/connections/text";

/**
 * "Bank connections: {used} of {limit} used", shown only when the server sets a limit (Plaid's
 * trial allows a fixed number of Items for the life of the keys). Phones get one row and a grey
 * card (mockup 23); desktop a white card with a large number (mockup 05).
 */
export function ItemLimitCard({
  used,
  limit,
}: {
  used: number;
  limit: number;
}) {
  const percent = limit > 0 ? Math.min(100, (used / limit) * 100) : 100;
  return (
    <section
      aria-label={text.limit.usedSentence(used, limit)}
      className="rounded-2xl bg-ink/[0.04] p-5 min-[900px]:border min-[900px]:border-line min-[900px]:bg-card"
    >
      <div className="flex items-baseline justify-between gap-4 min-[900px]:flex-col min-[900px]:items-start min-[900px]:gap-1">
        <h2 className="text-[17px] font-semibold min-[900px]:text-[13px] min-[900px]:font-medium min-[900px]:tracking-wide min-[900px]:text-ink/70 min-[900px]:uppercase">
          {text.limit.title}
        </h2>
        <p className="text-[17px] font-semibold tabular-nums min-[900px]:text-[28px] min-[900px]:leading-tight">
          {text.limit.used(used, limit)}
        </p>
      </div>
      {/* The numbers above say it all; the bar repeats them visually. */}
      <div className="mt-3 h-1.5 rounded-full bg-line" aria-hidden>
        <div
          className="h-full rounded-full bg-accent-line"
          style={{ width: `${percent}%` }}
        />
      </div>
      <p className="mt-3 text-[13px] text-ink/70">{text.limit.note}</p>
    </section>
  );
}
