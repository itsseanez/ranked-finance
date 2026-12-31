import { useState } from "react";

/**
 * The transactions ticked in a list, for bulk tagging. `listKey` names what the list shows: when it
 * changes (another period, search, or filter), the selection starts empty, without an effect.
 */
export function useRowSelection(listKey: string) {
  const [state, setState] = useState<{ key: string; ids: Set<string> }>({
    key: listKey,
    ids: new Set(),
  });
  const ids = state.key === listKey ? state.ids : new Set<string>();
  return {
    ids,
    toggle: (id: string) =>
      setState((now) => {
        const next = new Set(now.key === listKey ? now.ids : []);
        if (next.has(id)) next.delete(id);
        else next.add(id);
        return { key: listKey, ids: next };
      }),
    clear: () => setState({ key: listKey, ids: new Set() }),
  };
}
