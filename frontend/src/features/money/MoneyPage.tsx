import { ReviewList } from "@/features/money/ReviewList";
import { text } from "@/features/money/text";
import { PageTitle } from "@/components/PageTitle";

export function MoneyPage() {
  return (
    <div className="flex flex-col gap-6">
      <PageTitle>{text.page.title}</PageTitle>
      <ReviewList />
    </div>
  );
}
