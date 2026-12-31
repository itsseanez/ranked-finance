-- Each person's card order and hidden cards, per page and per device (Dec 30, 2026): Home and the
-- Reports tabs. `cards` is an ordered list, [{"key": "merchants", "hidden": false}], read and
-- written whole; the service validates its keys. No row means the page's default order.
--
-- A personal preference on user_id, like report_layouts, so no household policy (V37). No grants
-- are needed: V4's default privileges cover new tables. The primary key serves every query.
create table card_layouts (
    user_id    uuid        not null references users (id) on delete cascade,
    page       text        not null,
    device     text        not null check (device in ('web', 'phone')),
    cards      jsonb       not null,
    updated_at timestamptz not null default now(),
    primary key (user_id, page, device)
);
