-- Provider sync: connection bookkeeping, provider fields on accounts, transactions, and the job queue.

alter table connections
  add column external_id text,                 -- Plaid's item_id
  add column institution_id text,
  add column sync_cursor text,
  add column disconnect_at timestamptz,
  add column new_accounts_available boolean not null default false,
  add column last_sync_attempt_at timestamptz,
  add constraint connections_provider_external_id_key unique (provider, external_id);
alter table connections drop constraint connections_status_check;
alter table connections add constraint connections_status_check
  check (status in ('active','needs_reconnect','revoked','removed'));

alter table accounts
  add column provider_account_id text,
  add column raw_type text,
  add column raw_subtype text,
  add column kind_confirmed boolean not null default true,
  add column kind_set_by_owner boolean not null default false,
  add column closed_by_provider boolean not null default false,
  add column possible_duplicate_of uuid references accounts(id) on delete set null,
  add column last_statement_balance numeric(14,2),
  add column last_payment_amount numeric(14,2),
  add column last_statement_interest numeric(14,2),
  add constraint accounts_connection_provider_account_key unique (connection_id, provider_account_id),
  add constraint accounts_provider_account_id_check check (source <> 'provider' or provider_account_id is not null);
create index accounts_possible_duplicate on accounts (possible_duplicate_of);

-- A linked debt account can have no APR, and must still convert to manual or merge into a manual
-- one. The API keeps requiring an APR when a user creates a manual debt account.
alter table accounts drop constraint accounts_check1;

create table transactions (
  id                      uuid primary key,
  user_id                 uuid not null references users(id),
  account_id              uuid not null references accounts(id) on delete cascade,
  provider_transaction_id text,
  date                    date not null,
  authorized_date         date,
  amount                  numeric(14,2) not null,
  currency                text not null check (currency in ('USD','CAD')),
  pending                 boolean not null,
  description             text not null,
  merchant                text,
  provider_category       text,
  created_at              timestamptz not null default now(),
  unique (user_id, provider_transaction_id)
);
create index transactions_account_date on transactions (account_id, date desc);
create index transactions_user_date on transactions (user_id, date desc);

create table sync_jobs (
  id            uuid primary key,
  user_id       uuid not null references users(id),
  connection_id uuid not null references connections(id),
  state         text not null check (state in ('queued','running','failed')),
  attempts      int not null default 0,
  run_after     timestamptz not null,
  last_error    text,
  created_at    timestamptz not null default now()
);
create unique index sync_jobs_one_queued on sync_jobs (connection_id) where state = 'queued';
create index sync_jobs_state_run_after on sync_jobs (state, run_after);

-- Accounts that count toward totals: a possible duplicate of another account is left out.
create view counted_accounts as select * from accounts where possible_duplicate_of is null;
