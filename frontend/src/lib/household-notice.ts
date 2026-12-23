import { useSyncExternalStore } from "react";

/**
 * A notice to show once the app has moved the person out of a household they no longer belong to
 * (403 `household_access_ended`): the name of the household they lost. Kept outside React so the
 * query client's error handler can set it; the shell's notice reads it with useHouseholdNotice.
 */
let endedHousehold: string | null = null;
const listeners = new Set<() => void>();

function emit() {
  for (const listener of listeners) listener();
}

/** Remembers the household whose access ended. An earlier, unread notice is kept. */
export function setHouseholdNotice(householdName: string) {
  if (endedHousehold !== null) return;
  endedHousehold = householdName;
  emit();
}

export function clearHouseholdNotice() {
  if (endedHousehold === null) return;
  endedHousehold = null;
  emit();
}

function subscribe(listener: () => void) {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

/** The household whose access ended, or null when there's nothing to say. */
export function useHouseholdNotice(): string | null {
  return useSyncExternalStore(
    subscribe,
    () => endedHousehold,
    () => endedHousehold,
  );
}
