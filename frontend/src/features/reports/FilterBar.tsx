import { Search, X } from "lucide-react";
import { useState } from "react";
import {
  FilterCheck,
  FilterMessage,
  FilterPopover,
} from "@/components/FilterPopover";
import { inputClass, textLink } from "@/components/styles";
import { TagFilterPicker } from "@/components/TagFilterPicker";
import {
  accountsInScope,
  useAccountOptions,
  useMerchantOptions,
} from "@/features/reports/api";
import { text } from "@/features/reports/text";
import { NO_FILTERS, type ReportParams } from "@/features/reports/url-state";
import { useCategories } from "@/lib/categories";
import { useTags } from "@/lib/tags";

type Panel = "accounts" | "categories" | "merchants" | "tags";
type ListField = "accountIds" | "categoryKeys" | "merchantKeys" | "tagIds";

const toggle = (list: string[], value: string) =>
  list.includes(value) ? list.filter((v) => v !== value) : [...list, value];

/** The category groups a report can be filtered by: transfer groups never count, so they aren't offered. */
function useFilterGroups() {
  const categories = useCategories();
  const groups = (categories.data ?? []).filter((g) => g.kind !== "TRANSFER");
  return { categories, groups };
}

/**
 * The pickers that live inside Filters ▾: by account, category (a whole group or single
 * categories), merchant, and tag. The active filters show as chips under the header (FilterChips).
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
          <FilterMessage>{text.filters.loading}</FilterMessage>
        ) : accounts.isError ? (
          <FilterMessage>{text.filters.accountsFailed}</FilterMessage>
        ) : offered.length === 0 ? (
          <FilterMessage>{text.filters.noAccounts}</FilterMessage>
        ) : (
          offered.map((a) => (
            <FilterCheck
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
          <FilterMessage>{text.filters.loading}</FilterMessage>
        ) : categories.isError ? (
          <FilterMessage>{text.filters.categoriesFailed}</FilterMessage>
        ) : groups.length === 0 ? (
          <FilterMessage>{text.filters.noCategories}</FilterMessage>
        ) : (
          groups.map((g) => {
            const whole = params.categoryKeys.includes(g.key ?? "");
            return (
              <fieldset key={g.key} className="mb-1 border-0 p-0">
                <legend className="px-2 pt-2 pb-1 text-sm font-semibold">
                  {g.name}
                </legend>
                <FilterCheck
                  label={text.filters.wholeGroup(g.name ?? "")}
                  checked={whole}
                  onChange={() => toggleGroup(g.key ?? "", g.categories ?? [])}
                />
                {(g.categories ?? []).map((c) => (
                  <FilterCheck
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
          <FilterMessage>{text.filters.loading}</FilterMessage>
        ) : merchants.isError ? (
          <FilterMessage>{text.filters.merchantsFailed}</FilterMessage>
        ) : (merchants.data ?? []).length === 0 ? (
          <FilterMessage>{text.filters.noMerchants}</FilterMessage>
        ) : (
          (merchants.data ?? []).map((m) => {
            const key = m.merchantKey ?? "";
            return (
              <FilterCheck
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

      <TagFilterPicker
        tagIds={params.tagIds}
        untagged={params.untagged}
        onChange={(tags) => onChange({ ...params, ...tags })}
        open={open === "tags"}
        onOpenChange={openChange("tags")}
      />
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
  const tags = useTags(params.tagIds.length > 0);
  const tagName = (id: string) =>
    tags.data?.find((t) => t.id === id)?.name ??
    (tags.isSuccess ? text.filters.missingTag : text.filters.loading);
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

  const chips: {
    field: ListField | "untagged";
    value: string;
    label: string;
  }[] = [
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
    ...params.tagIds.map((value) => ({
      field: "tagIds" as const,
      value,
      label: tagName(value),
    })),
    ...(params.untagged
      ? [
          {
            field: "untagged" as const,
            value: "",
            label: text.filters.untagged,
          },
        ]
      : []),
  ];

  if (chips.length === 0) return null;
  return (
    <div className="flex flex-wrap items-center gap-2 print:hidden">
      <ul aria-label={text.filters.active} className="flex flex-wrap gap-2">
        {chips.map((chip) => (
          <li key={`${chip.field}:${chip.value}`}>
            <button
              type="button"
              onClick={() =>
                chip.field === "untagged"
                  ? onChange({ ...params, untagged: false })
                  : set(chip.field, chip.value)
              }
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
            ...NO_FILTERS,
          })
        }
        className={`${textLink} ml-1`}
      >
        {text.filters.clear}
      </button>
    </div>
  );
}
