import { formatMoney } from "@/lib/money";
import type { PlanStep } from "@/lib/plan";
import { percentOf } from "@/lib/rank-text";
import type { RankView } from "@/lib/ranks";

/** What step text needs besides the step: the plan's currency and the ladder's names and numbers. */
export type StepContext = { currency: string; ladder: RankView[] };

export const capital = (sentence: string) =>
  sentence.replace(/^./, (c) => c.toUpperCase());

export const rankName = (key: string | undefined, ladder: RankView[]) =>
  ladder.find((r) => r.key === key)?.name ?? capital(key ?? "");

/** "the Capital One card", or a plain phrase when the account has no name. */
const account = (step: PlanStep) =>
  step.accountName ? `the ${step.accountName}` : "this debt";

/** A step's heading, from its action and numbers. */
export function stepTitle(
  step: PlanStep,
  { currency, ladder }: StepContext,
): string {
  const money = (v: string) => formatMoney(v, currency);
  switch (step.action) {
    case "add_account":
      return "Add your first account";
    case "choose_emergency_fund":
      return "Choose your emergency fund account";
    case "save_emergency_fund":
      return step.target
        ? `Emergency fund to ${money(step.target)}`
        : "Grow your emergency fund";
    case "pay_off_debt":
      return `Pay off ${account(step)}`;
    case "enter_apr":
      return `Enter the APR on ${step.accountName ?? "your debt"}`;
    case "build_cover":
      return step.target
        ? `Emergency fund to ${money(step.target)} to cover ${account(step)}`
        : `Build an emergency fund to cover ${account(step)}`;
    case "covered":
      return `Keep or pay off ${account(step)}`;
    case "no_high_interest_debt": {
      const maxApr = ladder.find((r) => r.key === "silver")?.params?.maxApr;
      return maxApr
        ? `No cards or loans over ${new Intl.NumberFormat(undefined, { maximumFractionDigits: 2 }).format(Number(maxApr))}% APR`
        : "No high-interest cards or loans";
    }
    case "invest_share": {
      const share = ladder.find((r) => r.key === "platinum")?.params
        ?.investedShare;
      return share
        ? `Invest ${percentOf(share)}% of your income`
        : "Invest a share of your income";
    }
    case "reach_livable":
      return step.target
        ? `Reach ${money(step.target)} you could live off`
        : `Reach ${rankName(step.rank, ladder)}`;
    case "goal":
      return step.name ?? "";
    default:
      return rankName(step.rank, ladder);
  }
}
