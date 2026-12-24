-- How you compare (5C). About you stays on users (birth year, sex, living situation); marital status
-- is dropped (living situation covers it) and country moves to the household.
alter table users drop column marital_status, drop column country;

-- The reference person decides the household's comparison group; null means the fallback rule (the
-- longest-standing admin). on delete set null, so a deleted person never blocks the deletion and the
-- household falls back as it does when the person leaves.
alter table households
  add column reference_user_id uuid references users(id) on delete set null,
  add column country text not null default 'US' check (country in ('US','CA'));

-- The foreign key's on delete action looks households up by person.
create index households_reference_user on households (reference_user_id)
  where reference_user_id is not null;

update households set country = 'CA' where home_currency = 'CAD';
