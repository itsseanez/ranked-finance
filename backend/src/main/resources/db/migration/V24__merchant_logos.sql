-- A merchant's logo as its provider supplied it, one per merchant per user, shown on each of that
-- merchant's transactions. image is null when the download failed; attempted_at says when, so a
-- failed logo is retried only after 30 days.
create table merchant_logos (
  id           uuid primary key,
  user_id      uuid not null references users(id) on delete cascade,
  merchant_key text not null,
  image        bytea check (octet_length(image) <= 262144),
  tile_color   text check (tile_color ~ '^#[0-9a-f]{6}$'),
  attempted_at timestamptz not null,
  unique (user_id, merchant_key)
);
