import { useMe, type Me } from "@/lib/me";

/** True for the roles that may change things: admins and members. Guests only look. */
export const canEditAs = (role: Me["role"]): boolean =>
  role === "admin" || role === "member";

/**
 * Whether the signed-in person may change anything in the current household. False for a guest,
 * and false until the role is known, so an editing control never flashes up for a guest. Editing
 * controls are hidden, not disabled, when this is false.
 */
export function useCanEdit(): boolean {
  return canEditAs(useMe().data?.role);
}
