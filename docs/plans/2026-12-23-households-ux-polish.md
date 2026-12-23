# Households UX polish Implementation Plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Make the household screens at least as easy to use as Sure's (the open-source app 5H's roles came from), on branch `feature/households` before it merges. Maintainer request, Dec 23, 2026: "make sure the design is as user friendly as Sure."

**What Sure does better today (reviewed from its source, Dec 23, 2026):**
- The member list shows each person with a round avatar (initials), name, and a role pill, under a header "<household name> · <count>"; pending invites sit in the same list as rows with a "Pending" pill.
- The invite button lives with the member list ("Add member"), and an admin can copy a pending invite's link again at any time.
- The invite page says who invited you, to which household, and as what: "Join <household>", "<inviter> has invited you to join as <role>."
- Destructive actions are grouped at the bottom in a "Danger Zone".
- Profile lets you change your name.

**Where 5H is already ahead (keep):** role changes, leaving, existing logins joining with their own passkey, private accounts, links that work once, role hints in the invite dialog.

**Decisions:**
- Pending invite links stay hashed (never stored or shown again). "Copy link" on a pending invite issues a fresh link for that invite (new token, the old one stops working, expiry restarts at 3 days) — friendlier than showing nothing, safer than storing tokens.
- The invite preview tells only token holders the household name, the inviter's display name, and the role; a bad token gets the same `invite_invalid` answer and counts toward the attempt limiter, like accept.

## Global Constraints
- Same rules as the 5H plan: `/api/v1/` additive; Problem Details via `ErrorCode`; every query household-scoped and parameterized; RLS on; V42 (Task 1b) is this plan's only migration; tokens: 32 random bytes base64url, SHA-256 hash stored, never logged (`NoSecretsInLogsTest` covers new paths); generated API types via throwaway backend on :8081, never hand-edited; `ModularityTest` passes (no auth↔households cycle); feature folders don't import each other; UI text in each feature's `text.ts`; accessibility (keyboard, visible focus, WCAG AA, color never the only signal); no attribution lines; Conventional Commits.
- The maintainer's dev backend runs on :8080 against their real database — never run tests or migrations against it, never stop it.

---

### Task 1: Backend — invite preview, fresh invite links, editable name
**Files:** `households/InviteService.java`, `InviteRepository.java`, `InviteController.java`; `auth/InviteAcceptController.java` (preview lives next to accept); `user/MeController.java`, `UserRepository.java`; tests.
- `POST /api/v1/invites/preview {token}` (no sign-in needed, same security rule as accept) → `{householdName, invitedBy, role}`; `invitedBy` is the creator's display name, or null if they're no longer a member. Invalid/expired/used/revoked → 400 `invite_invalid` (same single message); failures count in `AttemptLimiter` (429 `too_many_attempts`). Doesn't consume the invite. Uses the V38 definer lookup by hash to find the household, then reads the name inside `HouseholdContext`.
- `POST /api/v1/household/invites/{id}/link` (admin only) → `{url}`: new token for a pending invite (hash replaced, `expires_at = now + 3 days`); the old link answers `invite_invalid`. Not pending (used/revoked/expired) → 404.
- `PATCH /api/v1/me {displayName}`: trimmed, 1–60 chars, else 400 `validation_failed` naming `displayName`. Allowed for guests (add to the guest write exceptions, like `/api/v1/me`).
- Tests (test-first): `previewNamesHouseholdInviterAndRole`, `previewOfABadTokenIsInviteInvalidAndCounts`, `previewDoesNotUseTheInvite`, `freshLinkReplacesTheOldOne`, `freshLinkRestartsTheExpiry`, `onlyAdminsMakeFreshLinks`, `freshLinkForAUsedInviteIs404`, `renameYourself`, `blankNameIsValidationFailed`, `guestMayRename`, plus a `NoSecretsInLogsTest` case for preview and fresh link.
- Commit `feat(auth): preview invites, refresh invite links, and rename yourself`.

### Task 1b: Backend — profile photos
Added by the maintainer, Dec 23, 2026: "Sure's profile also allows a picture to be added to each profile." Sure: an optional photo, "JPG or PNG. 5MB max.", shown as a round avatar wherever the person appears, with initials when there's none.
**Files:** `backend/src/main/resources/db/migration/V42__user_photos.sql` (this plan's one migration), `user/` (repository, controller), `docs/adr/0031-profile-photos-in-postgres.md`, `NoSecretsInLogsTest` untouched unless relevant.
- Storage decision (record it as ADR 0031 with the options): photos live in Postgres, not on disk or in S3. Self-hosting needs no volume or AWS (CLAUDE.md: AWS for hosted only, code never requires it), backups already cover the database, and photos are small because the browser shrinks them before upload.
- V42: `user_photos(user_id uuid primary key references users(id) on delete cascade, content_type text not null check in ('image/jpeg','image/png','image/webp'), bytes bytea not null, updated_at timestamptz not null default now())`. Person-owned like `users` (no household, no RLS policy; the catalog test only covers tables with `household_id`). Grants via V4's default privileges.
- `PUT /api/v1/me/photo` (multipart field `photo`, or raw body — pick one and say which): JPEG, PNG, or WebP only, checked by the file's magic bytes, not the header or name; at most 512 KB (the frontend sends ~256×256); else 400 `validation_failed` naming `photo` (413 for oversize is fine if it maps to Problem Details). Stored as sent (no server-side image processing library). Allowed for guests and for people with no household (same exceptions as PATCH /me).
- `DELETE /api/v1/me/photo` removes it.
- `GET /api/v1/people/{userId}/photo`: allowed when the viewer is that person or shares at least one household with them (current or not); otherwise 404 (no existence leak). Response: the stored content type, `X-Content-Type-Options: nosniff`, `Content-Security-Policy: default-src 'none'`, `Cache-Control: private, max-age=300`, and an `ETag` from `updated_at`. 404 when there's no photo.
- `GET /api/v1/me`, `GET /api/v1/household` people, and account `owner`/`addedBy` gain `hasPhoto: boolean` (additive) so the UI knows whether to request it. Former members (null id) never have one exposed.
- Tests (test-first): `uploadThenFetchYourPhoto`, `rejectsNonImagesByContentNotName` (a PNG header on text, an SVG), `rejectsOversizePhotos`, `householdMatesSeeYourPhoto`, `strangersGet404`, `deleteRemovesIt`, `guestMayAddAPhoto`, `meReportsHasPhoto`, plus the V42 migration running in the smoke test.
- Commit `feat(user): add profile photos`.

### Task 2: Frontend — Settings → Household layout
**Files:** `frontend/src/features/households/HouseholdSettingsPage.tsx`, `InviteDialog.tsx`, `api.ts`, `text.ts`; regenerate `lib/api-schema.d.ts`.
- People section: header "<household name> · <N people>" (Intl plural); each row a round avatar: the person's photo when `hasPhoto`, else their initials (neutral tint), name, "You" badge, role (pill, or the role select for admins), Remove for admins. Pending invites follow in the same list: an avatar placeholder, the invite's name or "Invited <role>", a "Pending" pill, "Expires <date>", "Copy link" (fresh link → copy → "Copied"; explain "The old link stops working.") and "Revoke".
- "Invite someone" sits in the People section header (admins). The separate "Pending invites" section goes away. The empty state when there are no invites is simply no pending rows.
- A "Danger zone" section at the bottom holds Leave household, or Delete household when you're alone (unchanged dialogs).
- "New household" moves out of the bottom of the page into a small "Your households" section above Danger zone: the households you're in (name, your role, "Current"), each other one with a "Switch" button, plus "New household". (Uses `me.households` and the existing switch mutation.)
- Tests only for behavior that protects the user: `copyLinkIssuesAFreshLinkAndSaysTheOldOneStops`, `revokeAsksNothingAndRemovesTheRow` (existing behavior kept), `membersSeeNoInviteControls`.
- Commit `feat(web): lay out household settings like a member list`.

### Task 3: Frontend — invite page preview, Profile name
**Files:** `frontend/src/features/households/InvitePage.tsx`, `ProfileSettingsPage.tsx`, `api.ts`, `text.ts`.
- Invite page loads the preview first (token from the hash, as today). Title "Join <household>", line "<inviter> invited you as <role>." (or "You've been invited as <role>." when invitedBy is null), and the role's hint. Invalid → the existing single invalid message, no form.
- Profile: the name is an editable field with Save (PATCH /me); updates `me` and the household people list.
- Profile photo: a round avatar with "Add photo" / "Change photo" / "Remove photo" and the hint "JPG, PNG, or WebP." The browser crops to a centered square and shrinks it to 256×256 (canvas, WebP or JPEG) before upload, so any normal phone photo works; show an error if the file isn't an image. Account detail's "Added by" shows the small avatar too.
- Tests: `invitePageShowsHouseholdInviterAndRole`, `invalidPreviewShowsTheInvalidMessageAndNoForm`, `profileRenamesYou`, `profilePhotoIsShrunkBeforeUpload` (the upload body is ≤ 512 KB and square), `removePhotoFallsBackToInitials`.
- Commit `feat(web): show who invited you and let people set their name and photo`.

Record the decisions above in `docs/design.md` (Households section) in Task 1.
