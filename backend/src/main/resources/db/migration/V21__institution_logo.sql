-- A bank's logo, as its provider supplies it (a small PNG), shown beside its accounts. Null when
-- the provider has none; the app shows the bank's first letter instead. Capped at 256 KB.
alter table connections
  add column institution_logo bytea check (octet_length(institution_logo) <= 262144);
