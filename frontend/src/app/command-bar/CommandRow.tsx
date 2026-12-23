import { barText } from "@/app/command-bar/text";
import type { ResultItem } from "@/app/command-bar/useCommandResults";
import { formatDate, formatMoney } from "@/lib/money";

/**
 * One row's content, in Claude Code's style: a command in accent monospace with its expected word
 * faint in angle brackets and its description right-aligned; a purchase with its date, merchant,
 * account, category, and amount; anything else as its name with a muted detail.
 */
export function CommandRow({ item }: { item: ResultItem }) {
  if (item.kind === "command") {
    return (
      <>
        <span className="font-mono font-semibold whitespace-nowrap text-accent">
          {item.label}
        </span>
        {item.detail && (
          <span className="truncate font-mono text-ink/70">
            {`<${item.detail}>`}
          </span>
        )}
        <span className="ml-auto truncate pl-3 text-right text-ink/70">
          {item.description}
        </span>
      </>
    );
  }

  const hit = item.hit;
  if (hit) {
    const account = hit.accountMask
      ? `${hit.accountName} ${barText.mask(hit.accountMask)}`
      : hit.accountName;
    return (
      <>
        <span className="w-[6.5rem] shrink-0 text-ink/70 tabular-nums">
          {hit.date ? formatDate(hit.date) : ""}
        </span>
        <span className="flex min-w-0 flex-1 flex-col">
          <span className="truncate font-medium">
            {item.label}
            {hit.pending && (
              <span className="ml-2 rounded border border-line px-1 text-xs font-normal text-ink/70">
                {barText.pending}
              </span>
            )}
          </span>
          <span className="truncate text-xs text-ink/70">
            {[account, hit.categoryName].filter(Boolean).join(" · ")}
          </span>
        </span>
        <span className="shrink-0 pl-3 text-right tabular-nums">
          {formatMoney(hit.amount ?? "0", hit.currency ?? "USD", {
            cents: true,
          })}
        </span>
      </>
    );
  }

  return (
    <>
      <span className="truncate">{item.label}</span>
      {item.detail && (
        <span className="shrink-0 text-ink/70 tabular-nums">{item.detail}</span>
      )}
    </>
  );
}
