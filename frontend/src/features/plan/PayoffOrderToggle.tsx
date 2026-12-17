import { SegmentedControl } from "@/components/SegmentedControl";
import { text } from "@/features/plan/text";
import { messageFor } from "@/lib/errors";
import { type PayoffOrder, useSetPayoffOrder } from "@/lib/plan";

/** Highest APR first or smallest balance first. Shows the choice while it saves. */
export function PayoffOrderToggle({
  value,
  rankName,
}: {
  value: string;
  rankName: string;
}) {
  const setOrder = useSetPayoffOrder();
  const shown = (
    setOrder.isPending ? setOrder.variables : value
  ) as PayoffOrder;
  return (
    <div>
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
      {setOrder.isError && (
        <p role="alert" className="mt-1 text-sm text-debt">
          {messageFor(setOrder.error)}
        </p>
      )}
    </div>
  );
}
