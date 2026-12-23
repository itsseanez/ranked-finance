# 0031. Profile photos live in Postgres

- **Status:** Accepted
- **Date:** 2026-12-23

## Context
People in a household can add an optional profile photo, shown as a round avatar wherever they appear (the people list, "Added by" on an account, Profile), with initials when there's none. The maintainer asked for it on Dec 23, 2026, after Sure's profile. The photo has to be stored somewhere the server can serve it only to the person and the people they share a household with. Options considered:

- **Files on disk (a `photos/` directory or Docker volume).** Rejected. A self-hosted install would need a second volume to mount and back up, and losing it would leave rows pointing at missing files. It also adds file names, paths, and cleanup to get right.
- **S3 (or any object store).** Rejected. CLAUDE.md allows AWS only for the hosted deployment, and the code must never require it, so self-hosting would still need a second store. Signed URLs would also bypass the household check unless every request went through the API anyway.
- **A `bytea` column in Postgres.** Every install already has the database, its backup already covers it, and the household check is one query. The cost is database size, which stays small because the browser crops and shrinks each photo to about 256 by 256 pixels (WebP or JPEG, usually 10-40 KB) before uploading. Merchant logos already live in the database the same way (ADR 0025).

## Decision
Photos live in Postgres, in `user_photos` (one row per person, `bytea`, deleted with the person), stored exactly as uploaded. The upload is the raw request body of `PUT /api/v1/me/photo`, not a multipart form: the server reads at most 512 KB plus one byte from the stream, so the limit is explicit in code and every refusal is a problem detail (400 `validation_failed` naming `photo`) rather than a container error. The type is read from the file's first bytes (JPEG, PNG, or WebP; never SVG), not from the header or file name. No server-side image library decodes or resizes it. `GET /api/v1/people/{userId}/photo` serves it to the person and to anyone who shares at least one household with them, and answers 404 otherwise, so it never reveals whether a stranger has a photo.

## Consequences
- Self-hosting needs nothing new: no volume, no bucket, no AWS. Backups and restores carry photos with everything else.
- At 512 KB at most per person, and far less in practice, a household's photos are a few hundred kilobytes. If photos ever grow (larger sizes, many people per install on the hosted version), moving them to an object store is a new table column plus a copy job, behind the same API.
- The table has no `household_id` because a photo belongs to the person, like `users`; it has no row-level security policy (ADR 0030), and the read query checks shared households itself through `household_members`.
- Since nothing decodes the image, a file that starts like a JPEG but isn't one is stored; the browser just fails to draw it. The response always carries the stored image type with `X-Content-Type-Options: nosniff` and `Content-Security-Policy: default-src 'none'`, so the bytes can't run as a page or script.
- Responses are `Cache-Control: private, max-age=300` (plus `Cross-Origin-Resource-Policy: same-origin`) with an `ETag` from `updated_at`. So that a changed photo shows at once despite the cache, every place that says `hasPhoto` (`/me`, the household's people, an account's owner and added-by) also sends `photoVersion`: the same value as the ETag (`updated_at` in microseconds since the epoch), null without a photo and always null for a former member. The frontend requests `/api/v1/people/{id}/photo?v=<photoVersion>`; the server ignores the query, and a new upload gives a new URL.
- The browser does the resizing, so a client that skips it (an API user later) can still upload anything up to 512 KB.
