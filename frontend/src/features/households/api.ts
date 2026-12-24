import { useMutation, useQuery, useQueryClient } from "@tanstack/react-query";
import { useNavigate } from "react-router";
import { apiFetch } from "@/lib/api-client";
import type { components } from "@/lib/api-schema";
import { startOverInHousehold } from "@/lib/household-session";
import { meQueryKey, type Me } from "@/lib/me";
import { accountsQueryKey, peersQueryKey } from "@/lib/query-keys";

export type HouseholdDetails =
  components["schemas"]["HouseholdDetailsResponse"];
export type Person = components["schemas"]["PersonResponse"];
export type PendingInvite = components["schemas"]["PendingInviteResponse"];
export type CreatedInvite = components["schemas"]["CreatedInviteResponse"];
export type InviteLink = components["schemas"]["InviteLinkResponse"];
export type CreateHouseholdRequest =
  components["schemas"]["CreateHouseholdRequest"];
export type UpdateHouseholdRequest =
  components["schemas"]["UpdateHouseholdRequest"];
export type AcceptInviteRequest = components["schemas"]["AcceptInviteRequest"];
export type AcceptInviteResponse =
  components["schemas"]["AcceptInviteResponse"];
export type InvitePreview = components["schemas"]["InvitePreviewResponse"];
export type AboutYou = components["schemas"]["AboutYou"];
export type Role = NonNullable<Person["role"]>;

export const roles: Role[] = ["admin", "member", "guest"];

export const householdQueryKey = ["household"] as const;
export const aboutYouQueryKey = ["me", "about"] as const;
export const invitesQueryKey = ["household", "invites"] as const;

/** The current household, its settings and people. */
export function useHousehold() {
  return useQuery({
    queryKey: householdQueryKey,
    queryFn: () => apiFetch<HouseholdDetails>("/api/v1/household"),
  });
}

/** The current household's open invites. Admins only, so it waits for `enabled`. */
export function useInvites(enabled: boolean) {
  return useQuery({
    queryKey: invitesQueryKey,
    queryFn: () => apiFetch<PendingInvite[]>("/api/v1/household/invites"),
    enabled,
  });
}

/**
 * A mutation after which the session works in another household (or none): on success, every
 * query starts over and the app goes Home.
 */
function useHouseholdChange<T, V>(mutationFn: (variables: V) => Promise<T>) {
  const queryClient = useQueryClient();
  const navigate = useNavigate();
  return useMutation({
    mutationFn,
    onSuccess: () =>
      startOverInHousehold(queryClient, (to) => void navigate(to)),
  });
}

export function useSwitchHousehold() {
  return useHouseholdChange((householdId: string) =>
    apiFetch<void>("/api/v1/households/current", {
      method: "POST",
      body: JSON.stringify({ householdId }),
    }),
  );
}

export function useCreateHousehold() {
  return useHouseholdChange((body: CreateHouseholdRequest) =>
    apiFetch<components["schemas"]["HouseholdResponse"]>("/api/v1/households", {
      method: "POST",
      body: JSON.stringify(body),
    }),
  );
}

export function useLeaveHousehold() {
  return useHouseholdChange((movePrivateTo: string | null) =>
    apiFetch<void>("/api/v1/household/leave", {
      method: "POST",
      body: JSON.stringify(movePrivateTo ? { movePrivateTo } : {}),
    }),
  );
}

export function useDeleteHousehold() {
  return useHouseholdChange((confirmName: string) =>
    apiFetch<void>("/api/v1/household", {
      method: "DELETE",
      body: JSON.stringify({ confirmName }),
    }),
  );
}

/** Renaming or a new time zone: the household, and `me` (which shows its name), change. */
export function useUpdateHousehold() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: UpdateHouseholdRequest) =>
      apiFetch<HouseholdDetails>("/api/v1/household", {
        method: "PATCH",
        body: JSON.stringify(body),
      }),
    onSuccess: (household) => {
      queryClient.setQueryData(householdQueryKey, household);
      // A new time zone moves which day every balance and transaction falls on.
      void queryClient.invalidateQueries();
    },
  });
}

export function useChangeRole() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: ({ id, role }: { id: string; role: Role }) =>
      apiFetch<void>(`/api/v1/household/people/${encodeURIComponent(id)}`, {
        method: "PATCH",
        body: JSON.stringify({ role }),
      }),
    onSettled: () =>
      queryClient.invalidateQueries({ queryKey: householdQueryKey }),
  });
}

/**
 * Removing someone hands their shared accounts to you; their private ones move to a new household
 * of their own.
 */
export function useRemovePerson() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (id: string) =>
      apiFetch<void>(`/api/v1/household/people/${encodeURIComponent(id)}`, {
        method: "DELETE",
      }),
    onSuccess: () => queryClient.invalidateQueries(),
  });
}

export function useCreateInvite() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: { role: Role; name?: string }) =>
      apiFetch<CreatedInvite>("/api/v1/household/invites", {
        method: "POST",
        body: JSON.stringify(body),
      }),
    onSuccess: () =>
      queryClient.invalidateQueries({ queryKey: invitesQueryKey }),
  });
}

export function useRevokeInvite() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (id: string) =>
      apiFetch<void>(`/api/v1/household/invites/${encodeURIComponent(id)}`, {
        method: "DELETE",
      }),
    onSettled: () =>
      queryClient.invalidateQueries({ queryKey: invitesQueryKey }),
  });
}

/**
 * A new link for a pending invite: the old link stops working and the 3 days start again, so the
 * list (which shows the expiry) reloads.
 */
export function useFreshInviteLink() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (id: string) =>
      apiFetch<InviteLink>(
        `/api/v1/household/invites/${encodeURIComponent(id)}/link`,
        { method: "POST" },
      ),
    onSettled: () =>
      queryClient.invalidateQueries({ queryKey: invitesQueryKey }),
  });
}

/** Who invited you, to which household, and as what. Doesn't use the invite. */
export function previewInvite(token: string) {
  return apiFetch<InvitePreview>("/api/v1/invites/preview", {
    method: "POST",
    body: JSON.stringify({ token }),
  });
}

export function acceptInvite(body: AcceptInviteRequest) {
  return apiFetch<AcceptInviteResponse>("/api/v1/invites/accept", {
    method: "POST",
    body: JSON.stringify(body),
  });
}

type Account = components["schemas"]["AccountResponse"];

/**
 * Whether you own a private account in the current household: leaving moves them to a household of
 * your own. Same request and key as the account list, so it shares that cache entry.
 */
export function useOwnsPrivateAccounts() {
  return useQuery({
    queryKey: accountsQueryKey,
    queryFn: () => apiFetch<Account[]>("/api/v1/accounts"),
    select: (accounts) =>
      accounts.some((a) => a.ownedByYou && a.visibility === "private"),
  });
}

/**
 * After your name or photo changes: `me`, the household's people, and accounts (which say who added
 * them) show it.
 */
function refreshYou(queryClient: ReturnType<typeof useQueryClient>) {
  void queryClient.invalidateQueries({ queryKey: meQueryKey });
  void queryClient.invalidateQueries({ queryKey: householdQueryKey });
  void queryClient.invalidateQueries({ queryKey: accountsQueryKey });
}

export function useRename() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (displayName: string) =>
      apiFetch<Me>("/api/v1/me", {
        method: "PATCH",
        body: JSON.stringify({ displayName }),
      }),
    onSuccess: (me) => {
      queryClient.setQueryData(meQueryKey, me);
      refreshYou(queryClient);
    },
  });
}

/** Sends the already-shrunk photo as the raw request body (JPEG, PNG, or WebP). */
export function useUploadPhoto() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (photo: Blob) =>
      apiFetch<void>("/api/v1/me/photo", {
        method: "PUT",
        headers: { "Content-Type": photo.type },
        body: photo,
      }),
    onSuccess: () => refreshYou(queryClient),
  });
}

export function useRemovePhoto() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: () => apiFetch<void>("/api/v1/me/photo", { method: "DELETE" }),
    onSuccess: () => refreshYou(queryClient),
  });
}

/** Your own About you: only you change it; everyone in your household can see it. */
export function useAboutYou() {
  return useQuery({
    queryKey: aboutYouQueryKey,
    queryFn: () => apiFetch<AboutYou>("/api/v1/me/about"),
  });
}

/** Replaces your About you; a field left out is cleared. */
export function useSaveAboutYou() {
  const queryClient = useQueryClient();
  return useMutation({
    mutationFn: (body: AboutYou) =>
      apiFetch<AboutYou>("/api/v1/me/about", {
        method: "PUT",
        body: JSON.stringify(body),
      }),
    onSuccess: (saved) => {
      queryClient.setQueryData(aboutYouQueryKey, saved);
      // The household's comparison group may follow this person's About you.
      void queryClient.invalidateQueries({ queryKey: peersQueryKey });
    },
  });
}
