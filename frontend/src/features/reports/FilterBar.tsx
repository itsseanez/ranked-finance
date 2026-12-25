import { ChevronDown, Search, X } from "lucide-react";
import { useEffect, useId, useRef, useState, type ReactNode } from "react";
import { inputClass, textLink } from "@/components/styles";
import {
  accountsInScope,
  useAccountOptions,
  useMerchantOptions,
} from "@/features/reports/api";
import { text } from "@/features/reports/text";
import type { ReportParams } from "@/features/reports/url-state";
import { useCategories } from "@/lib/categories";

type Panel = "accounts" | "categories" | "merchants";
type ListField = "accountIds" | "categoryKeys" | "merchantKeys";

const toggle = (list: string[], value: string) =>
  list.includes(value) ? list.filter((v) => v !== value) : [...list, value];

const triggerClass = (active: boolean) =>
  `inline-flex h-10 items-center gap-1.5 rounded-xl border px-3.5 text-sm font-medium focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent ${
    active
      ? "border-accent bg-accent-tint text-accent"
      : "border-line bg-card hover:bg-ink/5"
  }`;

const checkRow =
  "flex min-h-10 cursor-pointer items-center gap-3 rounded-lg px-2 text-[15px] hover:bg-ink/5 has-[:disabled]:cursor-default has-[:disabled]:opacity-60 has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-accent";
const checkbox = "size-4 shrink-0 accent-[var(--color-accent-fill)]";

/** A checkbox row in a filter panel. */
function Check({
  label,
  detail,
  checked,
  disabled,
  onChange,
  indent,
}: {
  label: string;
  detail?: string;
  checked: boolean;
  disabled?: boolean;
  onChange: () => void;
  indent?: boolean;
}) {
  return (
    <label className={`${checkRow} ${indent ? "pl-8" : ""}`}>
      <input
        type="checkbox"
        className={checkbox}
        checked={checked}
        disabled={disabled}
        onChange={onChange}
      />
      <span className="min-w-0 flex-1 truncate">{label}</span>
      {detail && <span className="text-xs text-ink/70">{detail}</span>}
    </label>
  );
}

/**
 * A filter button and its panel of checkboxes (a disclosure, so Tab moves through the boxes).
 * Escape or Done closes it and returns focus to the button; a click outside closes it too.
 */
function FilterPopover({
  name,
  count,
  open,
  onOpenChange,
  children,
}: {
  name: string;
  count: number;
  open: boolean;
  onOpenChange: (open: boolean) => void;
  children: ReactNode;
}) {
  const panelId = useId();
  const button = useRef<HTMLButtonElement>(null);
  const panel = useRef<HTMLFieldSetElement>(null);

  // The parent passes a new function each render; read the latest without re-running the effects.
  const onOpenChangeRef = useRef(onOpenChange);
  useEffect(() => {
    onOpenChangeRef.current = onOpenChange;
  });

  useEffect(() => {
    if (!open) return;
    panel.current
      ?.querySelector<HTMLElement>("input, button")
      ?.focus({ preventScroll: true });
    const onPointerDown = (event: PointerEvent) => {
      const target = event.target as Node;
      if (!panel.current?.contains(target) && !button.current?.contains(target))
        onOpenChangeRef.current(false);
    };
    // Escape anywhere in the panel closes it and puts focus back on its button.
    const onKeyDown = (event: globalThis.KeyboardEvent) => {
      if (
        event.key === "Escape" &&
        panel.current?.contains(document.activeElement)
      ) {
        event.stopPropagation();
        onOpenChangeRef.current(false);
        button.current?.focus();
      }
    };
    document.addEventListener("pointerdown", onPointerDown);
    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.removeEventListener("pointerdown", onPointerDown);
      document.removeEventListener("keydown", onKeyDown);
    };
  }, [open]);

  const close = () => {
    onOpenChange(false);
    button.current?.focus();
  };
  return (
    <>
      <button
        ref={button}
        type="button"
        aria-expanded={open}
        aria-controls={open ? panelId : undefined}
        onClick={() => onOpenChange(!open)}
        className={triggerClass(count > 0)}
      >
        {text.filters.picker(name, count)}
        <ChevronDown
          className={`size-4 transition-transform motion-reduce:transition-none ${open ? "rotate-180" : ""}`}
          aria-hidden
        />
      </button>
      {open && (
        // Anchored to the whole filter row, so it never runs off a phone's right edge.
        <fieldset
          ref={panel}
          id={panelId}
          // Escape here closes this picker only, not Filters ▾ around it (see FiltersButton).
          data-filter-panel=""
          className="absolute top-full left-0 z-20 mt-2 flex w-[min(22rem,100%)] flex-col rounded-xl border border-line bg-card shadow-lg"
        >
          <legend className="sr-only">{name}</legend>
          <div className="max-h-80 overflow-y-auto p-2">{children}</div>
          <div className="flex justify-end border-t border-line px-3 py-2">
            <button type="button" onClick={close} className={textLink}>
              {text.filters.done}
            </button>
          </div>
        </fieldset>
      )}
    </>
  );
}

function Message({ children }: { children: ReactNode }) {
  return <p className="px-2 py-2 text-sm text-ink/70">{children}</p>;
}

/** The category groups a report can be filtered by: transfer groups never count, so they aren't offered. */
function useFilterGroups() {
  const categories = useCategories();
  const groups = (categories.data ?? []).filter((g) => g.kind !== "TRANSFER");
  return { categories, groups };
}

/**
 * The pickers that live inside Filters ▾: by account, category (a whole group or single
 * categories), and merchant. The active filters show as chips under the header (FilterChips).
 */
export function FilterPickers({
  params,
  onChange,
  onMerchantPicked,
}: {
  params: ReportParams;
  onChange: (params: ReportParams) => void;
  /** A merchant picked from a search, so its name outlives the search (the chip, print). */
  onMerchantPicked: (key: string, name: string) => void;
}) {
  const [open, setOpen] = useState<Panel | null>(null);
  const [q, setQ] = useState("");
  const accounts = useAccountOptions();
  const { categories, groups } = useFilterGroups();
  const merchants = useMerchantOptions(q, params.scope, open === "merchants");
  const offered = accountsInScope(accounts.data ?? [], params.scope);

  const set = (field: ListField, value: string) =>
    onChange({ ...params, [field]: toggle(params[field], value) });
  // Choosing a whole group replaces any of its single categories already chosen.
  const toggleGroup = (key: string, children: { key?: string }[]) => {
    const inGroup = new Set(children.map((c) => c.key));
    const rest = params.categoryKeys.filter((k) => !inGroup.has(k));
    onChange({ ...params, categoryKeys: toggle(rest, key) });
  };
  const openChange = (panel: Panel) => (next: boolean) =>
    setOpen(next ? panel : null);

  return (
    <fieldset className="relative m-0 flex min-w-0 flex-wrap gap-2 border-0 p-0">
      <legend className="sr-only">{text.filters.label}</legend>
      <FilterPopover
        name={text.filters.accounts}
        count={params.accountIds.length}
        open={open === "accounts"}
        onOpenChange={openChange("accounts")}
      >
        {accounts.isPending ? (
          <Message>{text.filters.loading}</Message>
        ) : accounts.isError ? (
          <Message>{text.filters.accountsFailed}</Message>
        ) : offered.length === 0 ? (
          <Message>{text.filters.noAccounts}</Message>
        ) : (
          offered.map((a) => (
            <Check
              key={a.id}
              label={a.name ?? ""}
              detail={a.mask ? `••${a.mask}` : a.institutionName}
              checked={params.accountIds.includes(a.id ?? "")}
              onChange={() => set("accountIds", a.id ?? "")}
            />
          ))
        )}
      </FilterPopover>

      <FilterPopover
        name={text.filters.categories}
        count={params.categoryKeys.length}
        open={open === "categories"}
        onOpenChange={openChange("categories")}
      >
        {categories.isPending ? (
          <Message>{text.filters.loading}</Message>
        ) : categories.isError ? (
          <Message>{text.filters.categoriesFailed}</Message>
        ) : groups.length === 0 ? (
          <Message>{text.filters.noCategories}</Message>
        ) : (
          groups.map((g) => {
            const whole = params.categoryKeys.includes(g.key ?? "");
            return (
              <fieldset key={g.key} className="mb-1 border-0 p-0">
                <legend className="px-2 pt-2 pb-1 text-sm font-semibold">
                  {g.name}
                </legend>
                <Check
                  label={text.filters.wholeGroup(g.name ?? "")}
                  checked={whole}
                  onChange={() => toggleGroup(g.key ?? "", g.categories ?? [])}
                />
                {(g.categories ?? []).map((c) => (
                  <Check
                    key={c.key}
                    indent
                    label={c.name ?? ""}
                    // A chosen group already covers its categories.
                    checked={whole || params.categoryKeys.includes(c.key ?? "")}
                    disabled={whole}
                    onChange={() => set("categoryKeys", c.key ?? "")}
                  />
                ))}
              </fieldset>
            );
          })
        )}
      </FilterPopover>

      <FilterPopover
        name={text.filters.merchants}
        count={params.merchantKeys.length}
        open={open === "merchants"}
        onOpenChange={openChange("merchants")}
      >
        <div className="relative mb-1">
          <Search
            className="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-ink/60"
            aria-hidden
          />
          <input
            type="search"
            value={q}
            onChange={(e) => setQ(e.target.value)}
            aria-label={text.filters.searchMerchants}
            placeholder={text.filters.searchMerchants}
            className={`${inputClass} pl-9`}
          />
        </div>
        {merchants.isPending ? (
          <Message>{text.filters.loading}</Message>
        ) : merchants.isError ? (
          <Message>{text.filters.merchantsFailed}</Message>
        ) : (merchants.data ?? []).length === 0 ? (
          <Message>{text.filters.noMerchants}</Message>
        ) : (
          (merchants.data ?? []).map((m) => {
            const key = m.merchantKey ?? "";
            return (
              <Check
                key={key}
                label={m.merchant ?? key}
                detail={
                  m.count != null
                    ? text.filters.merchantCount(m.count)
                    : undefined
                }
                checked={params.merchantKeys.includes(key)}
                onChange={() => {
                  onMerchantPicked(key, m.merchant ?? key);
                  set("merchantKeys", key);
                }}
              />
            );
          })
        )}
      </FilterPopover>
    </fieldset>
  );
}

/** The active filters as removable chips, with Clear filters; nothing when none are active. */
export function FilterChips({
  params,
  onChange,
  merchantNames,
}: {
  params: ReportParams;
  onChange: (params: ReportParams) => void;
  /** Names for merchant keys this page has seen (the report's top merchants and picks). */
  merchantNames: Record<string, string>;
}) {
  const accounts = useAccountOptions();
  const { groups } = useFilterGroups();
  const set = (field: ListField, value: string) =>
    onChange({ ...params, [field]: toggle(params[field], value) });
  const categoryName = new Map<string, string>();
  for (const g of groups) {
    if (g.key) categoryName.set(g.key, g.name ?? g.key);
    for (const c of g.categories ?? [])
      if (c.key) categoryName.set(c.key, c.name ?? c.key);
  }
  const accountName = new Map(
    (accounts.data ?? []).map((a) => [a.id ?? "", a.name ?? ""]),
  );
  const merchantName = (key: string) => merchantNames[key] ?? key;

  const chips: { field: ListField; value: string; label: string }[] = [
    ...params.accountIds.map((value) => ({
      field: "accountIds" as const,
      value,
      label: accountName.get(value) || value,
    })),
    ...params.categoryKeys.map((value) => ({
      field: "categoryKeys" as const,
      value,
      label: categoryName.get(value) ?? value,
    })),
    ...params.merchantKeys.map((value) => ({
      field: "merchantKeys" as const,
      value,
      label: merchantName(value),
    })),
  ];

  if (chips.length === 0) return null;
  return (
    <div className="flex flex-wrap items-center gap-2 print:hidden">
      <ul aria-label={text.filters.active} className="flex flex-wrap gap-2">
        {chips.map((chip) => (
          <li key={`${chip.field}:${chip.value}`}>
            <button
              type="button"
              onClick={() => set(chip.field, chip.value)}
              aria-label={text.filters.remove(chip.label)}
              className="inline-flex h-8 max-w-64 items-center gap-1.5 rounded-full border border-accent/40 bg-accent-tint pr-2 pl-3 text-[13px] font-medium text-accent hover:border-accent focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-accent"
            >
              <span className="truncate">{chip.label}</span>
              <X className="size-3.5 shrink-0" aria-hidden />
            </button>
          </li>
        ))}
      </ul>
      <button
        type="button"
        onClick={() =>
          onChange({
            ...params,
            accountIds: [],
            categoryKeys: [],
            merchantKeys: [],
          })
        }
        className={`${textLink} ml-1`}
      >
        {text.filters.clear}
      </button>
    </div>
  );
}
