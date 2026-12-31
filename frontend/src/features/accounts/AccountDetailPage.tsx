import { InstitutionMark } from "@/components/InstitutionMark";
import { ChevronLeft, Lock, Search } from "lucide-react";
import { useCallback, useEffect, useMemo, useRef, useState } from "react";
import {
  Link,
  useLocation,
  useNavigate,
  useParams,
  useSearchParams,
} from "react-router";
import { Avatar } from "@/components/Avatar";
import { FormError } from "@/components/Field";
import { TagFilterPicker } from "@/components/TagFilterPicker";
import { badge, card, inputClass, secondaryButton } from "@/components/styles";
import {
  useAccount,
  useRevalue,
  type Account,
  type TagFilter,
} from "@/features/accounts/api";
import { AccountActions } from "@/features/accounts/AccountActions";
import { text } from "@/features/accounts/text";
import { TransactionList } from "@/features/accounts/TransactionList";
import type { components } from "@/lib/api-schema";
import { useCanEdit } from "@/lib/can-edit";
import { rankName, stepTitle } from "@/lib/plan-text";
import { useNetWorth } from "@/lib/net-worth";
import { usePlan, type PlanStep } from "@/lib/plan";
import { useRanks } from "@/lib/ranks";
import { messageFor } from "@/lib/errors";
import { formatDate, formatMoney } from "@/lib/money";
import { personPhotoUrl } from "@/lib/person-photo";
import { relativeDay } from "@/lib/relative-date";
import { PageTitle } from "@/components/PageTitle";

type NetWorth = components["schemas"]["NetWorthResponse"];

const SEARCH_DELAY_MS = 300;

type Status = keyof typeof text.detail.status;

function status(account: Account): Status {
  if (account.closedOn != null) return "closed";
  // A revoked login is fixed the same way, with Reconnect on its card in Settings.
  if (
    account.connectionStatus === "needs_reconnect" ||
    account.connectionStatus === "revoked"
  )
    return "needsReconnect";
  if (account.source === "manual") return "manual";
  return "connected";
}

const statusStyle: Record<Status, string> = {
  connected: "border-gain/40 bg-card text-gain",
  needsReconnect: "border-warn bg-card text-warn",
  manual: "border-line bg-card text-ink/70",
  closed: "border-line bg-card text-ink/70",
};

/** A home's equity, which the server computes for Home's list (a hidden home isn't listed). */
function equityOf(account: Account, netWorth: NetWorth | undefined) {
  for (const group of netWorth?.groups ?? []) {
    const listed = group.accounts?.find((a) => a.id === account.id);
    if (listed) return listed.equity;
  }
  return undefined;
}

function BalanceCard({
  account,
  netWorth,
}: {
  account: Account;
  netWorth: NetWorth | undefined;
}) {
  const revalue = useRevalue();
  const canEdit = useCanEdit();
  const t = text.detail;
  const currency = account.currency ?? "USD";
  const isDebt = account.kind === "debt";
  const equity = equityOf(account, netWorth);
  const group = account.group ?? "";
  const isProperty = account.kind === "property";
  const canRevalue =
    canEdit &&
    isProperty &&
    account.valuationSource === "manual" &&
    account.address != null &&
    account.closedOn == null;

  return (
    <section aria-labelledby="balance-heading" className={`${card} p-5`}>
      <h2
        id="balance-heading"
        className="text-xs font-semibold tracking-wide text-ink/70 uppercase"
      >
        {t.balance}
      </h2>
      <p className="mt-2 text-[36px] leading-tight font-bold tabular-nums">
        {account.balance
          ? formatMoney(account.balance, currency, { debt: isDebt })
          : ""}
      </p>
      {account.notCountedReason === "private" ? (
        <p className="mt-2 text-sm font-medium text-warn">
          {t.notInHouseholdTotals}
        </p>
      ) : account.notCountedReason === "duplicate" ? (
        <p className="mt-2 text-sm font-medium text-warn">
          {t.notInNetWorth.duplicate} {t.notInNetWorth.answer}
        </p>
      ) : account.notCountedReason === "currency" ? (
        <p className="mt-2 text-sm font-medium text-warn">
          {t.notInNetWorth.currency}
        </p>
      ) : account.inNetWorth && netWorth ? (
        <p className="mt-2 text-sm text-ink/70">
          {t.countedIn(
            text.typeGroups[group] ?? group,
            formatMoney(netWorth.total ?? "0", netWorth.currency ?? currency),
          )}
        </p>
      ) : null}
      {isProperty && (
        <div className="mt-4 flex flex-col gap-1 border-t border-line pt-4 text-sm">
          {account.valueLow && account.valueHigh && (
            <p>
              {t.range(
                formatMoney(account.valueLow, currency),
                formatMoney(account.valueHigh, currency),
              )}
            </p>
          )}
          {account.valuedOn && (
            <p className="text-ink/70">
              {t.valued(formatDate(account.valuedOn))}
            </p>
          )}
          {equity != null && (
            <p className="font-medium">
              {t.equity(formatMoney(equity, currency))}
            </p>
          )}
          {canRevalue && (
            <div className="mt-2 flex flex-col items-start gap-2">
              <button
                type="button"
                className={secondaryButton}
                disabled={revalue.isPending}
                onClick={() => account.id && revalue.mutate(account.id)}
              >
                {revalue.isPending ? t.revaluing : t.revalue}
              </button>
              <FormError
                message={revalue.isError ? messageFor(revalue.error) : null}
              />
            </div>
          )}
        </div>
      )}
    </section>
  );
}

/**
 * Steps this account's money goes toward: emergency-fund steps and goals, never the debt steps.
 * Livable steps name no account, so they never match.
 */
const fundingActions = ["save_emergency_fund", "goal"];

/** "Funds: Gold · Emergency fund to $6,900 · step 1 of your plan" for each step it funds. */
function FundsLines({ accountId }: { accountId: string }) {
  const plan = usePlan();
  const ranks = useRanks();
  const t = text.detail;
  const ladder = ranks.data?.ladder ?? [];
  const context = {
    currency: plan.data?.currency ?? "USD",
    ladder,
  };
  const steps: PlanStep[] = [
    ...(plan.data?.reachedSteps ?? []),
    ...(plan.data?.route ?? []).flatMap((section) => section.steps ?? []),
  ].filter(
    (step) =>
      step.accountId === accountId &&
      fundingActions.includes(step.action ?? ""),
  );
  if (steps.length === 0) return null;
  return (
    <div className="flex flex-col gap-1">
      {steps.map((step) => {
        const isGoal = step.action === "goal";
        const parts = [
          !isGoal && rankName(step.rank, ladder),
          stepTitle(step, context),
          !isGoal && (step.number ?? 0) > 0 && t.fundsStep(step.number ?? 0),
        ].filter((part): part is string => Boolean(part));
        return (
          <Link
            key={step.id}
            to="/plan"
            className="w-fit rounded text-sm font-medium text-accent underline decoration-accent-line underline-offset-4 hover:text-accent-dark focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
          >
            {t.funds(parts)}
          </Link>
        );
      })}
    </div>
  );
}

/**
 * The search box's text, passed on once typing has paused for 300 ms. The setter puts a value
 * through at once (emptying the search when a purchase opens, so the later timer has nothing to
 * change).
 */
function useDebounced(value: string) {
  const [debounced, setDebounced] = useState(value);
  useEffect(() => {
    const timer = setTimeout(() => setDebounced(value), SEARCH_DELAY_MS);
    return () => clearTimeout(timer);
  }, [value]);
  return [debounced, setDebounced] as const;
}

/**
 * `?tx=<id>` (the command bar's purchase result): the list opens at that row, which is marked for
 * two seconds. The id leaves the address at once (`replace`), so a reload or Back doesn't repeat it.
 * The route keeps this page when only the account changes, so a new account drops the opened
 * purchase; a new account or a newly opened purchase also calls `resetSearch`, since `around` only
 * applies to the unsearched list.
 */
function useOpenedPurchase(accountId: string, resetSearch: () => void) {
  const [params, setParams] = useSearchParams();
  const tx = params.get("tx");
  const [opened, setOpened] = useState<string | null>(null);
  const [highlightId, setHighlightId] = useState<string | undefined>();
  const [handled, setHandled] = useState<string | null>(null);
  const [account, setAccount] = useState(accountId);
  // Both taken in during render, not in an effect, so the first request already has the right
  // `around` (or none). The account first: a purchase opened on the new account still opens.
  if (accountId !== account) {
    setAccount(accountId);
    setOpened(null);
    setHighlightId(undefined);
    resetSearch();
  }
  if (tx !== handled && (tx || handled)) {
    setHandled(tx);
    if (tx) {
      setOpened(tx);
      setHighlightId(tx);
      resetSearch();
    }
  }
  useEffect(() => {
    if (!tx) return;
    setParams(
      (current) => {
        const next = new URLSearchParams(current);
        next.delete("tx");
        return next;
      },
      { replace: true },
    );
  }, [tx, setParams]);
  const clear = useCallback(() => {
    setOpened(null);
    setHighlightId(undefined);
  }, []);
  const endHighlight = useCallback(() => setHighlightId(undefined), []);
  return {
    opened: opened ?? undefined,
    highlightId,
    clear,
    endHighlight,
  };
}

/** The Tags filter, kept in the address (`?tagId=...&untagged=true`), as Reports keeps its own. */
function useTagFilter() {
  const [params, setParams] = useSearchParams();
  const key = params.toString();
  const filter = useMemo((): TagFilter => {
    const search = new URLSearchParams(key);
    return {
      // An empty value would be refused by the server, so it never counts.
      tagIds: [...new Set(search.getAll("tagId").filter((id) => id.trim()))],
      untagged: search.get("untagged") === "true",
    };
  }, [key]);
  const setFilter = (next: TagFilter) =>
    setParams(
      (current) => {
        const search = new URLSearchParams(current);
        search.delete("tagId");
        search.delete("untagged");
        for (const id of next.tagIds) search.append("tagId", id);
        if (next.untagged) search.set("untagged", "true");
        return search;
      },
      { replace: true, preventScrollReset: true },
    );
  return [filter, setFilter] as const;
}

export function AccountDetailPage() {
  const { id = "" } = useParams();
  const account = useAccount(id);
  const netWorth = useNetWorth();
  const [search, setSearch] = useState("");
  const [q, setQ] = useDebounced(search.trim());
  // A search that has taken effect (or been cleared) leaves the opened purchase behind, so
  // clearing it later shows the newest transactions, not the old page.
  const [appliedQ, setAppliedQ] = useState(q);
  const { opened, highlightId, clear, endHighlight } = useOpenedPurchase(
    id,
    () => {
      setSearch("");
      setQ("");
      setAppliedQ("");
    },
  );
  const searchRef = useRef<HTMLInputElement>(null);
  const [tagFilter, setTagFilter] = useTagFilter();
  const [tagsOpen, setTagsOpen] = useState(false);
  const filtered = tagFilter.tagIds.length > 0 || tagFilter.untagged;
  if (q !== appliedQ) {
    setAppliedQ(q);
    clear();
  }
  const t = text.detail;
  const navigate = useNavigate();
  const canEdit = useCanEdit();
  // "default" is the key of the first page this tab opened in the app: nothing to go back to, so
  // the link's own target (Home) is used instead.
  const canGoBack = useLocation().key !== "default";

  const back = (
    <Link
      to="/"
      onClick={(event) => {
        if (!canGoBack) return;
        event.preventDefault();
        navigate(-1);
      }}
      className="inline-flex items-center gap-2 rounded-lg text-[15px] font-medium focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
    >
      <ChevronLeft className="size-4" aria-hidden />
      {t.back}
    </Link>
  );

  if (account.isPending) {
    return (
      <div className="flex flex-col gap-6">
        {back}
        <p className="text-sm text-ink/70">{t.loading}</p>
      </div>
    );
  }
  if (account.isError) {
    return (
      <div className="flex flex-col gap-6">
        {back}
        <FormError message={messageFor(account.error)} />
      </div>
    );
  }

  const data = account.data;
  const name = data.name ?? "";
  const institution = data.institutionName?.trim();
  const title = institution ? `${institution}${t.titleSeparator}${name}` : name;
  const accountStatus = status(data);

  return (
    <div className="flex flex-col gap-6">
      {back}
      <header className="flex flex-wrap items-start justify-between gap-4">
        <div className="flex min-w-0 items-center gap-4">
          <InstitutionMark
            connectionId={data.connectionId}
            name={institution || name}
            size="lg"
          />
          <div className="min-w-0">
            <PageTitle>{title}</PageTitle>
            <div className="mt-1 flex flex-wrap items-center gap-2">
              <span className={`${badge} ${statusStyle[accountStatus]}`}>
                {t.status[accountStatus]}
              </span>
              {data.visibility === "private" && (
                <span className={`${badge} border-line bg-card text-ink/70`}>
                  <Lock className="size-3" aria-hidden />
                  {t.private}
                </span>
              )}
              {data.kind === "cash" && data.emergencyFund && (
                <span className={`${badge} border-line bg-card text-ink/70`}>
                  {t.emergencyFund}
                </span>
              )}
              {data.balanceAsOf && (
                <span className="text-sm text-ink/70">
                  {t.updated(relativeDay(data.balanceAsOf))}
                </span>
              )}
              {data.visibility !== "private" && data.addedBy && (
                <span className="flex items-center gap-1.5 text-sm text-ink/70">
                  {data.addedBy.formerMember || !data.addedBy.displayName ? (
                    t.addedByFormerMember
                  ) : (
                    <>
                      <Avatar
                        name={data.addedBy.displayName}
                        photoUrl={personPhotoUrl(data.addedBy)}
                        size="sm"
                      />
                      {t.addedBy(data.addedBy.displayName)}
                    </>
                  )}
                </span>
              )}
            </div>
          </div>
        </div>
        {/* Everything in it changes the account, so a guest gets none of it. */}
        {canEdit && (
          <AccountActions
            account={data}
            onDeleted={() => navigate("/settings/accounts", { replace: true })}
          />
        )}
      </header>

      <div className="grid gap-6 @min-[61rem]:grid-cols-[minmax(0,1fr)_436px] @min-[61rem]:items-start">
        <div className="order-2 flex flex-col gap-5 @min-[61rem]:order-1">
          <div className="relative flex items-center gap-2">
            <label className="relative block min-w-0 flex-1">
              <span className="sr-only">{t.search}</span>
              <Search
                className="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-ink/70"
                aria-hidden
              />
              <input
                ref={searchRef}
                type="search"
                className={`${inputClass} pl-9`}
                placeholder={t.search}
                value={search}
                onChange={(event) => {
                  setSearch(event.target.value);
                }}
              />
            </label>
            <TagFilterPicker
              {...tagFilter}
              onChange={(next) => {
                // An opened purchase only fits the unfiltered list.
                clear();
                setTagFilter(next);
              }}
              open={tagsOpen}
              onOpenChange={setTagsOpen}
              align="end"
            />
          </div>
          <TransactionList
            key={`${q}|${opened ?? ""}`}
            accountId={id}
            q={q}
            tagFilter={tagFilter}
            around={q || filtered ? undefined : opened}
            highlightId={highlightId}
            onHighlightEnd={endHighlight}
            onShowLatest={() => {
              clear();
              // The button unmounts, so focus goes to the search box, which also scrolls up to it.
              searchRef.current?.focus();
            }}
            currency={data.currency ?? "USD"}
          />
        </div>
        <div className="order-1 @min-[61rem]:order-2">
          <div className="flex flex-col gap-4">
            <BalanceCard account={data} netWorth={netWorth.data} />
            <FundsLines accountId={id} />
          </div>
        </div>
      </div>
    </div>
  );
}
