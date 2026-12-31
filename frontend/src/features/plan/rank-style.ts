import type { CSSProperties } from "react";
import { rankAccent, rankBanners } from "@/lib/ranks";

/** A rank's colors for its crest tint and progress bar: banner tones plus the rank's own accent. */
export function rankStyle(key: string | undefined): CSSProperties | undefined {
  const banner = key ? rankBanners[key] : undefined;
  return (
    banner &&
    ({
      "--banner-light": banner.light,
      "--banner-dark": banner.dark,
      "--rank-accent": rankAccent(key),
    } as CSSProperties)
  );
}
