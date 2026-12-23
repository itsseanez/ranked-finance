import { useMutation, useQueryClient } from "@tanstack/react-query";
import { useNavigate } from "react-router";
import { apiFetch } from "@/lib/api-client";

/** Ends the session (Spring Security's logout answers 204). */
export function signOut() {
  return apiFetch<void>("/logout", { method: "POST" });
}

/**
 * Signs out, forgets everything cached for this person, and goes to the login page. Shared by the
 * shell's profile menu, Settings → Profile, and the no-household page.
 */
export function useSignOut() {
  const queryClient = useQueryClient();
  const navigate = useNavigate();
  return useMutation({
    mutationFn: signOut,
    onSuccess: async () => {
      queryClient.clear();
      await navigate("/login", { replace: true });
    },
  });
}
