import { UserRound } from "lucide-react";
import { useState } from "react";
import { personInitials } from "@/lib/initials";

type AvatarProps = {
  /** The person's name; its initials show when there's no photo. Omit for a placeholder (a pending invite). */
  name?: string;
  /** The photo's URL (personPhotoUrl), or null when they have none. */
  photoUrl?: string | null;
  size?: "sm" | "md" | "lg";
  /** A ring color (the household's rank color): a 2px ring, and a light wash behind initials. */
  ringColor?: string;
};

const sizes = {
  sm: "size-6 text-[10px]",
  md: "size-9 text-[13px]",
  lg: "size-16 text-xl",
};

/**
 * A person as a round avatar: their photo, or their initials on a neutral tint when there's none or
 * it fails to load. Without a name it's a dashed placeholder, for someone not here yet. Decorative:
 * the name is always written next to it.
 */
export function Avatar({
  name,
  photoUrl,
  size = "md",
  ringColor,
}: AvatarProps) {
  // The URL that failed, so a new photo (a new version in the URL) gets its own try.
  const [failed, setFailed] = useState<string | null>(null);
  const circle = `grid shrink-0 place-items-center overflow-hidden rounded-full ${sizes[size]}`;
  const ring = ringColor ? { border: `2px solid ${ringColor}` } : undefined;

  if (name === undefined) {
    return (
      <span
        className={`${circle} border border-dashed border-ink/40 text-ink/60`}
        aria-hidden
      >
        <UserRound className="size-1/2" />
      </span>
    );
  }
  if (photoUrl && failed !== photoUrl) {
    return (
      <span className={`${circle} bg-ink/5`} style={ring} aria-hidden>
        <img
          src={photoUrl}
          alt=""
          loading="lazy"
          className="size-full object-cover"
          onError={() => setFailed(photoUrl)}
        />
      </span>
    );
  }
  return (
    <span
      className={`${circle} font-semibold text-ink ${ringColor ? "" : "bg-ink/10"}`}
      style={
        ringColor
          ? {
              ...ring,
              backgroundColor: `color-mix(in srgb, ${ringColor} 14%, transparent)`,
            }
          : undefined
      }
      aria-hidden
    >
      {personInitials(name)}
    </span>
  );
}
