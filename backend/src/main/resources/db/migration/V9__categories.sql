-- Categories and transfers: the category list, rules, per-transaction category fields,
-- transfer suggestions, and precomputed monthly totals.

create table categories (
  id        uuid primary key,
  key       text not null unique,        -- groups and categories share one key space
  name      text not null,
  parent_id uuid references categories(id),  -- null for a group
  kind      text not null check (kind in ('spending','income','transfer')),
  position  int not null
);
create index categories_parent on categories (parent_id);

-- user_id is null for starter rules.
create table category_rules (
  id          uuid primary key,
  user_id     uuid references users(id),
  pattern     text not null,
  match       text not null check (match in ('contains','exact')),
  category_id uuid not null references categories(id),
  priority    int not null,
  created_at  timestamptz not null default now(),
  unique (user_id, pattern)
);
create index category_rules_user on category_rules (user_id);
-- unique (user_id, pattern) does not stop two starter rules with the same pattern (null user_id).
create unique index category_rules_starter_pattern on category_rules (pattern) where user_id is null;

alter table transactions
  add column category_id uuid references categories(id),
  add column category_source text
    check (category_source in ('user','user_rule','starter_rule','provider','ai','none')),
  add column category_confirmed boolean not null default true,
  add column transfer_pair_id uuid references transactions(id) on delete set null,
  add column parent_transaction_id uuid references transactions(id) on delete cascade;
create index transactions_user_category_date on transactions (user_id, category_id, date desc);
create index transactions_parent on transactions (parent_transaction_id);
create index transactions_transfer_pair on transactions (transfer_pair_id);

create table transfer_suggestions (
  id                 uuid primary key,
  user_id            uuid not null references users(id),
  out_transaction_id uuid not null references transactions(id) on delete cascade,
  in_transaction_id  uuid not null references transactions(id) on delete cascade,
  state              text not null check (state in ('open','dismissed')),
  created_at         timestamptz not null default now(),
  unique (out_transaction_id, in_transaction_id)
);
create index transfer_suggestions_user_state on transfer_suggestions (user_id, state);
create index transfer_suggestions_in on transfer_suggestions (in_transaction_id);

create table monthly_totals (
  user_id     uuid not null references users(id),
  month       date not null,             -- the 1st of the month
  category_id uuid not null references categories(id),
  amount      numeric(14,2) not null,
  primary key (user_id, month, category_id)
);
