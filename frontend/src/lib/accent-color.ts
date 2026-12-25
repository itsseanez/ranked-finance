/** Turns one color someone picked into the accent tokens, so any pick stays readable. */

/** Hue in degrees, saturation and value (brightness) 0 to 1: a color wheel that fades to white. */
export type Hsv = { h: number; s: number; v: number };

/** What a picked color becomes; see the custom accent in theme.css. */
export type AccentTokens = {
  /** Buttons: the exact pick, and black or white text on it. */
  fill: string;
  on: string;
  /** Text and links in light and dark mode. */
  light: string;
  dark: string;
  /** Bars and chart lines in light and dark mode. */
  lightLine: string;
  darkLine: string;
};

/** "#rrggbb" in lowercase from a typed color, or null when it isn't one. */
export function parseHex(text: string): string | null {
  const digits = text.trim().replace(/^#/, "").toLowerCase();
  if (/^[0-9a-f]{6}$/.test(digits)) return `#${digits}`;
  if (/^[0-9a-f]{3}$/.test(digits))
    return `#${[...digits].map((d) => d + d).join("")}`;
  return null;
}

const channels = (hex: string) =>
  [1, 3, 5].map((i) => parseInt(hex.slice(i, i + 2), 16));

const toHex = (rgb: number[]) =>
  `#${rgb.map((v) => Math.round(v).toString(16).padStart(2, "0")).join("")}`;

/** WCAG relative luminance. */
function luminance(hex: string): number {
  const [r, g, b] = channels(hex).map((v) => {
    const c = v / 255;
    return c <= 0.04045 ? c / 12.92 : ((c + 0.055) / 1.055) ** 2.4;
  });
  return 0.2126 * r + 0.7152 * g + 0.0722 * b;
}

/** The WCAG contrast ratio between two colors, 1 to 21. */
export function contrast(a: string, b: string): number {
  const [x, y] = [luminance(a), luminance(b)];
  return (Math.max(x, y) + 0.05) / (Math.min(x, y) + 0.05);
}

/** The color itself, or mixed toward black or white just far enough to reach `ratio`. */
function readable(
  hex: string,
  on: string,
  ratio: number,
  toward: 0 | 255,
): string {
  const rgb = channels(hex);
  for (let step = 0; step < 100; step++) {
    const mixed = toHex(rgb.map((v) => v + ((toward - v) * step) / 100));
    if (contrast(mixed, on) >= ratio) return mixed;
  }
  return toHex([toward, toward, toward]);
}

/** Every accent token for a picked color. The surfaces are theme.css's tint and card. */
export function accentTokens(pick: string): AccentTokens {
  return {
    fill: pick,
    on:
      contrast("#0a0a0a", pick) >= contrast("#ffffff", pick)
        ? "#0a0a0a"
        : "#ffffff",
    light: readable(pick, "#f4f4f4", 4.5, 0),
    dark: readable(pick, "#2e2e2e", 4.5, 255),
    lightLine: readable(pick, "#ffffff", 3, 0),
    darkLine: readable(pick, "#212121", 3, 255),
  };
}

export function hexToHsv(hex: string): Hsv {
  const [r, g, b] = channels(hex).map((c) => c / 255);
  const v = Math.max(r, g, b);
  const range = v - Math.min(r, g, b);
  if (range === 0) return { h: 0, s: 0, v };
  const sector =
    v === r
      ? ((g - b) / range + 6) % 6
      : v === g
        ? (b - r) / range + 2
        : (r - g) / range + 4;
  return { h: sector * 60, s: range / v, v };
}

export function hsvToHex({ h, s, v }: Hsv): string {
  const channel = (n: number) => {
    const k = (n + h / 60) % 6;
    return 255 * (v - v * s * Math.max(0, Math.min(k, 4 - k, 1)));
  };
  return toHex([channel(5), channel(3), channel(1)]);
}
