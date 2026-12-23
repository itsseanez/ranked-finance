-- The Reports page's layout (one per user) and named saved reports (Dec 22, 2026). Each setup is
-- one jsonb document, read and written whole (ADR 0029). No grants are needed: V4's default
-- privileges give the app role (ADR 0015) select, insert, update, and delete on new tables.
create table report_layouts (
    user_id    uuid primary key references users (id) on delete cascade,
    setup      jsonb       not null,
    updated_at timestamptz not null default now()
);

create table saved_reports (
    id         uuid primary key,
    user_id    uuid        not null references users (id) on delete cascade,
    name       text        not null,
    setup      jsonb       not null,
    created_at timestamptz not null default now(),
    updated_at timestamptz not null default now()
);

-- Names are unique per user ignoring case; it also serves the per-user list and count.
create unique index saved_reports_user_name on saved_reports (user_id, lower(name));
