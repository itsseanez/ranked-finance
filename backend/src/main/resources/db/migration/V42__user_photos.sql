-- Profile photos (Dec 23, 2026; ADR 0031): an optional round avatar wherever a person appears.
-- Kept in Postgres rather than on disk or in S3, so a self-hosted install needs no volume or AWS and
-- the database backup already covers them. The browser shrinks a photo to about 256x256 before
-- upload, and the server refuses anything over 512 KB, so rows stay small.
--
-- A photo belongs to the person, like users: no household_id, so no row-level security policy.
-- Who may see it (the person, and anyone sharing a household with them) is checked in the query
-- that reads it. The app role's grants come from V4's default privileges.
create table user_photos (
  user_id uuid primary key references users (id) on delete cascade,
  -- The type the file's first bytes say it is, never the header the browser sent.
  content_type text not null check (content_type in ('image/jpeg', 'image/png', 'image/webp')),
  bytes bytea not null,
  -- Also the photo's ETag, so a browser revalidates after a change.
  updated_at timestamptz not null default now()
);
