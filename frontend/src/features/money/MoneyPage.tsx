import { ReviewList } from "@/features/money/ReviewList";
import { text } from "@/features/money/text";

export function MoneyPage() {
  return (
    <div className="flex max-w-3xl flex-col gap-6">
      <h1 className="text-2xl font-semibold">{text.page.title}</h1>
      <ReviewList />
    </div>
  );
}
