import type { QueryClient } from "@tanstack/react-query";
import { ApiError } from "@/lib/api-client";
import { setHouseholdNotice } from "@/lib/household-notice";
import { type Me, meQueryKey } from "@/lib/me";

/**
 * Starts over in the household the session now works in, after a switch, a new household, joining,
 * leaving, or losing access: goes Home and resets every query, `me` included, so nothing from the
 * old household (its data, its name, the person's role there) renders while the new answers load.
 */
export function startOverInHousehold(
  client: QueryClient,
  navigate: (to: string) => void,
): Promise<unknown> {
  navigate("/");
  return client.resetQueries();
}

/** Query clients starting over after `household_access_ended`. */
const restarting = new WeakSet<QueryClient>();

/**
 * Handles the two household answers any request can get, and says whether it did:
 *
 * - 409 `no_household`: the person has no household (left or removed from the last one). Refetching
 *   `me` shows the no-household page in place of the app.
 * - 403 `household_access_ended`: they were removed from the session's household, and the server
 *   already moved the session to another one (or none). Note which household was lost, then start
 *   over there.
 */
export function handleHouseholdError(
  client: QueryClient,
  error: unknown,
  navigate: (to: string) => void,
): boolean {
  if (!(error instanceof ApiError)) return false;
  if (error.code === "no_household") {
    void client.invalidateQueries({ queryKey: meQueryKey });
    return true;
  }
  if (error.code === "household_access_ended") {
    // Several requests in flight can all get it; start over once, until `me` has been refetched.
    if (restarting.has(client)) return true;
    restarting.add(client);
    const lost = client.getQueryData<Me>(meQueryKey)?.household;
    if (lost?.id && lost.name)
      setHouseholdNotice({ id: lost.id, name: lost.name });
    void startOverInHousehold(client, navigate)
      .catch(() => {})
      .finally(() => restarting.delete(client));
    return true;
  }
  return false;
}
