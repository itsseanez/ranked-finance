/* oxlint-disable jsx-a11y/prefer-tag-over-role -- a slider in two directions, which <input type="range"> can't be */
import { useState, type KeyboardEvent, type PointerEvent } from "react";
import { hexToHsv, hsvToHex, parseHex, type Hsv } from "@/lib/accent-color";

const text = {
  wheel: "Color wheel",
  value: (h: number, s: number) =>
    `Hue ${Math.round(h)} degrees, ${Math.round(s * 100)}% strength`,
  brightness: "Brightness",
  code: "Color code",
};

const clamp = (n: number) => Math.max(0, Math.min(1, n));

/**
 * A color wheel: the angle is the hue and the distance from the middle its strength, with a
 * brightness slider and a color code to type. By keyboard, Left/Right turn the hue and Up/Down
 * change the strength.
 */
export function ColorWheel({
  value,
  onChange,
}: {
  value: string;
  onChange: (hex: string) => void;
}) {
  // Kept here, not read back from `value`: black and white have no hue to read back, so the
  // dot would jump to the top while someone drags through them.
  const [hsv, setHsv] = useState<Hsv>(() => hexToHsv(value));
  const [code, setCode] = useState(value);

  const change = (next: Hsv) => {
    const hex = hsvToHex(next);
    setHsv(next);
    setCode(hex);
    onChange(hex);
  };

  const pick = (event: PointerEvent<HTMLDivElement>) => {
    const box = event.currentTarget.getBoundingClientRect();
    const x = event.clientX - box.left - box.width / 2;
    const y = event.clientY - box.top - box.height / 2;
    change({
      h: ((Math.atan2(x, -y) * 180) / Math.PI + 360) % 360,
      s: clamp(Math.hypot(x, y) / (box.width / 2)),
      // On black every hue looks the same, so the first touch brings the color back.
      v: hsv.v < 0.05 ? 1 : hsv.v,
    });
  };

  const onKeyDown = (event: KeyboardEvent) => {
    const { h, s } = hsv;
    const next = {
      ArrowLeft: { h: (h + 355) % 360, s },
      ArrowRight: { h: (h + 5) % 360, s },
      ArrowUp: { h, s: clamp(s + 0.05) },
      ArrowDown: { h, s: clamp(s - 0.05) },
    }[event.key];
    if (!next) return;
    event.preventDefault();
    change({ ...hsv, ...next });
  };

  const angle = (hsv.h * Math.PI) / 180;
  return (
    <div className="flex flex-col items-center gap-3">
      <div
        role="slider"
        tabIndex={0}
        aria-label={text.wheel}
        aria-valuemin={0}
        aria-valuemax={360}
        aria-valuenow={Math.round(hsv.h)}
        aria-valuetext={text.value(hsv.h, hsv.s)}
        onKeyDown={onKeyDown}
        onPointerDown={(event) => {
          event.currentTarget.setPointerCapture(event.pointerId);
          pick(event);
        }}
        onPointerMove={(event) => {
          if (event.currentTarget.hasPointerCapture(event.pointerId))
            pick(event);
        }}
        className="color-wheel relative size-36 cursor-crosshair touch-none rounded-full focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ink"
      >
        <span
          aria-hidden
          className="pointer-events-none absolute size-5 -translate-1/2 rounded-full border-2 border-white shadow-[0_0_0_1px_rgb(0_0_0/0.5)]"
          style={{
            left: `${50 + 50 * hsv.s * Math.sin(angle)}%`,
            top: `${50 - 50 * hsv.s * Math.cos(angle)}%`,
            backgroundColor: hsvToHex(hsv),
          }}
        />
      </div>
      <input
        type="range"
        min={0}
        max={100}
        value={Math.round(hsv.v * 100)}
        aria-label={text.brightness}
        onChange={(event) =>
          change({ ...hsv, v: Number(event.target.value) / 100 })
        }
        className="h-3 w-full cursor-pointer appearance-none rounded-full border border-ink/15 focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ink [&::-moz-range-thumb]:size-5 [&::-moz-range-thumb]:rounded-full [&::-moz-range-thumb]:border-2 [&::-moz-range-thumb]:border-black/50 [&::-moz-range-thumb]:bg-white [&::-webkit-slider-thumb]:size-5 [&::-webkit-slider-thumb]:appearance-none [&::-webkit-slider-thumb]:rounded-full [&::-webkit-slider-thumb]:border-2 [&::-webkit-slider-thumb]:border-black/50 [&::-webkit-slider-thumb]:bg-white"
        style={{
          backgroundImage: `linear-gradient(to right, #000, ${hsvToHex({ ...hsv, v: 1 })})`,
        }}
      />
      <label className="flex w-full items-center justify-between gap-3 text-sm text-ink/70">
        {text.code}
        <input
          value={code}
          spellCheck={false}
          autoComplete="off"
          onChange={(event) => {
            setCode(event.target.value);
            const hex = parseHex(event.target.value);
            if (!hex) return;
            setHsv(hexToHsv(hex));
            onChange(hex);
          }}
          onBlur={() => setCode(hsvToHex(hsv))}
          className="h-9 w-28 rounded-lg border border-line bg-card px-2.5 text-ink focus-visible:outline-2 focus-visible:outline-offset-1 focus-visible:outline-accent"
        />
      </label>
    </div>
  );
}
