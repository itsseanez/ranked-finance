import { renderHook } from "@testing-library/react";
import { afterEach, describe, expect, it } from "vitest";
import { useScrollLock } from "@/lib/use-scroll-lock";

const overflow = () => document.documentElement.style.overflow;
/** What the desktop content column locks itself on. */
const columnLocked = () => "scrollLock" in document.documentElement.dataset;

afterEach(() => {
  document.documentElement.style.overflow = "";
});

describe("useScrollLock", () => {
  it("locksWhileActive", () => {
    const lock = renderHook(() => useScrollLock(true));
    expect(overflow()).toBe("hidden");

    lock.unmount();
    expect(overflow()).toBe("");
  });

  it("nestedLocksUnlockOnlyWhenTheLastCloses", () => {
    const outer = renderHook(() => useScrollLock(true));
    const inner = renderHook(() => useScrollLock(true));

    inner.unmount();
    expect(overflow()).toBe("hidden");
    expect(columnLocked()).toBe(true);

    outer.unmount();
    expect(overflow()).toBe("");
    expect(columnLocked()).toBe(false);
  });

  it("inactiveDoesNothing", () => {
    renderHook(() => useScrollLock(false));
    expect(overflow()).toBe("");
  });
});
