import { SegmentedControl } from "@/components/SegmentedControl";
import { messageFor } from "@/lib/errors";
import { type EstimateView, useSetEstimateView } from "@/lib/estimates";
import type { EstimatesView } from "@/lib/ranks";
import { text } from "@/features/ranks/text";

const views: EstimateView[] = ["conservative", "standard", "generous"];

/**
 * Conservative, standard, or generous growth for projected dates, worst case to best. Choosing one
 * saves it for the user, so Plan and Home follow. While saving, the new choice shows; if saving
 * fails, the saved choice comes back with the error.
 */
export function EstimateToggle({ estimates }: { estimates: EstimatesView }) {
  const save = useSetEstimateView();
  const saved = (estimates.chosen ?? "standard") as EstimateView;
  const shown = save.isPending && save.variables ? save.variables : saved;
  const rateOf = (view: EstimateView) =>
    estimates.options?.find((o) => o.view === view)?.annualGrowth;
  return (
    <div className="flex flex-col items-center gap-1">
      <SegmentedControl
        legend={text.estimates.legend}
        value={shown}
        onChange={(view) => {
          // One save at a time: two in flight could finish out of order.
          if (view !== shown && !save.isPending) save.mutate(view);
        }}
        options={views.map((view) => ({
          value: view,
          label: text.estimates.option(view, rateOf(view)),
        }))}
      />
      <p className="text-center text-xs text-ink/70">
        {text.estimates.description}
      </p>
      {save.isError && (
        <p role="alert" className="text-sm text-debt">
          {messageFor(save.error)}
        </p>
      )}
    </div>
  );
}
