import { Link } from "react-router";
import { useReviewCount } from "@/features/money/api";
import { text } from "@/features/money/text";

/** "{n} to review", linking to the Review list. Hidden when there's nothing to review. */
export function ReviewCount({ className }: { className: string }) {
  const count = useReviewCount();
  const n = (count.data?.uncategorized ?? 0) + (count.data?.transfers ?? 0);
  if (n === 0) return null;
  return (
    <Link to="/money" className={className}>
      {text.review.count(n)}
    </Link>
  );
}
