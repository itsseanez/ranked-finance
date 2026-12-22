-- A linked account the owner deleted permanently, by the provider's id on its connection, so a
-- later sync of that connection skips it instead of creating it again. Connections are never
-- deleted (disconnect marks them removed), so the reference never blocks anything.
-- Grants come from V4's default privileges, like every table since.
create table deleted_provider_accounts (
  user_id             uuid not null references users(id),
  connection_id       uuid not null references connections(id),
  provider_account_id text not null,
  deleted_at          timestamptz not null default now(),
  primary key (connection_id, provider_account_id)
);
create index deleted_provider_accounts_user on deleted_provider_accounts (user_id);
