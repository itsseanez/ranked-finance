import { SegmentedControl } from "@/components/SegmentedControl";
import { text } from "@/features/plan/text";
import { useCanEdit } from "@/lib/can-edit";
import { messageFor } from "@/lib/errors";
import { type PayoffOrder, useSetPayoffOrder } from "@/lib/plan";

/** Highest APR or smallest balance first. Shows the choice while it saves. */
export function PayoffOrderToggle({
  value,
  rankName,
}: {
  value: string;
  rankName: string;
}) {
  const setOrder = useSetPayoffOrder();
  // A guest follows the plan but doesn't choose its order.
  const canEdit = useCanEdit();
  const shown = (
    setOrder.isPending ? setOrder.variables : value
  ) as PayoffOrder;
  if (!canEdit) return null;
  return (
    <div className="flex flex-col items-start gap-1 @min-[38rem]:items-end">
      <SegmentedControl
        legend={text.payoffOrder.legend(rankName)}
        value={shown}
        onChange={(order) => setOrder.mutate(order)}
        options={[
          { value: "highest_apr", label: text.payoffOrder.highestApr },
          {
            value: "smallest_balance",
            label: text.payoffOrder.smallestBalance,
          },
        ]}
      />
      <p className="text-xs text-ink/70">{text.payoffOrder.hint(shown)}</p>
      {setOrder.isError && (
        <p role="alert" className="text-sm text-debt">
          {messageFor(setOrder.error)}
        </p>
      )}
    </div>
  );
}
