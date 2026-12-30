import { FormError } from "@/components/Field";
import { NetWorthCard } from "@/components/NetWorthCard";
import { CompareCard } from "@/features/home/CompareCard";
import { RankBadge } from "@/features/home/RankBadge";
import { RoadToLegend } from "@/features/home/RoadToLegend";
import { text } from "@/features/home/text";
import { useRanks } from "@/lib/ranks";

/** Home: the household's net worth first, then its rank and the road to Legend. */
export function HomePage() {
  const ranks = useRanks();

  return (
    <div className="flex flex-col gap-6">
      <h1 className="sr-only">{text.page.title}</h1>
      <NetWorthCard badge={ranks.data && <RankBadge view={ranks.data} />} />
      {ranks.isError ? (
        <FormError message={text.ranks.loadFailed} />
      ) : ranks.data ? (
        <RoadToLegend view={ranks.data} />
      ) : null}
      <CompareCard />
    </div>
  );
}
