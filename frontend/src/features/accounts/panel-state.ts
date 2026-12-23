import { useCallback, useState } from "react";

export type PanelTab = "all" | "assets" | "debts";

const TAB_KEY = "accounts-panel-tab";
const GROUPS_KEY = "accounts-panel-groups";

function read(key: string): string | null {
  try {
    return localStorage.getItem(key);
  } catch {
    return null;
  }
}

function write(key: string, value: string) {
  try {
    localStorage.setItem(key, value);
  } catch {
    // Storage is missing or full; the choice lasts until the page closes.
  }
}

function readTab(): PanelTab {
  const value = read(TAB_KEY);
  return value === "assets" || value === "debts" ? value : "all";
}

function readClosed(): Set<string> {
  try {
    const parsed: unknown = JSON.parse(read(GROUPS_KEY) ?? "[]");
    return new Set(
      Array.isArray(parsed)
        ? parsed.filter((k): k is string => typeof k === "string")
        : [],
    );
  } catch {
    return new Set();
  }
}

/** The panel's chosen tab, remembered in the browser; All when nothing is stored. */
export function usePanelTab() {
  const [tab, setTabState] = useState<PanelTab>(readTab);
  const setTab = useCallback((next: PanelTab) => {
    setTabState(next);
    write(TAB_KEY, next);
  }, []);
  return [tab, setTab] as const;
}

/**
 * The group keys the user collapsed, remembered in the browser; every group starts open. Returns
 * the set, a toggle for one group, and `setAll` to open or close several at once (Expand all).
 */
export function useClosedGroups(): [
  Set<string>,
  (key: string) => void,
  (keys: string[], closed: boolean) => void,
] {
  const [closed, setClosed] = useState<Set<string>>(readClosed);
  const toggle = useCallback((key: string) => {
    setClosed((now) => {
      const next = new Set(now);
      if (next.has(key)) next.delete(key);
      else next.add(key);
      write(GROUPS_KEY, JSON.stringify([...next]));
      return next;
    });
  }, []);
  const setAll = useCallback((keys: string[], close: boolean) => {
    setClosed((now) => {
      const next = new Set(now);
      for (const key of keys) {
        if (close) next.add(key);
        else next.delete(key);
      }
      write(GROUPS_KEY, JSON.stringify([...next]));
      return next;
    });
  }, []);
  return [closed, toggle, setAll];
}
