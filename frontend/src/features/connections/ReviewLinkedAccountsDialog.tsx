import { useId, useState } from "react";
import { FormError } from "@/components/Field";
import { KindSelect } from "@/components/KindSelect";
import { Modal } from "@/components/Modal";
import { inputClass, primaryButton, smallButton } from "@/components/styles";
import {
  useAccountList,
  useSameAs,
  useSetKind,
  type LinkedAccount,
  type LinkedConnection,
  type SkippedAccount,
} from "@/features/connections/api";
import { text } from "@/features/connections/text";
import { messageFor } from "@/lib/errors";
import { formatMoney } from "@/lib/money";

/** One linked account: its type, the duplicate question if there is one, and "Same as…". */
function ReviewRow({
  account,
  manualAccounts,
}: {
  account: LinkedAccount;
  manualAccounts: LinkedAccount[];
}) {
  const kindId = useId();
  const pickId = useId();
  const questionId = useId();
  const [picking, setPicking] = useState(false);
  const [picked, setPicked] = useState("");
  const setKind = useSetKind();
  const sameAs = useSameAs();
  const name = account.name ?? "";
  const confirmed = account.kindConfirmed !== false;
  const duplicate = account.possibleDuplicate;
  // The server refuses a merge across currencies, so those accounts aren't offered.
  const candidates = manualAccounts.filter(
    (m) => m.kind === account.kind && m.currency === account.currency,
  );
  const error = setKind.error ?? sameAs.error;

  const answer = (manualAccountId: string | null) => {
    if (!account.id) return;
    sameAs.mutate(
      { id: account.id, manualAccountId },
      { onSuccess: () => setPicking(false) },
    );
  };

  return (
    <li className="flex flex-col gap-3 border-t border-line py-4 first:border-t-0">
      <div className="flex items-start justify-between gap-4">
        <div className="min-w-0">
          <p className="text-[15px] font-medium">{name}</p>
          {account.mask && (
            <p className="text-[13px] text-ink/70">
              {text.review.mask(account.mask)}
            </p>
          )}
        </div>
        {account.balance && (
          <span className="text-[15px] font-semibold tabular-nums">
            {formatMoney(account.balance, account.currency ?? "USD", {
              debt: account.kind === "debt",
            })}
          </span>
        )}
      </div>

      <div className="flex flex-col gap-1.5">
        <label
          htmlFor={kindId}
          className={`text-sm font-medium ${confirmed ? "" : "text-warn"}`}
        >
          {confirmed ? text.review.type : text.review.confirmType}
        </label>
        <KindSelect
          id={kindId}
          className={`${inputClass} ${confirmed ? "" : "border-warn"}`}
          value={account.kind ?? ""}
          placeholder={confirmed ? undefined : text.review.chooseType}
          disabled={setKind.isPending}
          onChange={(kind) =>
            account.id && setKind.mutate({ id: account.id, kind })
          }
        />
      </div>

      {duplicate && (
        <div className="flex flex-wrap items-center gap-2">
          <span id={questionId} className="text-sm font-medium text-warn">
            {text.review.sameQuestion(duplicate.name ?? "")}
          </span>
          <button
            type="button"
            className={smallButton}
            disabled={sameAs.isPending}
            aria-describedby={questionId}
            onClick={() => answer(duplicate.id ?? null)}
          >
            {text.review.yes}
          </button>
          <button
            type="button"
            className={smallButton}
            disabled={sameAs.isPending}
            aria-describedby={questionId}
            onClick={() => answer(null)}
          >
            {text.review.no}
          </button>
        </div>
      )}

      {candidates.length > 0 &&
        (picking ? (
          <div className="flex flex-col gap-1.5">
            <label htmlFor={pickId} className="text-sm font-medium">
              {text.review.pickLabel(name)}
            </label>
            <div className="flex flex-wrap items-center gap-2">
              <select
                id={pickId}
                className={`${inputClass} min-w-0 flex-1`}
                value={picked}
                onChange={(e) => setPicked(e.target.value)}
              >
                <option value="" disabled>
                  {text.review.pickPlaceholder}
                </option>
                {candidates.map((m) => (
                  <option key={m.id} value={m.id}>
                    {m.institutionName
                      ? `${m.name} (${m.institutionName})`
                      : m.name}
                  </option>
                ))}
              </select>
              <button
                type="button"
                className={primaryButton}
                disabled={!picked || sameAs.isPending}
                onClick={() => answer(picked)}
              >
                {text.review.pickConfirm}
              </button>
              <button
                type="button"
                className={smallButton}
                onClick={() => setPicking(false)}
              >
                {text.review.pickCancel}
              </button>
            </div>
          </div>
        ) : (
          <div>
            <button
              type="button"
              aria-label={text.review.sameAsFor(name)}
              className={smallButton}
              onClick={() => setPicking(true)}
            >
              {text.review.sameAs}
            </button>
          </div>
        ))}

      <FormError message={error ? messageFor(error) : null} />
    </li>
  );
}

/** Accounts skipped for their currency, grouped under one sentence per currency. */
function SkippedAccounts({ skipped }: { skipped: SkippedAccount[] }) {
  const byCurrency = new Map<string, string[]>();
  for (const account of skipped) {
    const currency = account.currency ?? "";
    byCurrency.set(currency, [
      ...(byCurrency.get(currency) ?? []),
      account.name ?? "",
    ]);
  }
  return (
    <section className="mt-4 rounded-xl bg-page p-4">
      <h3 className="text-sm font-semibold">{text.review.skippedTitle}</h3>
      {[...byCurrency].map(([currency, names]) => (
        <div key={currency} className="mt-2">
          <p className="text-[13px] text-ink/70">
            {text.review.skipped(currency)}
          </p>
          <ul className="mt-1 list-disc pl-5 text-sm">
            {names.map((name, i) => (
              <li key={`${name}-${i}`}>{name}</li>
            ))}
          </ul>
        </div>
      ))}
    </section>
  );
}

/**
 * Shown right after a bank is linked: a row per new account to confirm its type and answer any
 * "Is this the same as …?" question. Closing it leaves unanswered questions on the account cards.
 */
export function ReviewLinkedAccountsDialog({
  linked,
  onClose,
}: {
  linked: LinkedConnection;
  onClose: () => void;
}) {
  const accounts = useAccountList();
  const connectionId = linked.connection?.id;
  // The live list keeps rows current as they're answered (a "Yes" leaves the manual account,
  // now linked to this connection). Until it has this connection's accounts, show the response's.
  const live = (accounts.data ?? []).filter(
    (a) => connectionId && a.connectionId === connectionId && !a.closedOn,
  );
  const rows = live.length > 0 ? live : (linked.accounts ?? []);
  const manualAccounts = (accounts.data ?? []).filter(
    (a) => a.source === "manual" && !a.closedOn,
  );
  const skipped = linked.skipped ?? [];

  return (
    <Modal
      title={text.review.title(linked.connection?.institutionName ?? "")}
      onClose={onClose}
      wide
    >
      <p className="text-sm text-ink/70">{text.review.intro}</p>
      <ul className="mt-2">
        {rows.map((account) => (
          <ReviewRow
            key={account.id}
            account={account}
            manualAccounts={manualAccounts}
          />
        ))}
      </ul>
      {skipped.length > 0 && <SkippedAccounts skipped={skipped} />}
      <div className="mt-6 flex justify-end">
        <button type="button" className={primaryButton} onClick={onClose}>
          {text.review.done}
        </button>
      </div>
    </Modal>
  );
}
