import { useState } from "react";
import { categoryLook } from "@/components/category-icons";
import { IconTile } from "@/components/IconTile";

type TransactionMarkProps = {
  /** The transaction's category, like `food.groceries`; none shows a neutral tag. */
  categoryKey?: string | null;
  /** The merchant's stored logo, when the provider supplied one. */
  merchantLogoId?: string | null;
  /** The tile color worked out from that logo (`#rrggbb`); none shows the neutral tile. */
  merchantLogoColor?: string | null;
};

const tile = "grid size-9 shrink-0 place-items-center rounded-[10px]";

/**
 * A tile beside a transaction: the merchant's logo when there is one, otherwise its category's
 * icon. Decorative: the merchant and category are always written as text next to it.
 */
export function TransactionMark({
  categoryKey,
  merchantLogoId,
  merchantLogoColor,
}: TransactionMarkProps) {
  // A logo that fails to load switches this row to the category icon, like InstitutionMark.
  const [failedId, setFailedId] = useState<string | null>(null);
  const look = categoryLook(categoryKey);

  if (merchantLogoId && failedId !== merchantLogoId) {
    return (
      <span
        className={`${tile} overflow-hidden`}
        style={{
          backgroundColor: merchantLogoColor ?? categoryLook(null).background,
        }}
        aria-hidden
      >
        <img
          src={`/api/v1/merchant-logos/${merchantLogoId}`}
          alt=""
          loading="lazy"
          className="size-full object-contain"
          onError={() => setFailedId(merchantLogoId)}
        />
      </span>
    );
  }
  return <IconTile Icon={look.Icon} color={look.background} size="lg" />;
}
