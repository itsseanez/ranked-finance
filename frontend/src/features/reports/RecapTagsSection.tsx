import { Link } from "react-router";
import { TagDot } from "@/components/TagChip";
import type { MonthlyRecap } from "@/features/reports/api";
import { drillButton } from "@/features/reports/DataTable";
import { RecapSection } from "@/features/reports/RecapSection";
import { text } from "@/features/reports/text";
import { formatMoney } from "@/lib/money";
import { tagReportPath } from "@/lib/tags";

/** What was spent under each tag, largest first; a tag opens its own page in the same scope. */
export function RecapTagsSection({
  title,
  tags,
  currency,
  withScope,
}: {
  title: string;
  tags: NonNullable<MonthlyRecap["tags"]>;
  currency: string;
  withScope: (path: string) => string;
}) {
  const t = text.recaps.tags;
  return (
    <RecapSection title={title}>
      {tags.length === 0 ? (
        <p className="text-sm text-ink/70">{t.empty}</p>
      ) : (
        <div className="flex flex-col gap-3">
          <ul aria-label={title} className="flex flex-col divide-y divide-line">
            {tags.map((tag) => (
              <li
                key={tag.id}
                className="flex items-center gap-3 py-2.5 first:pt-0 last:pb-0"
              >
                <TagDot color={tag.color} />
                <Link
                  to={withScope(tagReportPath(tag.id ?? ""))}
                  className={`${drillButton} min-w-0 truncate text-[15px] font-medium`}
                >
                  {tag.name}
                </Link>
                <span className="text-sm text-ink/70">
                  {t.count(tag.count ?? 0)}
                </span>
                <span className="ml-auto shrink-0 text-[15px] font-semibold tabular-nums">
                  {formatMoney(tag.spending ?? "0", currency, { cents: true })}
                </span>
              </li>
            ))}
          </ul>
          {tags.length > 1 && <p className="text-sm text-ink/70">{t.note}</p>}
        </div>
      )}
    </RecapSection>
  );
}
