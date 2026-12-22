import { renderHook, act } from "@testing-library/react";
import { afterEach, describe, expect, it, vi } from "vitest";
import { useClosedGroups, usePanelTab } from "@/features/accounts/panel-state";

afterEach(() => {
  localStorage.clear();
  vi.restoreAllMocks();
});

describe("panel state", () => {
  it("allIsTheDefaultTabAndTheTabIsRemembered", () => {
    const first = renderHook(() => usePanelTab());
    expect(first.result.current[0]).toBe("all");
    act(() => first.result.current[1]("debts"));
    expect(first.result.current[0]).toBe("debts");
    first.unmount();
    expect(renderHook(() => usePanelTab()).result.current[0]).toBe("debts");
  });

  it("anUnknownStoredTabFallsBackToAll", () => {
    localStorage.setItem("accounts-panel-tab", "nonsense");
    expect(renderHook(() => usePanelTab()).result.current[0]).toBe("all");
  });

  it("aGroupCollapsesAndStaysCollapsed", () => {
    const first = renderHook(() => useClosedGroups());
    act(() => first.result.current[1]("cash"));
    expect(first.result.current[0].has("cash")).toBe(true);
    first.unmount();
    const again = renderHook(() => useClosedGroups());
    expect(again.result.current[0].has("cash")).toBe(true);
    act(() => again.result.current[1]("cash"));
    expect(again.result.current[0].has("cash")).toBe(false);
  });

  it("setAllOpensOrClosesEveryGivenGroupAndIsRemembered", () => {
    const first = renderHook(() => useClosedGroups());
    act(() => first.result.current[1]("cash"));
    act(() => first.result.current[2](["cash", "loans"], false));
    expect([...first.result.current[0]]).toEqual([]);
    act(() => first.result.current[2](["cash", "loans"], true));
    expect([...first.result.current[0]].sort()).toEqual(["cash", "loans"]);
    first.unmount();
    const again = renderHook(() => useClosedGroups());
    expect([...again.result.current[0]].sort()).toEqual(["cash", "loans"]);
  });

  it("storageThrowingFallsBackToDefaults", () => {
    vi.spyOn(Storage.prototype, "getItem").mockImplementation(() => {
      throw new Error("blocked");
    });
    vi.spyOn(Storage.prototype, "setItem").mockImplementation(() => {
      throw new Error("blocked");
    });
    const tab = renderHook(() => usePanelTab());
    const groups = renderHook(() => useClosedGroups());
    expect(tab.result.current[0]).toBe("all");
    expect(groups.result.current[0].size).toBe(0);
    act(() => tab.result.current[1]("assets"));
    act(() => groups.result.current[1]("loans"));
    expect(tab.result.current[0]).toBe("assets");
    expect(groups.result.current[0].has("loans")).toBe(true);
  });
});
