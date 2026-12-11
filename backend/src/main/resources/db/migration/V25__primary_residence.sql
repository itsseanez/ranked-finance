alter table accounts add column primary_residence boolean not null default false;
alter table accounts add constraint accounts_primary_residence_is_property
    check (not primary_residence or kind = 'property');
create unique index accounts_one_primary_residence on accounts (user_id) where primary_residence;
