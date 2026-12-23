import { ApiError } from "@/lib/api-client";
import type { components } from "@/lib/api-schema";

/** Every `error` code the API sends (ADR 0014), from the generated OpenAPI types. */
export type ErrorCode = components["schemas"]["ApiProblem"]["error"];
type ApiProblem = components["schemas"]["ApiProblem"];

const GENERIC = "Something went wrong. Try again.";

/** One message per code. Adding a code to the backend fails the type check until it has one here. */
export const errorMessages: Record<ErrorCode, string> = {
  unauthenticated: "You're signed out. Sign in again.",
  setup_incomplete: "Finish setting up your passkey first.",
  forbidden: "That request was blocked. Reload the page and try again.",
  setup_closed: "This app is already set up. Sign in with your passkey.",
  invalid_setup_code:
    "That setup code isn't right. If the server restarted, use the newest code in its log.",
  not_found: "That couldn't be found. It may have been deleted.",
  validation_failed: "Some fields need fixing. Check them and try again.",
  conflict: "That change couldn't be made. Reload the page and try again.",
  method_not_allowed: "That action isn't supported.",
  internal_error: "Something went wrong on our end. Try again.",
  last_passkey: "You can't delete your only passkey. Add another one first.",
  owner_mismatch:
    "This server is set up for a different owner email. Check OWNER_EMAIL.",
  provider_not_configured:
    "Bank linking isn't set up on this server. Add the Plaid keys to turn it on.",
  connection_limit_reached:
    "This server has used all of its bank connections. Disconnecting one doesn't free a slot.",
  duplicate_connection:
    "This bank login is already connected. Use Reconnect on it instead.",
  provider_unavailable:
    "The bank connection service can't be reached right now. Try again in a few minutes.",
  link_failed: "The bank connection couldn't be completed. Try again.",
  no_household:
    "You're not in a household yet. Create one, or open an invite link.",
  household_access_ended:
    "You're no longer a member of that household. You've been moved to another one.",
  invite_invalid: "This invite link isn't valid. Ask for a new one.",
  sign_out_first:
    "You're signed in as someone else. Sign out first, then open the link again.",
  too_many_attempts: "Too many tries. Wait a few minutes, then try again.",
  account_in_use:
    "Your plan uses this account (the emergency fund or a goal). Unlink it there first.",
  last_admin:
    "Every household needs an admin. Make someone else an admin first.",
};

function isErrorCode(code: string): code is ErrorCode {
  return Object.hasOwn(errorMessages, code);
}

/** The message to show for a failed request; codes this build doesn't know get a generic one. */
export function messageFor(error: unknown): string {
  if (error instanceof ApiError && error.code && isErrorCode(error.code)) {
    return errorMessages[error.code];
  }
  return GENERIC;
}

/**
 * The server's own `detail` for the codes whose detail is written for people (it names the goal
 * that holds an account, or what to do instead of removing the last admin), else messageFor.
 */
export function detailedMessageFor(error: unknown): string {
  if (
    error instanceof ApiError &&
    (error.code === "account_in_use" ||
      error.code === "last_admin" ||
      error.code === "conflict")
  ) {
    const detail = (error.body as Partial<ApiProblem> | null)?.detail;
    if (typeof detail === "string" && detail.trim() !== "") return detail;
  }
  return messageFor(error);
}

/** Field errors from a `validation_failed` problem, keyed by field name ("balance", "apr"...). */
export function fieldErrors(error: unknown): Record<string, string> {
  if (!(error instanceof ApiError) || error.code !== "validation_failed") {
    return {};
  }
  const errors = (error.body as Partial<ApiProblem> | null)?.errors ?? [];
  return Object.fromEntries(errors.map((e) => [e.field, e.message]));
}
