-- Households (milestone 5H). A household owns the data and has members with roles; a user can be in
-- several households and has one current household. Grants come from V4's default privileges.
create table households (
  id             uuid primary key,
  name           text not null,
  time_zone      text,
  home_currency  text not null check (home_currency in ('USD','CAD')),
  created_at     timestamptz not null default now()
);

create table household_members (
  household_id  uuid not null references households(id) on delete cascade,
  user_id       uuid not null references users(id) on delete cascade,
  role          text not null check (role in ('admin','member','guest')),
  joined_at     timestamptz not null default now(),
  primary key (household_id, user_id)
);
create index household_members_user on household_members (user_id);

alter table users add column current_household_id uuid references households(id);
create index users_current_household on users (current_household_id);

-- Each existing user gets one household with their settings, as its admin.
create temporary table household_backfill on commit drop as
  select gen_random_uuid() as household_id, id as user_id, display_name, time_zone, home_currency
  from users;

insert into households (id, name, time_zone, home_currency)
select household_id, display_name || '''s household', time_zone, home_currency
from household_backfill;

insert into household_members (household_id, user_id, role)
select household_id, user_id, 'admin' from household_backfill;

update users u set current_household_id = b.household_id
from household_backfill b where b.user_id = u.id;

-- v1 allowed exactly one user; households allow several.
drop index users_single_owner;
