import { SegmentedControl } from "@/components/SegmentedControl";
import { text } from "@/features/reports/text";
import type { ReportScope } from "@/features/reports/url-state";

/** Household or Just me, on the pages under Reports. */
export function ScopeSwitch({
  value,
  onChange,
}: {
  value: ReportScope;
  onChange: (scope: ReportScope) => void;
}) {
  return (
    <SegmentedControl<ReportScope>
      legend={text.scope.legend}
      options={[
        { value: "household", label: text.scope.household },
        { value: "me", label: text.scope.me },
      ]}
      value={value}
      onChange={onChange}
    />
  );
}
