-- The plan stores only the user's own choices; rank steps are generated on every read (ADR 0026).
create table plan_settings (
    user_id uuid primary key references users (id) on delete cascade,
    payoff_order text not null default 'highest_apr'
        check (payoff_order in ('highest_apr', 'smallest_balance'))
);

create table plan_goals (
    id uuid primary key,
    user_id uuid not null references users (id) on delete cascade,
    name text not null check (length(name) between 1 and 80),
    target_amount numeric(14, 2) not null check (target_amount > 0),
    target_date date,
    account_id uuid references accounts (id) on delete set null,
    after_rank text references rank_definitions (key),
    position int not null check (position >= 0),
    created_at timestamptz not null default now()
);

create index plan_goals_gap on plan_goals (user_id, after_rank, position);
-- on delete set null scans plan_goals by account when an account is deleted.
create index plan_goals_account on plan_goals (account_id);

create table plan_loan_routes (
    user_id uuid not null references users (id) on delete cascade,
    account_id uuid not null references accounts (id) on delete cascade,
    route text not null check (route in ('pay_off', 'build_cover')),
    primary key (user_id, account_id)
);
