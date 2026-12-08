-- Rank rules are data (loaded from ranks/ranks.json at startup). Ranks stack, so position is the
-- ladder order, starting at 0 for the lowest rank.
create table rank_definitions (
    key text primary key,
    position int not null unique,
    name text not null,
    earn_days int not null check (earn_days >= 0),
    drop_days int not null check (drop_days >= 0),
    params jsonb not null
);

-- One row per user per day: the highest rank that day's numbers qualify for. A null
-- qualifying_rank means the user qualified for nothing that day (no counted account).
create table rank_days (
    user_id uuid not null references users (id),
    date date not null,
    qualifying_rank text references rank_definitions (key),
    primary key (user_id, date)
);

-- The held rank, derived from rank_days.
create table rank_state (
    user_id uuid primary key references users (id),
    rank text references rank_definitions (key),
    since date not null
);

create table rank_history (
    id uuid primary key,
    user_id uuid not null references users (id),
    date date not null,
    rank text references rank_definitions (key),
    kind text not null check (kind in ('started', 'earned', 'dropped')),
    comeback boolean not null default false
);

create index rank_history_user_date on rank_history (user_id, date desc);
