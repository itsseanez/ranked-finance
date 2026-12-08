import { useState } from "react";

type InstitutionMarkProps = {
  /** The bank login the account came from; hand-entered accounts have none. */
  connectionId?: string | null;
  /** The bank's name, or the account's when it has no bank. Its first letter is the fallback. */
  name: string;
  size?: "md" | "lg";
};

const boxes = {
  md: "size-9 rounded-lg text-sm",
  lg: "size-12 rounded-xl text-lg",
};

/**
 * The bank's logo beside an account, when its provider supplied one; otherwise a tile with the
 * first letter of its name. Decorative: the name is always written next to it.
 */
export function InstitutionMark({
  connectionId,
  name,
  size = "md",
}: InstitutionMarkProps) {
  // A bank with no logo answers 404; the image's error switches this account to the letter.
  const [noLogo, setNoLogo] = useState(false);
  const box = `grid shrink-0 place-items-center overflow-hidden ${boxes[size]}`;

  if (connectionId && !noLogo) {
    return (
      <span className={box} aria-hidden>
        <img
          src={`/api/v1/connections/${connectionId}/logo`}
          alt=""
          loading="lazy"
          className="size-full object-contain"
          onError={() => setNoLogo(true)}
        />
      </span>
    );
  }
  return (
    <span className={`${box} bg-black/5 font-semibold`} aria-hidden>
      {name.trim().charAt(0).toUpperCase()}
    </span>
  );
}
